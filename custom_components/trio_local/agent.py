"""Keeps the Trio useful, and honest, while the AI behind it is off."""

import asyncio
from dataclasses import replace
from urllib.parse import urlsplit

from homeassistant.components import assist_pipeline as assist
from homeassistant.components import conversation, tts
from homeassistant.helpers import chat_session
from homeassistant.helpers import entity_registry as er

AI_DOWN = "The AI is unavailable right now. Simple commands still work."
STT_DOWN = "Speech recognition is unavailable right now."
PROBE_SECONDS = 1.5
SILENT_SECONDS = 30


def location(hass, engine):
    """Host and port of the agent's own server, if its settings name one."""
    entity = er.async_get(hass).async_get(engine)
    entry = entity and hass.config_entries.async_get_entry(entity.config_entry_id)
    for key in ("base_url", "url"):
        value = entry.data.get(key) if entry else None
        if isinstance(value, str):
            try:
                url = urlsplit(value)
                port = url.port or (443 if url.scheme == "https" else 80)
            except ValueError:
                return None
            if url.hostname:
                return url.hostname, port
    return None


async def available(hass, engine):
    """False when the agent is missing or its server does not answer."""
    if conversation.async_get_agent_info(hass, engine) is None:
        return False
    if (where := location(hass, engine)) is None:
        return True
    try:
        async with asyncio.timeout(PROBE_SECONDS):
            _, writer = await asyncio.open_connection(*where)
    except OSError:  # Includes TimeoutError.
        return False
    writer.close()
    return True


async def without_ai(hass, pipeline, *, context, conversation_id, **options):
    """The same voice assistant, answered by Home Assistant's built-in agent."""
    pipeline = replace(pipeline, conversation_engine=conversation.HOME_ASSISTANT_AGENT)
    turn = {key: options.pop(key) for key in ("stt_metadata", "stt_stream", "device_id")}
    with chat_session.async_get_chat_session(
        hass, conversation_id, context=None
    ) as session:
        await assist.PipelineInput(
            session=session,
            **turn,
            run=assist.PipelineRun(hass, context=context, pipeline=pipeline, **options),
        ).execute(validate=True)


async def finished(turn, progress):
    """Run a turn. False if it went silent for so long that nothing will come."""
    task = asyncio.ensure_future(turn)
    try:
        while not task.done():
            progress.clear()
            waiter = asyncio.ensure_future(progress.wait())
            try:
                done, _ = await asyncio.wait(
                    (task, waiter),
                    timeout=SILENT_SECONDS,
                    return_when=asyncio.FIRST_COMPLETED,
                )
            finally:
                waiter.cancel()
            if not done:
                return False
        await task
        return True
    finally:
        if not task.done():
            task.cancel()
            await asyncio.gather(task, return_exceptions=True)


def failed(event, ai):
    """What to say instead, when this event means something is not running."""
    data = event.data or {}
    if event.type == assist.PipelineEventType.ERROR:
        code = data.get("code") or ""
        if code == "stt-no-text-recognized":
            return None  # Nothing was said. The Trio plays its soft tone.
        if code.startswith("intent"):
            return AI_DOWN
        return STT_DOWN if code.startswith("stt") else None
    if event.type == assist.PipelineEventType.INTENT_END:
        response = (data.get("intent_output") or {}).get("response") or {}
        if response.get("response_type") != "error":
            return None
        code = (response.get("data") or {}).get("code")
        if not ai:
            # The built-in agent understood nothing, or took "tell me a poem" for
            # the name of a device. The AI normally gets both.
            return AI_DOWN if code in ("no_intent_match", "no_valid_targets") else None
        if not data.get("processed_locally") and code == "unknown":
            return AI_DOWN
    return None


def say(hass, pipeline, text, output):
    """A spoken message in the voice assistant's own voice."""
    options = dict(output)
    if pipeline.tts_voice:
        options[tts.ATTR_VOICE] = pipeline.tts_voice
    stream = tts.async_create_stream(
        hass, pipeline.tts_engine, pipeline.tts_language, options
    )
    stream.use_file_cache = False
    stream.async_set_message(text)
    return stream
