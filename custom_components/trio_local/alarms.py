"""Alarms by voice. Home Assistant has timers of its own, but no alarm clock."""

import re
from datetime import datetime, timedelta

from homeassistant.components.conversation import get_agent_manager
from homeassistant.helpers.storage import Store
from homeassistant.util import dt as dt_util

SET = [
    "(set|create|make|add) [(a|an|my|the|another)] alarm (for|at) {when}",
    "(set|create|make|add) [(a|an|my|the|another)] {when} alarm",
    "wake (me|us) [up] (at|for) {when}",
]
CANCEL = [
    "(cancel|delete|remove|clear|turn off) [all] [(the|my|all)] [my] (alarm|alarms)",
    "(cancel|delete|remove|clear|turn off) [(the|my)] {when} alarm",
    "(cancel|delete|remove|clear|turn off) [(the|my)] alarm (for|at) {when}",
]
ASK = [
    "(what|which) alarms [(do I have|are there|are set)] [set]",
    "do I have (a|an|any) (alarm|alarms) [set]",
    "(when|what time) is [(my|the)] [next] alarm [set] [for]",
]
WORDS = {
    word: number
    for number, word in enumerate(
        "zero one two three four five six seven eight nine ten eleven twelve thirteen "
        "fourteen fifteen sixteen seventeen eighteen nineteen".split()
    )
} | {"twenty": 20, "thirty": 30, "forty": 40, "fifty": 50, "oh": 0, "quarter": 15}
DAYS = ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
KEEP_SECONDS = 300
MOST = 20


def numbers(text):
    """'six thirty five' -> '6 35'."""
    out, tens = [], False
    for word in text.split():
        value = WORDS.get(word)
        if value is None:
            out.append(word)
            tens = False
        elif tens and 0 < value < 10:
            out[-1] = str(int(out[-1]) + value)
            tens = False
        else:
            out.append(str(value))
            tens = value in (20, 30, 40, 50)
    return " ".join(out)


def parse(text, now):
    """The next moment that fits, or None. `now` has the time zone."""
    text = re.sub(r"\b([ap])\.? ?m\b\.?", r"\1m", text.lower())
    text = numbers(re.sub(r"[^a-z0-9: ]", " ", text.replace(".", ":").replace("-", " ")))
    if re.search(r"\b(every|each|weekdays?|weekends?|daily)\b", text):
        raise ValueError("Sorry, I can only set alarms for one time, not repeating ones.")
    day = None
    if "tomorrow" in text:
        day = (now + timedelta(days=1)).date()
    for index, name in enumerate(DAYS):
        if re.search(rf"\b{name}\b", text):
            day = (now + timedelta(days=(index - now.weekday()) % 7)).date()
    half = None
    if re.search(r"\b(am|morning)\b|\d(am)\b", text):
        half = "am"
    if re.search(r"\b(pm|afternoon|evening|tonight|night)\b|\d(pm)\b", text):
        half = "pm"
    text = re.sub(r"(?<=\d)[ap]m\b", "", text)
    if re.search(r"\b(noon|midday)\b", text):
        hour, minute, half = 12, 0, "pm"
    elif re.search(r"\bmidnight\b", text):
        hour, minute, half = 0, 0, "24"
    elif found := re.search(r"\bhalf past (\d{1,2})\b", text):
        hour, minute = int(found[1]), 30
    elif found := re.search(r"\b(\d{1,2}) (?:minutes? )?(past|to) (\d{1,2})\b", text):
        hour, minute = int(found[3]), int(found[1])
        if found[2] == "to":
            hour, minute = (hour - 1) or (12 if hour == 1 else 0), 60 - minute
    elif found := re.search(r"\b(\d{1,2})[: ](\d) (\d)\b", text):
        hour, minute = int(found[1]), int(found[2] + found[3])
    elif found := re.search(r"\b(\d{1,2})[: ]([0-5]\d)\b", text):
        hour, minute = int(found[1]), int(found[2])
    elif found := re.search(r"\b(\d{1,2})([0-5]\d)\b", text):
        hour, minute = int(found[1]), int(found[2])
    elif found := re.search(r"\b(\d{1,2})\b", text):
        hour, minute = int(found[1]), 0
    else:
        return None
    if hour > 23 or minute > 59:
        return None
    if hour > 12 or hour == 0:
        hours = [hour]
    elif half:
        hours = [hour % 12 + (12 if half == "pm" else 0)]
    else:
        hours = [hour % 12, hour % 12 + 12]
        if day and day != now.date():
            hours = hours[:1] if hour != 12 else hours[1:]  # "7 tomorrow": the morning.
    options = []
    for offset in (0, 1, 7):
        date = (day or now.date()) + timedelta(days=offset)
        if day and offset == 1 or not day and offset == 7:
            continue
        options += [
            moment
            for h in hours
            if (moment := datetime(date.year, date.month, date.day, h, minute, tzinfo=now.tzinfo)) > now
        ]
    return min(options, default=None)


def words(moment, now):
    """7 AM tomorrow."""
    clock = f"{moment.hour % 12 or 12}{f':{moment.minute:02}' if moment.minute else ''} {'AM' if moment.hour < 12 else 'PM'}"
    days = (moment.date() - now.date()).days
    if days == 0:
        return f"{clock} today"
    return f"{clock} tomorrow" if days == 1 else f"{clock} on {DAYS[moment.weekday()].title()}"


class Alarms:
    """The alarm list. Saved as times only, so it survives a restart."""

    def __init__(self, hass, changed):
        self.hass, self.changed = hass, changed
        self.store = Store(hass, 1, "trio_local.alarms")
        self.items = []

    async def load(self):
        self.items = (await self.store.async_load() or {}).get("alarms", [])
        manager = get_agent_manager(self.hass)
        return [
            manager.register_trigger(sentences, action)
            for sentences, action in ((SET, self.set), (CANCEL, self.cancel), (ASK, self.ask))
        ]

    def current(self):
        """Alarms that rang a moment ago stay in the list, so the Trio cannot miss one."""
        now = dt_util.utcnow().timestamp()
        self.items = sorted((a for a in self.items if a["at"] > now - KEEP_SECONDS), key=lambda a: a["at"])
        return self.items

    def waiting(self):
        now = dt_util.utcnow().timestamp()
        return [a for a in self.current() if a["at"] > now]

    async def save(self):
        self.changed()
        await self.store.async_save({"alarms": self.items})

    async def set(self, user_input, result):
        now = dt_util.now()
        try:
            moment = parse(result.entities["when"].text, now)
        except ValueError as err:
            return str(err)
        if moment is None:
            return "Sorry, what time?"
        at = moment.timestamp()
        if len(self.waiting()) >= MOST:
            return "There are too many alarms already."
        if all(a["at"] != at for a in self.items):
            self.items.append({"id": f"alarm-{int(at)}", "at": at})
            await self.save()
        return f"Alarm set for {words(moment, now)}."

    async def cancel(self, user_input, result):
        now, gone = dt_util.now(), self.waiting()
        if not gone:
            return "There is no alarm set."
        if when := result.entities.get("when"):
            try:
                moment = parse(when.text, now)
            except ValueError as err:
                return str(err)
            gone = [a for a in gone if moment and same(a, moment, now)]
            if not gone:
                return "I can't find that alarm."
        self.items = [a for a in self.items if a not in gone]
        await self.save()
        return "Alarm cancelled." if len(gone) == 1 else f"{len(gone)} alarms cancelled."

    async def ask(self, user_input, result):
        now, items = dt_util.now(), self.waiting()
        if not items:
            return "There is no alarm set."
        times = [words(dt_util.as_local(dt_util.utc_from_timestamp(a["at"])), now) for a in items[:4]]
        if len(times) == 1:
            return f"Your alarm is set for {times[0]}."
        return f"You have {len(items)} alarms: {', '.join(times)}."


def same(alarm, moment, now):
    """"The 7 alarm" means the one at 7, morning or evening, whatever the day."""
    when = dt_util.as_local(dt_util.utc_from_timestamp(alarm["at"]))
    return (when.hour % 12, when.minute) == (moment.hour % 12, moment.minute)
