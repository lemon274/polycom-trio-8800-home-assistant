"""End-of-speech checks on made-up speech. Offline."""

import random
import unittest

from custom_components.trio_local.speech import until_done

SECOND = 32000
random.seed(1)
HUM = b"".join(
    int(random.gauss(0, 12)).to_bytes(2, "little", signed=True) for _ in range(16000)
)


def speech(number):
    """Stand-in for speech: loud syllables with short dips. Only loudness matters."""
    pcm = b""
    for syllable in range({0: 5, 5: 6, 7: 10}[number]):
        top = 9000 - 700 * (syllable % 4)
        pcm += b"".join(
            int(max(-32000, min(32000, random.gauss(0, top)))).to_bytes(2, "little", signed=True)
            for _ in range(2400)
        )
        pcm += b"".join(
            int(random.gauss(0, 300)).to_bytes(2, "little", signed=True) for _ in range(800)
        )
    return pcm[:-1600]


def hum(seconds):
    return (HUM * 20)[: int(seconds * 16000) * 2]


async def heard(pcm, answering):
    """Seconds passed on before the turn was judged finished."""

    async def stream():
        for i in range(0, len(pcm), 640):
            yield pcm[i : i + 640]

    return sum([len(x) async for x in until_done(stream(), answering)]) / SECOND


class Tests(unittest.IsolatedAsyncioTestCase):
    def soon(self, end, spoken):
        self.assertGreater(end, spoken + 0.2)
        self.assertLess(end, spoken + 1.4)

    async def test_immediate_answer(self):
        said = speech(5)
        for lead in (0, 0.1, 0.3, 0.6, 1, 2, 3):
            with self.subTest(lead=lead):
                end = await heard(hum(lead) + said + hum(16), True)
                self.soon(end, lead + len(said) / SECOND)

    async def test_one_breath(self):
        said = speech(7)
        for skip in (0.6, 0.7, 0.8, 0.9):
            with self.subTest(skip=skip):
                rest = said[int(skip * 16000) * 2 :]
                end = await heard(rest + hum(16), False)
                self.soon(end, len(rest) / SECOND)

    async def test_pause_after_wake_word(self):
        tail, said = speech(0)[-int(0.25 * 16000) * 2 :], speech(5)
        for gap in (0.8, 1.5, 3):
            with self.subTest(gap=gap):
                end = await heard(tail + hum(gap) + said + hum(16), False)
                self.soon(end, 0.25 + gap + len(said) / SECOND)

    async def test_short_pauses_do_not_add_up(self):
        said = speech(5)
        pcm = said + hum(0.4) + said + hum(0.4) + said
        self.soon(await heard(pcm + hum(16), True), len(pcm) / SECOND)

    async def test_one_word(self):
        said = speech(0)[-int(0.25 * 16000) * 2 :]
        for lead in (0, 0.5, 2):
            with self.subTest(lead=lead):
                end = await heard(hum(lead) + said + hum(16), True)
                self.assertGreater(end, lead + 0.4)
                self.assertLess(end, lead + 0.25 + 1.6)

    async def test_noise_before_command(self):
        knock, said = speech(5)[: int(0.15 * 16000) * 2], speech(5)
        pcm = hum(0.55) + knock + hum(1.2) + said
        self.soon(await heard(pcm + hum(16), False), len(pcm) / SECOND)

    async def test_quiet_background_talk(self):
        far = b"".join(
            (x // 25).to_bytes(2, "little", signed=True)
            for x in memoryview(speech(7)).cast("h")
        )
        said = speech(5)
        self.soon(await heard(said + far * 6, True), len(said) / SECOND)

    async def test_nobody_speaks(self):
        self.assertLess(await heard(hum(16), True), 5.1)
