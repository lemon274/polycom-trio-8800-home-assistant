"""Offline test suite. Synthetic silence only, no LAN sockets."""

import asyncio
from io import BytesIO
import wave
from types import SimpleNamespace as NS
import unittest
from unittest.mock import AsyncMock, Mock, patch

from test_sip import HOST, TRIO, message
import custom_components.trio_local as t
from custom_components.trio_local import sip
from custom_components.trio_local import endpoint as ep


class Tests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        sip.configure(HOST, TRIO)
        self.trio = (TRIO, 5060)
        self.handler = AsyncMock()
        self.server = ep.Endpoint(self.handler, asyncio.create_task)
        self.server.connection_made(Mock())
        self.pipeline = NS(
            name="Trio Local",
            id="chosen",
            stt_engine="stt.any",
            tts_engine="tts.any",
            conversation_engine="conversation.any",
            wake_word_entity=None,
            wake_word_id=None,
        )
        self.user = NS(
            id="service",
            name=t.SERVICE_NAME,
            groups=[NS(id=t.GROUP_ID_USER)],
            is_owner=False,
            is_admin=False,
            is_active=True,
            system_generated=True,
            local_only=True,
            credentials=[],
        )
        self.hass = Mock()
        self.hass.data = {t.DATA_CONFIG: {}, t.KEY_ASSIST_PIPELINE: NS(pipeline_debug={})}
        self.hass.auth.async_get_user = AsyncMock(return_value=self.user)
        self.available = self.enterContext(
            patch.object(t.agent, "available", return_value=True)
        )
        self.pipelines = self.enterContext(
            patch.object(t.assist, "async_get_pipelines", return_value=[self.pipeline])
        )

    async def test_stages(self):
        opts = t.CONFIG_SCHEMA({"trio_local": {"host": HOST, "trio": TRIO}})["trio_local"]
        old = t.CONFIG_SCHEMA({"trio_local": {"host": HOST, "phone": TRIO}})
        self.assertEqual(old["trio_local"], opts)
        opts["user_id"] = "service"
        with patch.object(
            t.assist, "async_pipeline_from_audio_stream", autospec=True
        ) as call:
            await t.run(self.hass, opts, Mock())
            self.assertEqual(call.await_args.kwargs["pipeline_id"], "chosen")
            self.assertEqual(
                call.await_args.kwargs["start_stage"], t.assist.PipelineStage.STT
            )
            opts["wake_word"] = True
            with self.assertRaises(ValueError):
                await t.run(self.hass, opts, Mock())
            self.pipeline.wake_word_entity = "wake_word.openwakeword"
            self.pipeline.wake_word_id = "test"
            await t.run(self.hass, opts, Mock())
            self.assertEqual(
                call.await_args.kwargs["start_stage"], t.assist.PipelineStage.WAKE_WORD
            )

    async def test_follow_up(self):
        opts = {"wake_word": False, "user_id": "service", "pipeline": "Trio Local"}
        pcm = BytesIO()
        with wave.open(pcm, "wb") as wav:
            wav.setnchannels(1)
            wav.setsampwidth(2)
            wav.setframerate(16000)
            wav.writeframes(bytes(640))

        async def chunks():
            yield pcm.getvalue()

        kinds = t.assist.PipelineEventType
        for question in (True, False):

            async def pipeline(hass, *, event_callback, question=question, **kwargs):
                output = {
                    "conversation_id": "one",
                    "continue_conversation": question,
                    "response": {"speech": {"plain": {"speech": "Which light?"}}},
                }
                heard = {"stt_output": {"text": "lights off"}}
                event_callback(NS(type=kinds.STT_END, data=heard))
                event_callback(NS(type=kinds.INTENT_END, data={"intent_output": output}))
                event_callback(
                    NS(type=kinds.TTS_END, data={"tts_output": {"token": "x"}})
                )

            audio = Mock(play=AsyncMock(), follow=False)
            with (
                patch.object(
                    t.assist, "async_pipeline_from_audio_stream", side_effect=pipeline
                ) as call,
                patch.object(t.tts, "async_get_stream") as stream,
            ):
                stream.return_value.async_stream_result = chunks
                await t.run(self.hass, opts, audio)
            audio.play.assert_awaited_once()
            self.assertIs(audio.follow, question)
            self.assertEqual(
                [c.args for c in audio.show.call_args_list],
                [("heard", "lights off"), ("reply", "Which light?")],
            )
            # The first turn starts fresh. The next one continues it.
            self.assertEqual(
                call.call_args.kwargs["conversation_id"], None if question else "one"
            )

    async def test_forgets(self):
        from homeassistant.components.conversation import chat_log as c
        from homeassistant.helpers import llm

        def log(size):
            return NS(
                content=[
                    c.SystemContent(content="s" * 50000),
                    c.UserContent(content="lights off"),
                    c.AssistantContent(agent_id="a", content="x" * size),
                ]
            )

        async def used(size=10, quiet=5, answering=False):
            self.hass.data[t.DATA_CHAT_LOGS] = {"one": log(size)}
            opts = {
                "wake_word": False,
                "user_id": "service",
                "pipeline": "Trio Local",
                "conversation_id": "one",
                "answering": answering,
                "last_turn": t.time.monotonic() - quiet,
            }
            with patch.object(t.assist, "async_pipeline_from_audio_stream") as call:
                await t.run(self.hass, opts, Mock())
            return call.call_args.kwargs["conversation_id"]

        self.assertEqual(await used(), "one")  # The long instructions do not count.
        self.assertEqual(await used(quiet=110), "one")
        self.assertIsNone(await used(quiet=130))
        self.assertIsNone(await used(size=9000))
        self.assertEqual(await used(size=9000, quiet=130, answering=True), "one")
        # Results from tools count too.
        big = log(10)
        big.content.append(
            c.ToolResultContent(
                agent_id="a", tool_call_id="1", tool_name="t",
                result=llm.ToolResult(data={"x": "y" * 9000}),
            )
        )
        self.hass.data[t.DATA_CHAT_LOGS] = {"one": big}
        self.assertGreater(t.history(self.hass, "one"), t.MAX_HISTORY)
        self.assertEqual(t.history(self.hass, None), 0)

    async def test_bye_marks_question(self):
        async def ask(audio):
            audio.show("heard", "it’s  20°\r\nBYE sip:x")
            audio.show("reply", None)
            audio.show("reply", "😀" * 500)
            audio.follow = True

        for handler, marked in ((ask, True), (AsyncMock(), False)):
            server = ep.Endpoint(handler, asyncio.create_task)
            server.connection_made(Mock())
            with patch.object(
                asyncio.get_running_loop(),
                "create_datagram_endpoint",
                new=AsyncMock(return_value=(Mock(), None)),
            ):
                server.datagram_received(message(), self.trio)
                await asyncio.sleep(0)
                server.datagram_received(
                    message("ACK", ";tag=" + server.tag, ""), self.trio
                )
                await server.task
            sent = server.transport.sendto.call_args.args[0]
            self.assertTrue(sent.startswith(b"BYE "))
            self.assertEqual(b"\r\nX-Trio-Continue: 1\r\n" in sent, marked)
            texts = [
                c.args[0].partition(b"\r\n\r\n")
                for c in server.transport.sendto.call_args_list
                if c.args[0].startswith(b"MESSAGE ")
            ]
            self.assertEqual(len(texts), 2 if marked else 0)
            if marked:
                # One line, so words can never look like another message.
                self.assertEqual(texts[0][2].decode(), "it’s 20° BYE sip:x")
                self.assertIn(b"\r\nX-Trio-Text: heard\r\n", texts[0][0])
                self.assertEqual(texts[1][2].decode(), "😀" * 225)
                self.assertLess(sum(map(len, texts[1])), 1472)
            sends = server.transport.sendto.call_count
            server.show("heard", "too late")
            self.assertEqual(server.transport.sendto.call_count, sends)

    def test_fail_closed(self):
        for items in [[], [self.pipeline, self.pipeline]]:
            self.pipelines.return_value = items
            with self.assertRaises(ValueError):
                t.selected(self.hass, "Trio Local", False)
        self.pipelines.return_value = [self.pipeline]
        self.pipeline.tts_engine = None
        with self.assertRaises(ValueError):
            t.selected(self.hass, "Trio Local", False)
        self.user.is_admin = True
        with self.assertRaises(ValueError):
            t.check_user(self.user)

    async def test_identity(self):
        auth = self.hass.auth
        auth.async_get_users = AsyncMock(return_value=[])
        auth.async_create_system_user = AsyncMock(return_value=self.user)
        with patch.object(t, "Store") as store:
            store.return_value.async_load = AsyncMock(
                side_effect=[None, {"id": "service"}]
            )
            store.return_value.async_save = AsyncMock()
            self.assertEqual(await t.identity(self.hass), "service")
            self.assertEqual(await t.identity(self.hass), "service")
            auth.async_create_system_user.assert_awaited_once()

    async def test_source(self):
        with patch.object(ep, "parse") as parse:
            self.server.datagram_received(message(), ("192.0.2.51", 5060))
            parse.assert_not_called()
        audio = ep.Audio((TRIO, 2222), 121)
        audio.active = True
        pkt = audio.encoder.silence_frame()
        audio.datagram_received(pkt, (TRIO, 2223))
        self.assertTrue(audio.queue.empty())
        audio.datagram_received(pkt, (TRIO, 2222))
        self.assertEqual(len(audio.queue.get_nowait()), 640)
        audio.connection_made(Mock())
        await audio.play(bytes(1280))
        self.assertGreaterEqual(audio.transport.sendto.call_count, 2)

    async def test_call(self):
        loop = asyncio.get_running_loop()
        media = Mock()
        with patch.object(
            loop, "create_datagram_endpoint", new=AsyncMock(return_value=(media, None))
        ) as bind:
            self.server.datagram_received(message(), self.trio)
            await asyncio.sleep(0)
            self.handler.assert_not_called()
            bind.assert_awaited_once()
            self.assertEqual(
                bind.await_args.kwargs,
                {"local_addr": (HOST, 15062), "remote_addr": (TRIO, 2222)},
            )
            self.server.datagram_received(
                message("ACK", ";tag=" + self.server.tag, ""), self.trio
            )
            await self.server.task
            self.handler.assert_awaited_once()
            self.assertTrue(
                self.server.transport.sendto.call_args.args[0].startswith(b"BYE ")
            )
            media.close.assert_called_once()

    async def test_timeout(self):
        with (
            patch.object(ep, "ACK_SECONDS", 0.01),
            patch.object(
                asyncio.get_running_loop(),
                "create_datagram_endpoint",
                new=AsyncMock(return_value=(Mock(), None)),
            ),
        ):
            self.server.datagram_received(message(), self.trio)
            await self.server.task
            self.handler.assert_not_called()
            self.assertTrue(
                self.server.transport.sendto.call_args.args[0].startswith(b"BYE ")
            )


OPTIONS = {"host": HOST, "trio": TRIO, "pipeline": "x", "wake_word": False}


class StartTests(unittest.IsolatedAsyncioTestCase):
    async def test_startup_retries_until_it_works(self):
        tasks = []
        hass = NS(
            data={},
            services=NS(async_register=Mock()),
            bus=NS(async_listen_once=Mock()),
            async_create_background_task=lambda coro, name: tasks.append(
                asyncio.create_task(coro)
            ),
        )
        checks = Mock(side_effect=[ValueError("Missing pipeline"), None, None])
        bind = AsyncMock(side_effect=[OSError(99, "no address"), (None, None)])
        with (
            patch.object(t, "RETRY_SECONDS", 0),
            patch.object(t, "selected", checks),
            patch.object(t, "Link", return_value=AsyncMock()),
            patch.object(t, "identity", AsyncMock(return_value="u")),
            patch.object(
                asyncio.get_running_loop(), "create_datagram_endpoint", new=bind
            ),
            self.assertLogs(t._LOGGER, "WARNING") as logs,
        ):
            self.assertTrue(await t.async_setup(hass, {t.DOMAIN: OPTIONS}))
            await asyncio.wait_for(tasks[0], 5)
        self.assertEqual(bind.await_count, 2)
        self.assertIn(t.DOMAIN, hass.data)
        hass.bus.async_listen_once.assert_called_once()
        self.assertIn("Missing pipeline", logs.output[0])
        self.assertIn("no address", logs.output[1])
        self.assertIn("listening now", logs.output[2])
