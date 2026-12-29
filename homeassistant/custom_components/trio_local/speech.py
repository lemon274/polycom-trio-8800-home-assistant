"""Decide when the person has finished talking, by loudness.

Home Assistant's detector is deaf for its first 0.76 seconds and can miss short
answers, then waits 15 seconds. The Trio's microphone is nearly silent between
words, so loudness is dependable here.
"""

from contextlib import aclosing

# Counts are in 10 ms steps of mono 16-bit 16 kHz PCM.
STEP = 320
FLOOR = 150  # Mean level. An idle room reads about 15, speech is in the thousands.
SHARE = 0.08  # Anything this far below the loudest moment is background.
SPOKEN = 10
QUIET = 70
BLIP = 25  # A cough or a knock. Wait longer in case the command is still coming.
BLIP_QUIET = 150
WAKE_TAIL = 40  # The end of "Nabu" is not a command.
NO_SPEECH = 500


async def until_done(stream, answering):
    """Pass on all audio, ending shortly after speech stops."""
    ticks = spoken = quiet = top = 0
    rest = b""
    async with aclosing(stream):
        async for audio in stream:
            yield audio
            rest += audio
            while len(rest) >= STEP:
                samples = memoryview(rest[:STEP]).cast("h")
                rest = rest[STEP:]
                ticks += 1
                if not answering and ticks <= WAKE_TAIL:
                    continue
                level = sum(map(abs, samples)) / len(samples)
                top = max(top, level)
                if level > max(FLOOR, top * SHARE):
                    spoken += 1
                    quiet = 0
                else:
                    quiet += 1
                if quiet >= (QUIET if spoken >= BLIP else BLIP_QUIET):
                    if spoken >= SPOKEN:
                        return
                    spoken = 0
                if spoken < SPOKEN and ticks >= NO_SPEECH:
                    return
