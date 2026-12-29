"""Synthetic fixture from the sanitized Line 2 offer. No captured identifiers."""

import unittest
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).parents[1] / "custom_components/trio_local"))
import sip

HOST, PHONE = "192.0.2.10", "192.0.2.50"
sip.configure(HOST, PHONE)

SDP = (
    f"v=0\r\nc=IN IP4 {PHONE}\r\nm=audio 2222 RTP/AVP 121 0 8\r\n"
    "a=rtpmap:121 opus/48000/2\r\na=sendrecv\r\n"
)


def message(method="INVITE", tag="", body=SDP):
    return (
        f"{method} {sip.URI} SIP/2.0\r\n"
        f"Via: SIP/2.0/UDP {PHONE}:5060;branch=z9hG4bK-test\r\n"
        f"From: <sip:trio8800@{HOST}>;tag=remote\r\n"
        f"To: <{sip.URI}>{tag}\r\nCall-ID: fixture\r\n"
        f"CSeq: 1 {method}\r\nContent-Type: application/sdp\r\n"
        f"Content-Length: {len(body)}\r\n\r\n{body}"
    ).encode()


class OfferTests(unittest.TestCase):
    def test_trio(self):
        req = sip.parse(message())
        self.assertEqual(sip.offer(req), (2222, 121))
        self.assertIn(b"BYE sip:trio8800@192.0.2.50:5060", req.bye("local", 5060))
        bye = sip.parse(message("BYE", ";tag=local", ""))
        self.assertEqual(bye.key, req.key)
        self.assertIn(b"SIP/2.0 200 OK", bye.reply("200 OK", "local"))

    def test_bad_offer(self):
        for sdp in (
            SDP.replace("2.50", "2.51"),
            SDP.replace("opus", "PCMU"),
            SDP.replace("RTP/AVP", "RTP/SAVP"),
            SDP + "m=video 0 RTP/AVP 96\r\n",
        ):
            self.assertIsNone(sip.offer(sip.parse(message(body=sdp))))
        for data in (
            message().replace(b"trio8800", b"unknown"),
            message().replace(b"2.10>", b"2.11>"),
        ):
            self.assertIsNone(sip.parse(data))
