"""Local, inbound-only Trio voice endpoint for Home Assistant. Tested on 2026.12.3."""

import asyncio
import logging
import time
import wave
from io import BytesIO
from ipaddress import IPv4Address

import probatio
from homeassistant.auth.const import GROUP_ID_USER
from homeassistant.components import assist_pipeline as assist
from homeassistant.components import stt, tts
from homeassistant.components.assist_pipeline.const import (
    CONF_DEBUG_RECORDING_DIR,
    DATA_CONFIG,
)
from homeassistant.components.assist_pipeline.runtime import KEY_ASSIST_PIPELINE
from homeassistant.components.conversation.chat_log import DATA_CHAT_LOGS
from homeassistant.const import EVENT_HOMEASSISTANT_STOP
from homeassistant.core import Context, callback
from homeassistant.helpers.storage import Store

from . import agent, sip
from .endpoint import Endpoint
from .link import DEVICE, PORT, Link
from .speech import until_done

DOMAIN = "trio_local"
_LOGGER = logging.getLogger(__name__)


def address(value):
    """An IPv4 address. Names are never looked up."""
    return str(IPv4Address(value))


def renamed(settings):
    """Setups from before version 1.0 call the Trio's address "phone"."""
    if isinstance(settings, dict) and "phone" in settings and "trio" not in settings:
        settings = dict(settings)
        settings["trio"] = settings.pop("phone")
    return settings


CONFIG_SCHEMA = probatio.Schema(
    {
        DOMAIN: probatio.All(renamed, probatio.Schema(
            {
                probatio.Required("host"): address,
                probatio.Required("trio"): address,
                probatio.Optional("pipeline", default="Trio Local"): str,
                probatio.Optional("wake_word", default=False): bool,
                probatio.Optional("weather"): str,
            }
        )),
    },
    extra=probatio.ALLOW_EXTRA,
)


# Characters of back-and-forth, about 2,000 tokens. Home Assistant drops a
# conversation after 5 quiet minutes but never limits its size.
MAX_HISTORY = 8000
QUIET_SECONDS = 120
RETRY_SECONDS = 15
OUTPUT = {
    tts.TextToSpeechCommonOption.PREFERRED_FORMAT: "wav",
    tts.TextToSpeechCommonOption.PREFERRED_SAMPLE_RATE: 16000,
    tts.TextToSpeechCommonOption.PREFERRED_SAMPLE_CHANNELS: 1,
    tts.TextToSpeechCommonOption.PREFERRED_SAMPLE_BYTES: 2,
}


def history(hass, conversation_id):
    """Size of a conversation, leaving out the instructions sent every time."""
    log = hass.data.get(DATA_CHAT_LOGS, {}).get(conversation_id)
    return sum(
        len(str(value))
        for item in (log.content if log else ())
        if item.role != "system"
        for name in ("content", "thinking_content", "tool_calls", "result")
        if (value := getattr(item, name, None))
    )


def selected(hass, name, wake):
    """The one voice assistant with this name. Never falls back to another."""
    matches = [p for p in assist.async_get_pipelines(hass) if p.name == name]
    if len(matches) != 1:
        raise ValueError("Missing or ambiguous voice assistant")
    p = matches[0]
    if not (p.id and p.stt_engine and p.tts_engine and p.conversation_engine):
        raise ValueError("The voice assistant needs speech-to-text, an agent and text-to-speech")
    if wake and not (p.wake_word_entity and p.wake_word_id):
        raise ValueError("Missing wake word")
    if hass.data[DATA_CONFIG].get(CONF_DEBUG_RECORDING_DIR):
        raise ValueError("Assist audio recording enabled")
    return p


SERVICE_NAME = "Trio Local Voice Service"


def check_user(user):
    if (
        not user
        or not user.is_active
        or user.is_admin
        or user.is_owner
        or not user.system_generated
        or not user.local_only
        or user.credentials
        or user.name != SERVICE_NAME
        or [g.id for g in user.groups] != [GROUP_ID_USER]
    ):
        raise ValueError("Invalid service identity")
    return user.id


async def identity(hass):
    store = Store(hass, 1, "trio_local.identity")
    saved = await store.async_load()
    if saved is not None:
        return check_user(await hass.auth.async_get_user(saved["id"]))
    if any(u.name == SERVICE_NAME for u in await hass.auth.async_get_users()):
        raise ValueError("Existing identity without stored identifier")
    user = await hass.auth.async_create_system_user(
        SERVICE_NAME, group_ids=[GROUP_ID_USER], local_only=True
    )
    try:
        check_user(user)
        await store.async_save({"id": user.id})
    except BaseException:
        await hass.auth.async_remove_user(user)
        raise
    return user.id


def tidy(hass, pipeline, options):
    """Home Assistant keeps the words of the last requests for its Debug page. Only do so in debug mode."""
    link = options.get("link")
    if link is None or not link.debug:
        hass.data[KEY_ASSIST_PIPELINE].pipeline_debug.get(pipeline.id, {}).clear()


async def spoken(stream):
    """The finished speech as 16 kHz mono samples."""
    data = bytearray()
    async for chunk in stream.async_stream_result():
        if len(data) + len(chunk) > 1024 * 1024:
            raise ValueError("Reply too long")
        data.extend(chunk)
    with wave.open(BytesIO(data), "rb") as wav:
        if (wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) != (
            16000,
            1,
            2,
        ):
            raise ValueError("Unexpected audio format")
        return wav.readframes(16000 * 32)


async def run(hass, options, audio):
    user = await hass.auth.async_get_user(options["user_id"])
    check_user(user)
    wake = options["wake_word"]
    pipeline = selected(hass, options["pipeline"], wake)
    stream = message = None
    heard = follow = False
    ai = await agent.available(hass, pipeline.conversation_engine)
    answering = options.pop("answering", False)
    # Never forget between a question and its answer.
    if not answering and (
        time.monotonic() - options.get("last_turn", 0) > QUIET_SECONDS
        or history(hass, options.get("conversation_id")) > MAX_HISTORY
    ):
        options["conversation_id"] = None

    thinking = asyncio.Event()

    @callback
    def event_received(event):
        nonlocal stream, follow, message, heard
        thinking.set()
        if event.type == assist.PipelineEventType.RUN_START and event.data:
            # Home Assistant would otherwise keep every answer as a sound file.
            token = (event.data.get("tts_output") or {}).get("token")
            if token and (answer := tts.async_get_stream(hass, token)):
                answer.use_file_cache = False
        if message is None and (message := agent.failed(event, ai)):
            audio.show("reply", message)
        if event.type == assist.PipelineEventType.STT_END and event.data:
            heard = True
            audio.show("heard", (event.data.get("stt_output") or {}).get("text"))
        if event.type == assist.PipelineEventType.INTENT_END and event.data:
            result = event.data.get("intent_output") or {}
            speech = (result.get("response") or {}).get("speech") or {}
            if message is None:
                audio.show("reply", (speech.get("plain") or {}).get("speech"))
            follow = result.get("continue_conversation") is True
            # Home Assistant expires idle conversations itself.
            options["conversation_id"] = result.get("conversation_id")
        if event.type == assist.PipelineEventType.TTS_END and event.data:
            output = event.data.get("tts_output")
            if output and output.get("token"):
                stream = tts.async_get_stream(hass, output["token"])

    metadata = stt.SpeechMetadata(
        language="",
        format=stt.AudioFormats.WAV,
        codec=stt.AudioCodecs.PCM,
        bit_rate=stt.AudioBitRates.BITRATE_16,
        sample_rate=stt.AudioSampleRates.SAMPLERATE_16000,
        channel=stt.AudioChannels.CHANNEL_MONO,
    )
    common = {
        "context": Context(user_id=user.id),
        "event_callback": event_received,
        "stt_metadata": metadata,
        "stt_stream": audio.stream() if wake else until_done(audio.stream(), answering),
        "audio_settings": assist.AudioSettings(is_vad_enabled=wake),
        "conversation_id": options.get("conversation_id"),
        "start_stage": assist.PipelineStage.WAKE_WORD
        if wake
        else assist.PipelineStage.STT,
        "end_stage": assist.PipelineStage.TTS,
        "tts_audio_output": OUTPUT,
        "device_id": DEVICE,
    }
    if ai:
        turn = assist.async_pipeline_from_audio_stream(
            hass, pipeline_id=pipeline.id, **common
        )
    else:
        turn = agent.without_ai(hass, pipeline, **common)
    try:
        finished = await agent.finished(turn, thinking)
    finally:
        tidy(hass, pipeline, options)
    if not finished:
        message = agent.AI_DOWN if heard else agent.STT_DOWN
        audio.show("reply", message)
    audio.active = False
    if message:
        follow = False
        stream = agent.say(hass, pipeline, message, OUTPUT)
    if stream is None:
        return
    pcm = await spoken(stream)
    # Counts as a turn even when someone talks over the answer.
    options["last_turn"] = time.monotonic()
    await audio.play(pcm)
    options["last_turn"] = time.monotonic()
    audio.follow = options["answering"] = follow


async def start(hass, options):
    """Check the settings, then listen for the Trio."""
    selected(hass, options["pipeline"], options["wake_word"])
    options["user_id"] = await identity(hass)
    endpoint = Endpoint(
        lambda audio: run(hass, options, audio),
        lambda coro: hass.async_create_background_task(coro, "trio_local_call"),
    )
    await asyncio.get_running_loop().create_datagram_endpoint(
        lambda: endpoint, local_addr=sip.SIGNAL
    )

    options["link"] = link = Link(hass, sip.TRIO, options["user_id"], options.get("weather"))
    try:
        await link.start((sip.SIGNAL[0], PORT))
    except OSError:
        # Requests still work without the lights, weather, timers and announcements.
        _LOGGER.exception("The Trio's screen cannot reach Home Assistant")

    async def announce(call):
        pipeline = selected(hass, options["pipeline"], options["wake_word"])
        stream = agent.say(hass, pipeline, call.data["message"], OUTPUT)
        await link.announce(call.data["message"], await spoken(stream))

    hass.services.async_register(
        DOMAIN,
        "announce",
        announce,
        probatio.Schema({probatio.Required("message"): probatio.All(str, probatio.Length(min=1, max=500))}),
    )

    async def stop(event):
        await link.close()
        await endpoint.close()

    hass.bus.async_listen_once(EVENT_HOMEASSISTANT_STOP, stop)
    hass.data[DOMAIN] = endpoint
    _LOGGER.info("Trio Local bound to %s:%s UDP", *sip.SIGNAL)


async def keep_trying(hass, options):
    """One bad moment at startup must not leave the Trio dead until a restart."""
    told = None
    while True:
        try:
            await start(hass, options)
        except (OSError, ValueError) as err:
            reason = f"{type(err).__name__}: {err}"
            if reason != told:
                _LOGGER.error(
                    "Trio Local not listening yet, trying every %s s. %s",
                    RETRY_SECONDS,
                    reason,
                )
                told = reason
            await asyncio.sleep(RETRY_SECONDS)
        else:
            if told:
                _LOGGER.warning("Trio Local is listening now")
            return


async def async_setup(hass, config):
    options = dict(config[DOMAIN])
    sip.configure(options["host"], options["trio"])
    hass.async_create_background_task(keep_trying(hass, options), "trio_local_start")
    return True
