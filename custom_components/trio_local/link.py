"""The line between the Trio and Home Assistant outside of a voice request.

The Trio connects and keeps the connection open. Each side sends one JSON object
per line. To the Trio: lights, weather, timers, announcements and voice volume. From it: taps and
whether its debug mode is on. Nothing here is written to a log or a file.
"""

import asyncio
import base64
import json
import logging
import re
import time
from functools import partial

from homeassistant.components.conversation import get_agent_manager
from homeassistant.components.homeassistant.exposed_entities import (
    async_listen_entity_updates,
    async_should_expose,
)
from homeassistant.components.intent import TimerEventType, async_register_timer_handler
from homeassistant.const import EVENT_STATE_CHANGED
from homeassistant.core import Context, callback
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers import area_registry as ar
from homeassistant.helpers import device_registry as dr
from homeassistant.helpers import entity_registry as er

from .alarms import Alarms, numbers

_LOGGER = logging.getLogger(__name__)
DEVICE = "trio_local"
PORT = 15061
QUIET_SECONDS = 20
SETTLE_SECONDS = 0.15
FORECAST_SECONDS = 1800
MOST_BUTTONS = 60
VOICE = [
    "[(set|change|turn|put)] [(your|the)] (voice|assistant|talking|speaking) volume [(up|down)] [to] {level}",
    "[(set|change|turn|put)] [(your|the)] voice to {level}",
]
VOICE_UP = ["(speak|talk) (up|louder)", "turn your voice up", "turn up your voice"]
VOICE_DOWN = ["(speak|talk) (quieter|softer|more quietly|quietly)", "turn your voice down", "turn down your voice"]
OFF = ("unavailable", "unknown")


class Link:
    def __init__(self, hass, trio, user_id, weather=None):
        self.hass, self.trio, self.user_id, self.weather = hass, trio, user_id, weather
        self.debug = False
        self.writer = None
        self.server = None
        self.timers = {}
        self.sent = {}
        self.forecast = (0, None, None)
        self.dirty = asyncio.Event()
        # Changes with every start, so the Trio knows that Home Assistant forgot its timers.
        self.boot = str(time.time_ns())
        self.alarms = Alarms(hass, self.dirty.set)
        self.stops = []

    async def start(self, address):
        self.server = await asyncio.start_server(self.connected, *address, limit=65536)
        self.stops += await self.alarms.load()
        manager = get_agent_manager(self.hass)
        for sentences, step in ((VOICE, None), (VOICE_UP, 15), (VOICE_DOWN, -15)):
            self.stops.append(manager.register_trigger(sentences, partial(self.voice, step)))
        self.stops.append(async_register_timer_handler(self.hass, DEVICE, self.timer))
        self.stops.append(self.hass.bus.async_listen(EVENT_STATE_CHANGED, self.state))
        self.stops.append(async_listen_entity_updates(self.hass, "conversation", self.dirty.set))

    async def close(self):
        for stop in self.stops:
            stop()
        self.stops = []
        if self.server:
            self.server.close()
        if self.writer:
            self.writer.close()

    async def voice(self, step, user_input, result):
        """The assistant's own volume, apart from the music's. The Trio keeps it."""
        if step is None:
            text = numbers(re.sub(r"[^a-z0-9 ]", " ", result.entities["level"].text.lower()))
            if re.search(r"\b(max|maximum|full)\b|hundred", text):
                level = 100
            elif found := re.search(r"\d+", text):
                level = max(5, min(100, int(found[0])))
            elif found := re.search(r"\b(up|louder|higher|down|quieter|lower)\b", text):
                step = 15 if found[0] in ("up", "louder", "higher") else -15
            else:
                return "Sorry, what volume?"
        sent = await (self.send(voice=level) if step is None else self.send(louder=step))
        return "Okay, I sound like this now." if sent else "Sorry, I can't change that right now."

    @callback
    def state(self, event):
        if event.data["entity_id"].partition(".")[0] in ("light", "scene", "weather"):
            self.dirty.set()

    @callback
    def timer(self, kind, info):
        if kind is TimerEventType.CANCELLED:
            self.timers.pop(info.id, None)
        else:
            # A finished one stays for a while, so a Trio that was away still rings.
            done = time.monotonic() if kind is TimerEventType.FINISHED else None
            self.timers[info.id] = (info, done)
        self.dirty.set()

    # What the Trio shows

    def weather_now(self):
        entity = self.weather or next(iter(sorted(self.hass.states.async_entity_ids("weather"))), None)
        state = self.hass.states.get(entity) if entity else None
        if state is None or state.state in OFF:
            return entity, None
        degrees = state.attributes.get("temperature")
        return entity, {
            "sky": state.state,
            "now": None if degrees is None else round(degrees),
            "high": self.forecast[1],
            "low": self.forecast[2],
        }

    async def look_ahead(self, entity):
        """Today's high and low, asked for twice an hour."""
        if not entity or time.monotonic() < self.forecast[0]:
            return
        high = low = None
        for kind in ("daily", "twice_daily"):
            try:
                reply = await self.hass.services.async_call(
                    "weather",
                    "get_forecasts",
                    {"entity_id": entity, "type": kind},
                    blocking=True,
                    return_response=True,
                )
                day = (reply[entity]["forecast"] or [{}])[0]
                high, low = day.get("temperature"), day.get("templow")
                break
            except (HomeAssistantError, KeyError, TypeError):
                continue
        whole = [None if v is None else round(v) for v in (high, low)]
        self.forecast = (time.monotonic() + (FORECAST_SECONDS if high is not None else 300), *whole)

    def buttons(self):
        """Lights and scenes the person already allows voice assistants to use."""
        entities, devices, areas = er.async_get(self.hass), dr.async_get(self.hass), ar.async_get(self.hass)
        out = []
        for state in self.hass.states.async_all(("light", "scene")):
            if not async_should_expose(self.hass, "conversation", state.entity_id):
                continue
            entry = entities.async_get(state.entity_id)
            area = entry and entry.area_id
            if entry and not area and entry.device_id and (device := devices.async_get(entry.device_id)):
                area = device.area_id
            room = areas.async_get_area(area) if area else None
            out.append(
                {
                    "id": state.entity_id,
                    "name": state.name[:60],
                    "room": room.name[:60] if room else "",
                    "on": state.state == "on",
                    "off": state.domain == "light" and state.state in OFF,
                }
            )
        out.sort(key=lambda b: (b["id"].startswith("scene."), b["room"] == "", b["room"], b["name"]))
        return out[:MOST_BUTTONS]

    def countdowns(self):
        now = time.monotonic()
        for key, (_, done) in list(self.timers.items()):
            if done and now - done > 120:
                del self.timers[key]
        out = [
            {
                "id": info.id,
                "name": (info.name or "")[:60],
                "left": 0 if done else info.seconds_left,
                "paused": not done and not info.is_active,
                "alarm": False,
            }
            for info, done in self.timers.values()
        ]
        wall = time.time()
        out += [
            {"id": a["id"], "name": "", "left": max(0, round(a["at"] - wall)), "paused": False, "alarm": True}
            for a in self.alarms.current()
        ]
        return sorted(out, key=lambda t: t["left"])

    # The connection

    async def send(self, **message):
        writer = self.writer
        if writer is None:
            return False
        try:
            writer.write(json.dumps(message, separators=(",", ":")).encode() + b"\n")
            async with asyncio.timeout(10):
                await writer.drain()
        except (OSError, RuntimeError):
            writer.close()
            return False
        return True

    async def tell(self):
        """Sends whatever changed."""
        while True:
            self.dirty.clear()
            entity, weather = self.weather_now()
            await self.look_ahead(entity)
            entity, weather = self.weather_now()
            timers = self.countdowns()
            # Seconds tick by themselves on the Trio. Only the end moment matters here.
            wall = round(time.time())
            ends = [(t["id"], t["name"], t["paused"], t["left"] + (0 if t["paused"] else wall)) for t in timers]
            for key, value, known in (
                ("weather", weather, weather),
                ("buttons", buttons := self.buttons(), buttons),
                ("timers", timers, ends),
            ):
                old = self.sent.get(key)
                if key == "timers" and old is not None and close(old, known):
                    continue
                if key in self.sent and old == known:
                    continue
                self.sent[key] = known
                extra = {"boot": self.boot} if key == "timers" else {}
                if not await self.send(**{key: value}, **extra):
                    return
            try:
                async with asyncio.timeout(QUIET_SECONDS):
                    await self.dirty.wait()
                await asyncio.sleep(SETTLE_SECONDS)
            except TimeoutError:
                if not await self.send():
                    return

    async def connected(self, reader, writer):
        if (writer.get_extra_info("peername") or [""])[0] != self.trio:
            writer.close()
            return
        if self.writer:
            self.writer.close()  # The Trio restarted before the old line timed out.
        self.writer, self.sent = writer, {}
        teller = self.hass.async_create_background_task(self.tell(), "trio_local_link")
        try:
            while line := await reader.readline():
                await self.received(json.loads(line))
        except (OSError, ValueError, asyncio.IncompleteReadError):
            pass
        finally:
            teller.cancel()
            writer.close()
            if self.writer is writer:
                self.writer = None

    async def received(self, message):
        if not isinstance(message, dict):
            return
        if isinstance(message.get("debug"), bool):
            self.debug = message["debug"]
        if (tap := message.get("tap")) and any(tap == b["id"] for b in self.buttons()):
            domain = tap.partition(".")[0]
            try:
                await self.hass.services.async_call(
                    domain,
                    "turn_on" if domain == "scene" else "toggle",
                    {"entity_id": tap},
                    context=Context(user_id=self.user_id),
                )
            except HomeAssistantError:
                _LOGGER.warning("A button on the Trio did not work")
            self.sent.pop("buttons", None)  # Corrects the Trio if nothing changed.
            self.dirty.set()

    async def announce(self, text, pcm):
        if not await self.send(say=text, pcm=base64.b64encode(pcm).decode()):
            raise HomeAssistantError("The Trio is not connected")


def close(old, new):
    """The same timers, give or take the rounding of a second."""
    return len(old) == len(new) and all(
        a[:3] == b[:3] and abs(a[3] - b[3]) <= 1 for a, b in zip(old, new, strict=True)
    )
