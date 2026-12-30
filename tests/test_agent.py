"""What happens while the AI is off. Runs a real, empty Home Assistant."""

import asyncio
import tempfile
import unittest
import wave
from io import BytesIO
from types import SimpleNamespace as NS
from unittest.mock import AsyncMock, Mock, patch

import custom_components.trio_local as t
from custom_components.trio_local import agent
from homeassistant import auth, bootstrap, config_entries, loader
from homeassistant.components import assist_pipeline, conversation, stt, tts
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers import intent
from homeassistant.helpers import device_registry
from homeassistant.setup import async_setup_component


def silence(frames):
    out = BytesIO()
    with wave.open(out, "wb") as wav:
        wav.setparams((1, 2, 16000, 0, "NONE", ""))
        wav.writeframes(bytes(2 * frames))
    return out.getvalue()


class Speech(stt.SpeechToTextEntity):
    _attr_name = "ears"
    supported_languages = ["en"]
    supported_formats = [stt.AudioFormats.WAV]
    supported_codecs = [stt.AudioCodecs.PCM]
    supported_bit_rates = [stt.AudioBitRates.BITRATE_16]
    supported_sample_rates = [stt.AudioSampleRates.SAMPLERATE_16000]
    supported_channels = [stt.AudioChannels.CHANNEL_MONO]
    text = ""

    async def async_process_audio_stream(self, metadata, stream):
        async for _ in stream:
            pass
        if self.text is None:
            return stt.SpeechResult(None, stt.SpeechResultState.ERROR)
        return stt.SpeechResult(self.text, stt.SpeechResultState.SUCCESS)


class Voice(tts.TextToSpeechEntity):
    _attr_name = "voice"
    supported_languages = ["en"]
    default_language = "en"
    supported_options = [
        "voice",
        "preferred_format",
        "preferred_sample_rate",
        "preferred_sample_channels",
        "preferred_sample_bytes",
    ]

    async def async_get_tts_audio(self, message, language, options):
        return "wav", silence(1000 + len(message))


class Brain(conversation.ConversationEntity):
    _attr_name = "brain"
    supported_languages = "*"
    fail = None

    async def _async_handle_message(self, user_input, chat_log):
        self.asked = user_input.text
        if self.fail == "hang":
            await asyncio.sleep(60)
        if self.fail:
            raise self.fail
        response = intent.IntentResponse(language="en")
        response.async_set_speech("I am the AI")
        return conversation.ConversationResult(
            response=response, conversation_id=chat_log.conversation_id
        )


class Home(unittest.IsolatedAsyncioTestCase):
    """A real, empty Home Assistant with made-up ears, voice and AI."""

    async def asyncSetUp(self):
        folder = self.enterContext(tempfile.TemporaryDirectory())
        self.hass = hass = HomeAssistant(folder)
        hass.config.skip_pip = True
        loader.async_setup(hass)
        hass.config_entries = config_entries.ConfigEntries(hass, {})
        device_registry.async_setup(hass)
        hass.auth = await auth.auth_manager_from_config(hass, [], [])
        del hass.data[device_registry.DATA_REGISTRY]
        await bootstrap.async_load_base_functionality(hass)
        for name in ("homeassistant", "conversation", "stt", "tts", "assist_pipeline"):
            self.assertTrue(await async_setup_component(hass, name, {}), name)
        self.ears, self.voice, self.brain = Speech(), Voice(), Brain()
        for domain, entity in (
            ("stt", self.ears), ("tts", self.voice), ("conversation", self.brain),
        ):
            await hass.data["entity_components"][domain].async_add_entities([entity])
        store = hass.data[assist_pipeline.pipeline.KEY_ASSIST_PIPELINE].pipeline_store
        self.pipeline = await store.async_create_item(
            {
                "name": "Trio Local", "language": "en",
                "conversation_engine": "conversation.brain", "conversation_language": "*",
                "stt_engine": "stt.ears", "stt_language": "en",
                "tts_engine": "tts.voice", "tts_language": "en", "tts_voice": None,
                "wake_word_entity": None, "wake_word_id": None,
                "prefer_local_intents": True,
            }
        )
        hass.states.async_set("light.kitchen", "off", {"friendly_name": "Kitchen light"})
        self.options = {"wake_word": False, "pipeline": "Trio Local"}
        self.options["user_id"] = await t.identity(hass)
        self.enterContext(patch.object(t, "selected", return_value=self.pipeline))

    async def asyncTearDown(self):
        await self.hass.async_stop(force=True)

    async def ask(self, text):
        self.ears.text = text

        async def sound():
            yield bytes(640)

        audio = Mock(play=AsyncMock(), stream=sound, follow=False)
        with patch.object(t, "until_done", lambda stream, answering: stream):
            await t.run(self.hass, self.options, audio)
        shown = [c.args[1] for c in audio.show.call_args_list if c.args[0] == "reply"]
        spoken = [len(c.args[0]) // 2 - 1000 for c in audio.play.await_args_list]
        # The length tells which words were played.
        self.assertEqual(spoken, [len(x) for x in shown])
        return shown


class Tests(Home):
    async def test_answers(self):
        self.assertEqual(await self.ask("why is the sky blue"), ["I am the AI"])

    async def test_agent_fails(self):
        for problem in (HomeAssistantError("secret address"), RuntimeError("x")):
            self.brain.fail = problem
            self.assertEqual(await self.ask("why is the sky blue"), [agent.AI_DOWN])

    async def test_agent_hangs(self):
        self.brain.fail = "hang"
        with patch.object(agent, "SILENT_SECONDS", 0.3):
            self.assertEqual(await self.ask("why is the sky blue"), [agent.AI_DOWN])

    async def test_agent_missing(self):
        """Home Assistant started while the AI computer was off."""
        await self.brain.async_remove()
        self.assertFalse(await agent.available(self.hass, "conversation.brain"))
        self.assertEqual(await self.ask("why is the sky blue"), [agent.AI_DOWN])
        shown = await self.ask("what time is it")
        self.assertEqual(len(shown), 1)
        self.assertNotIn(agent.AI_DOWN, shown)

    async def test_agent_missing_odd_request(self):
        """The built-in agent takes some requests for the name of a device."""
        await self.brain.async_remove()
        said = await self.ask("turn on a poem about a cruise")
        self.assertEqual(said, [agent.AI_DOWN])

    async def test_speech(self):
        self.assertEqual(await self.ask(None), [agent.STT_DOWN])
        # Nothing said is not a fault. The Trio plays its soft tone.
        self.assertEqual(await self.ask(""), [])

    async def test_server_off(self):
        """The agent is there, but nothing answers at its address."""
        server = await asyncio.start_server(lambda r, w: w.close(), "127.0.0.1", 0)
        port = server.sockets[0].getsockname()[1]
        with patch.object(agent.er, "async_get") as registry:
            registry.return_value.async_get.return_value = NS(config_entry_id="x")
            entry = NS(data={"base_url": f"http://127.0.0.1:{port}/v1"})
            with patch.object(
                self.hass.config_entries, "async_get_entry", return_value=entry
            ):
                self.assertTrue(await agent.available(self.hass, "conversation.brain"))
                server.close()
                self.assertFalse(await agent.available(self.hass, "conversation.brain"))
                entry.data = {"base_url": "http://[bad"}
                self.assertTrue(await agent.available(self.hass, "conversation.brain"))


if __name__ == "__main__":
    unittest.main()
