"""Lights, weather, timers, alarms, announcements and privacy, on a real, empty Home Assistant."""

import asyncio
import base64
import json
import unittest
from datetime import datetime
from pathlib import Path
from unittest.mock import AsyncMock, patch
from zoneinfo import ZoneInfo

import custom_components.trio_local as t
from custom_components.trio_local import alarms, link
from homeassistant.components.assist_pipeline.runtime import KEY_ASSIST_PIPELINE
from homeassistant.components.homeassistant.exposed_entities import async_expose_entity
from homeassistant.components.intent.const import TIMER_DATA
from homeassistant.core import SupportsResponse
from homeassistant.exceptions import HomeAssistantError
from test_agent import Home


class Trio:
    """What the app does."""

    async def connect(self, port, **hello):
        self.reader, self.writer = await asyncio.open_connection("127.0.0.1", port, limit=1 << 21)
        self.state = {}
        self.tell(debug=False, **hello)
        return self

    def tell(self, **message):
        self.writer.write(json.dumps(message).encode() + b"\n")

    async def until(self, check):
        async with asyncio.timeout(4):
            while not check(self.state):
                self.state |= json.loads(await self.reader.readline())
        return self.state


class Tests(Home):
    async def asyncSetUp(self):
        await super().asyncSetUp()
        self.link = link.Link(self.hass, "127.0.0.1", self.options["user_id"])
        self.options["link"] = self.link
        await self.link.start(("127.0.0.1", 0))
        self.port = self.link.server.sockets[0].getsockname()[1]
        self.trio = await Trio().connect(self.port)

    async def asyncTearDown(self):
        self.trio.writer.close()
        await self.link.close()
        await super().asyncTearDown()

    async def test_buttons(self):
        used = []

        async def toggle(call):
            used.append((call.data["entity_id"], call.context.user_id))
            self.hass.states.async_set("light.kitchen", "on", {"friendly_name": "Kitchen light"})

        self.hass.services.async_register("light", "toggle", toggle)
        self.hass.states.async_set("light.secret", "on")
        await self.trio.until(lambda s: "buttons" in s)
        async_expose_entity(self.hass, "conversation", "light.kitchen", True)
        async_expose_entity(self.hass, "conversation", "light.secret", False)
        state = await self.trio.until(lambda s: len(s["buttons"]) == 1)
        self.assertEqual((state["buttons"][0]["id"], state["buttons"][0]["on"]), ("light.kitchen", False))
        self.trio.tell(tap="light.secret")
        self.trio.tell(tap="light.kitchen")
        await self.trio.until(lambda s: s["buttons"][0]["on"])
        self.assertEqual(used, [("light.kitchen", "" + self.options["user_id"])])

    async def test_weather(self):
        self.assertIsNone((await self.trio.until(lambda s: "weather" in s))["weather"])
        self.link.forecast = (0, None, None)
        self.hass.services.async_register(
            "weather", "get_forecasts",
            lambda call: {"weather.home": {"forecast": [{"temperature": 31.4, "templow": 21.6}]}},
            supports_response=SupportsResponse.ONLY,
        )
        self.hass.states.async_set("weather.home", "partlycloudy", {"temperature": 24.5})
        state = await self.trio.until(lambda s: s["weather"])
        self.assertEqual(state["weather"], {"sky": "partlycloudy", "now": 24, "high": 31, "low": 22})

    async def test_timer(self):
        await self.ask("set a timer for 5 minutes")
        state = await self.trio.until(lambda s: s.get("timers"))
        timer = state["timers"][0]
        self.assertAlmostEqual(timer["left"], 300, delta=1)
        self.assertEqual((timer["paused"], timer["alarm"]), (False, False))
        self.assertEqual(state["boot"], self.link.boot)
        await self.ask("pause the timer")
        await self.trio.until(lambda s: s["timers"][0]["paused"])
        await self.ask("cancel the timer")
        await self.trio.until(lambda s: not s["timers"])
        await self.ask("set a 10 minute timer for pizza")
        await self.trio.until(lambda s: s["timers"] and s["timers"][0]["name"] == "pizza")
        await self.ask("cancel the pizza timer")
        await self.trio.until(lambda s: not s["timers"])
        self.hass.data[TIMER_DATA].start_timer(link.DEVICE, None, None, 1, "en", name="pizza")
        await self.trio.until(lambda s: s["timers"])
        self.assertEqual(self.trio.state["timers"][0]["name"], "pizza")
        # The Trio counts down by itself. One that connects late still learns that it is over.
        await asyncio.sleep(1.2)
        self.assertEqual(self.link.countdowns()[0]["left"], 0)

    async def test_alarm(self):
        self.assertRegex((await self.ask("set an alarm for 6 30 am"))[0], "^Alarm set for 6:30 AM t(oday|omorrow).$")
        await self.trio.until(lambda s: s.get("timers") and s["timers"][0]["alarm"])
        self.assertRegex((await self.ask("what alarms do I have"))[0], "^Your alarm is set for 6:30 AM")
        self.assertRegex((await self.ask("wake me up at 7 tomorrow"))[0], "^Alarm set for 7 AM tomorrow.$")
        self.assertEqual(await self.ask("set an alarm for 7 every day"), ["Sorry, I can only set alarms for one time, not repeating ones."])
        self.assertEqual(await self.ask("cancel my 7 am alarm"), ["Alarm cancelled."])
        # A restart keeps them.
        again = alarms.Alarms(self.hass, lambda: None)
        again.items = (await again.store.async_load())["alarms"]
        self.assertEqual(len(again.waiting()), 1)
        self.assertEqual(await self.ask("cancel the alarm"), ["Alarm cancelled."])
        self.assertEqual(await self.ask("cancel all my alarms"), ["There is no alarm set."])

    async def test_voice_volume(self):
        for words, message in (
            ("set your voice volume to 60 percent", {"voice": 60}),
            ("voice volume thirty five", {"voice": 35}),
            ("set the assistant volume to max", {"voice": 100}),
            ("turn the voice volume up", {"louder": 15}),
            ("speak up", {"louder": 15}),
            ("talk quieter", {"louder": -15}),
        ):
            self.trio.state = {}
            self.assertEqual(await self.ask(words), ["Okay, I sound like this now."], words)
            await self.trio.until(lambda s: s.items() >= message.items())

    async def test_only_the_trio(self):
        self.link.trio = "192.0.2.50"
        other = await Trio().connect(self.port)
        async with asyncio.timeout(2):
            try:
                self.assertEqual(await other.reader.read(), b"")
            except ConnectionResetError:
                pass
        other.writer.close()

    async def test_reconnect(self):
        await self.trio.until(lambda s: "buttons" in s)
        second = await Trio().connect(self.port)
        await second.until(lambda s: "buttons" in s and "timers" in s)
        second.tell(debug=True)
        async with asyncio.timeout(2):
            while not self.link.debug:
                await asyncio.sleep(0.01)
        self.assertIsNotNone(self.link.writer)
        second.writer.close()

    async def test_announce(self):
        await self.trio.until(lambda s: "timers" in s)
        await self.link.announce("The washing is done", bytes(64000))
        state = await self.trio.until(lambda s: "say" in s)
        self.assertEqual((state["say"], len(base64.b64decode(state["pcm"]))), ("The washing is done", 64000))
        self.trio.writer.close()
        await self.link.close()
        self.link.writer = None
        with self.assertRaises(HomeAssistantError):
            await self.link.announce("x", b"")

    async def test_nothing_is_kept(self):
        kept = self.hass.data[KEY_ASSIST_PIPELINE].pipeline_debug
        await self.ask("why is the sky blue")
        await asyncio.sleep(0.1)
        self.assertFalse(kept.get(self.pipeline.id))
        self.assertEqual(list(Path(self.hass.config.path("tts")).glob("*")), [])
        self.link.debug = True
        await self.ask("why is the grass green")
        self.assertEqual(len(kept[self.pipeline.id]), 1)

    async def test_setup(self):
        """The whole component, from its settings to an announcement."""
        with (
            patch.object(t, "identity", AsyncMock(return_value=self.options["user_id"])),
            patch.object(t, "PORT", 0),
            patch.object(asyncio.get_running_loop(), "create_datagram_endpoint", AsyncMock()),
            patch.object(t.sip if hasattr(t, "sip") else t, "SIGNAL", ("127.0.0.1", 0)),
            patch.object(link.Link, "announce", AsyncMock()) as said,
        ):
            await t.start(self.hass, {"wake_word": False, "pipeline": "Trio Local"})
            await self.hass.services.async_call("trio_local", "announce", {"message": "Dinner"}, blocking=True)
            self.assertEqual(said.await_args.args[0], "Dinner")
            self.assertEqual(len(said.await_args.args[1]), 2 * (1000 + len("Dinner")))


class Clock(unittest.TestCase):
    def test_words(self):
        now = datetime(2026, 12, 30, 14, 5, tzinfo=ZoneInfo("Europe/London"))  # A Wednesday.
        for text, expected in {
            "7": "30 19:00", "7 am": "31 07:00", "7am": "31 07:00", "seven thirty": "30 19:30",
            "6:45 in the morning": "31 06:45", "6 45 p.m.": "30 18:45", "half past six": "30 18:30",
            "quarter to eight": "30 19:45", "ten past 9 tonight": "30 21:10", "noon": "31 12:00",
            "midnight": "31 00:00", "14:30": "30 14:30", "7 tomorrow": "31 07:00", "2": "31 02:00",
            "tomorrow at 5 pm": "31 17:00", "six on friday": "01 06:00", "wednesday at 8 am": "06 08:00",
            "wednesday at 8 pm": "30 20:00", "630": "30 18:30", "twelve fifteen am": "31 00:15",
            "quarter to one": "31 00:45", "eight oh five": "30 20:05", "12 tomorrow": "31 12:00",
        }.items():
            with self.subTest(text):
                self.assertEqual(format(alarms.parse(text, now), "%d %H:%M"), expected)
        for text in ("breakfast", "99"):
            with self.subTest(text):
                self.assertIsNone(alarms.parse(text, now))
        with self.assertRaises(ValueError):
            alarms.parse("7 every weekday", now)


if __name__ == "__main__":
    unittest.main()
