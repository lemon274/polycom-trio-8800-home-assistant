"""Single-dialog endpoint. One bounded Assist run per acknowledged call."""

import asyncio
import logging
import secrets
import weakref
from collections import deque

import opuslib_next
from voip_utils.rtp_audio import RtpOpusInput, RtpOpusOutput

from . import sip
from .sip import offer, parse

_LOGGER = logging.getLogger(__name__)
MAX_SECONDS = 60
ACK_SECONDS = 5
IDLE_SECONDS = 5


class Audio(asyncio.DatagramProtocol):
    def __init__(self, peer, payload):
        self.peer = peer
        self.payload = payload
        self.decoder = RtpOpusInput(opus_payload_type=payload)
        # The pinned raw codec wrappers allocate native states without destructors.
        weakref.finalize(self, opuslib_next.api.decoder.destroy, self.decoder._decoder)
        self.encoder = RtpOpusOutput(opus_payload_type=payload)
        weakref.finalize(self, opuslib_next.api.encoder.destroy, self.encoder._encoder)
        self.queue = asyncio.Queue(maxsize=250)
        self.active = False
        self.follow = False
        self.show = lambda kind, text: None
        self.transport = None

    def connection_made(self, transport):
        self.transport = transport

    def datagram_received(self, data, addr):
        if not self.active or addr != self.peer or not 12 < len(data) <= 1500:
            return
        if data[0] != 128 or data[1] & 127 != self.payload or self.queue.full():
            return
        try:
            pcm = self.decoder.process_packet(data, 16000, 2, 1)
        except Exception:  # noqa: BLE001 - keep private data out of exception logs
            return  # Never log packet data or decoder exceptions.
        if pcm:
            self.queue.put_nowait(pcm)

    async def stream(self):
        try:
            while self.active:
                async with asyncio.timeout(IDLE_SECONDS):
                    chunk = await self.queue.get()
                yield chunk
        finally:
            self.active = False

    async def play(self, pcm):
        self.active = False
        # Pace 20 ms of mono 16-bit 16 kHz PCM per frame.
        loop = asyncio.get_running_loop()
        due = loop.time()
        for offset in range(0, len(pcm) + 640, 640):
            block = pcm[offset : offset + 640].ljust(640, b"\x00")
            for packet in self.encoder.process_audio(block, 16000, 2, 1):
                await asyncio.sleep(max(0, due - loop.time()))
                self.transport.sendto(packet)
                due = max(due + 0.020, loop.time())
        await asyncio.sleep(0.12)


class Endpoint(asyncio.DatagramProtocol):
    def __init__(self, run_assist, create_task):
        self.run_assist = run_assist
        self.create_task = create_task
        self.recent = deque(maxlen=32)
        self.task = None
        self.transport = None
        self.closed = False

    def connection_made(self, transport):
        self.transport = transport

    def send(self, data, peer):
        if not self.closed and peer[0] == sip.TRIO:
            self.transport.sendto(data, peer)

    def datagram_received(self, data, addr):
        if self.closed or addr[0] != sip.TRIO or not 1024 <= addr[1] <= 65535:
            return
        req = parse(data)
        if req is None:
            return
        if self.task is not None:
            same = addr == self.peer and req.key == self.invite.key
            if req.method == "INVITE":
                if same and req.seq == self.invite.seq:
                    self.send(self.answer, addr)
                else:
                    self.send(req.reply("486 Busy Here", secrets.token_hex(8)), addr)
            elif same and req.method == "CANCEL" and req.seq == self.invite.seq:
                if self.accepted:
                    self.send(req.reply("481 Call Does Not Exist", self.tag), addr)
                else:
                    self.send(req.reply("200 OK", self.tag), addr)
                    self.send(
                        self.invite.reply("487 Request Terminated", self.tag), addr
                    )
                    self.task.cancel()
            elif (
                same
                and self.accepted
                and req.headers["to"].endswith(";tag=" + self.tag)
            ):
                if req.method == "ACK" and req.seq == self.invite.seq:
                    self.ack.set()
                elif req.method == "BYE":
                    self.remote_end = True
                    self.send(req.reply("200 OK", self.tag), addr)
                    self.task.cancel()
            return
        if req.method != "INVITE" or req.key in self.recent:
            return
        self.tag = secrets.token_hex(12)
        if not (media := offer(req)):
            self.send(req.reply("488 Not Acceptable Here", self.tag), addr)
            return
        self.recent.append(req.key)
        self.invite, self.peer = req, addr
        self.ack = asyncio.Event()
        self.accepted = self.remote_end = False
        self.answer = req.reply("100 Trying", self.tag)
        self.send(self.answer, addr)
        self.task = self.create_task(self.session(*media))
        self.task.add_done_callback(self.finished)

    def finished(self, task):
        if self.task is task:
            self.task = None
            self.invite = self.answer = None

    async def session(self, port, payload):
        transport = audio = None
        try:
            async with asyncio.timeout(MAX_SECONDS):
                peer = (sip.TRIO, port)
                audio = Audio(peer, payload)
                audio.show = self.show
                (
                    transport,
                    _,
                ) = await asyncio.get_running_loop().create_datagram_endpoint(
                    lambda: audio, local_addr=sip.MEDIA, remote_addr=peer
                )
                self.answer = self.invite.reply("200 OK", self.tag, payload)
                self.accepted = True
                # The first words can arrive right behind the ACK.
                audio.active = True
                async with asyncio.timeout(ACK_SECONDS):
                    for delay in (0.5, 1, 2, 2):
                        self.send(self.answer, self.peer)
                        try:
                            await asyncio.wait_for(self.ack.wait(), delay)
                            break
                        except TimeoutError:
                            continue
                if self.ack.is_set():
                    await self.run_assist(audio)
        except TimeoutError:
            _LOGGER.info("Trio call timed out")
        except Exception:  # noqa: BLE001 - keep private data out of exception logs
            _LOGGER.warning(
                "Trio call failed; check local audio and pipeline availability"
            )
            if not self.accepted:
                self.send(
                    self.invite.reply("503 Service Unavailable", self.tag), self.peer
                )
        finally:
            if transport is not None:
                audio.active = False
                transport.close()
            if self.accepted and not self.remote_end:
                follow = audio is not None and audio.follow
                self.send(self.invite.bye(self.tag, self.peer[1], follow), self.peer)

    def show(self, kind, text):
        """Put words on the Trio's screen. Losing one does no harm."""
        if self.task is None or not self.accepted or self.remote_end or not text:
            return
        seq = 1 if kind == "heard" else 2
        self.send(
            self.invite.words(self.tag, self.peer[1], seq, kind, text), self.peer
        )

    async def close(self):
        if self.task is not None:
            self.task.cancel()
            await asyncio.gather(self.task, return_exceptions=True)
        self.closed = True
        if self.transport:
            self.transport.close()
