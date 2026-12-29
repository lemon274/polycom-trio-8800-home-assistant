"""Direct inbound SIP only. Never resolve or route to a header-supplied host."""

import re
import secrets
from dataclasses import dataclass

HOST = PHONE = URI = REMOTE = ""
SIGNAL = MEDIA = ("", 0)


def configure(host, phone):
    """Set the only two addresses this module will ever talk to."""
    global HOST, PHONE, SIGNAL, MEDIA, URI, REMOTE
    HOST, PHONE = host, phone
    SIGNAL, MEDIA = (host, 15060), (host, 15062)
    URI = f"sip:homeassistant@{host}:15060"
    REMOTE = f"sip:trio8800@{phone}"


ALIASES = {
    "v": "via",
    "f": "from",
    "t": "to",
    "i": "call-id",
    "l": "content-length",
    "m": "contact",
    "c": "content-type",
}
REQUIRED = ("Via", "From", "To", "Call-ID", "CSeq")


@dataclass
class Request:
    method: str
    headers: dict[str, str]
    body: str

    @property
    def key(self):
        return self.headers["call-id"], self.headers["from"]

    @property
    def seq(self):
        return self.headers["cseq"].split()[0]

    def reply(self, status, tag, payload=None):
        lines = ["SIP/2.0 " + status]
        for field in REQUIRED:
            value = self.headers[field.lower()]
            if field == "To" and ";tag=" not in value.lower():
                value += ";tag=" + tag
            lines.append(f"{field}: {value}")
        body = ""
        if payload is not None:
            sid = secrets.randbits(48)
            body = "\r\n".join(
                [
                    "v=0",
                    f"o=homeassistant {sid} {sid} IN IP4 {HOST}",
                    "s=Trio Local",
                    f"c=IN IP4 {HOST}",
                    "t=0 0",
                    f"m=audio {MEDIA[1]} RTP/AVP {payload}",
                    f"a=rtpmap:{payload} opus/48000/2",
                    "a=ptime:20",
                    "a=sendrecv",
                    "",
                ]
            )
            lines += [f"Contact: <{URI}>", "Content-Type: application/sdp"]
        return "\r\n".join(lines + [f"Content-Length: {len(body)}", "", body]).encode()

    def words(self, tag, port, seq, kind, text):
        """Text for the phone's screen: what was heard, or the reply."""
        # Stay inside one network packet, and never cut a character in half.
        body = " ".join(text.split()).encode()[:900].decode(errors="ignore").encode()
        head = "\r\n".join(
            [
                f"MESSAGE {REMOTE}:{port} SIP/2.0",
                f"Via: SIP/2.0/UDP {HOST}:15060;branch=z9hG4bK{secrets.token_hex(10)}",
                "Max-Forwards: 1",
                f"From: {self.headers['to']};tag={tag}",
                f"To: {self.headers['from']}",
                f"Call-ID: {self.headers['call-id']}",
                f"CSeq: {seq} MESSAGE",
                f"X-Trio-Text: {kind}",
                "Content-Type: text/plain;charset=UTF-8",
                f"Content-Length: {len(body)}",
                "",
                "",
            ]
        )
        return head.encode() + body

    def bye(self, tag, port, follow=False):
        branch = secrets.token_hex(10)
        return "\r\n".join(
            [
                f"BYE {REMOTE}:{port} SIP/2.0",
                f"Via: SIP/2.0/UDP {HOST}:15060;branch=z9hG4bK{branch}",
                "Max-Forwards: 1",
                f"From: {self.headers['to']};tag={tag}",
                f"To: {self.headers['from']}",
                f"Call-ID: {self.headers['call-id']}",
                "CSeq: 9 BYE",
                # Tells Trio Local the reply was a question, so it can listen again.
                *(["X-Trio-Continue: 1"] if follow else []),
                "Content-Length: 0",
                "",
                "",
            ]
        ).encode()


def parse(data):
    if len(data) > 16384 or re.search(rb"[^\x20-\x7e\r\n\t]", data):
        return None
    head, sep, body = data.decode("ascii").partition("\r\n\r\n")
    start, *lines = head.split("\r\n")
    parts = start.split()
    if not sep or len(parts) != 3 or parts[2] != "SIP/2.0":
        return None
    method, target, _ = parts
    if method not in ("INVITE", "ACK", "BYE", "CANCEL") or target not in (
        URI,
        URI + ";transport=udp",
    ):
        return None
    headers = {}
    for line in lines:
        name, colon, value = line.partition(":")
        name = name.lower().strip()
        name = ALIASES.get(name, name)
        if not colon or "\n" in line or "\r" in line:
            return None
        if name not in (
            "via",
            "from",
            "to",
            "call-id",
            "cseq",
            "content-length",
            "content-type",
        ):
            continue
        if name in headers:
            return None
        headers[name] = value.strip()
    if not all(headers.get(k.lower()) for k in REQUIRED):
        return None
    if not re.fullmatch(r"[0-9]{1,10} " + method, headers["cseq"]):
        return None
    if headers.get("content-length", str(len(body))) != str(len(body)):
        return None
    if not headers["via"].upper().startswith("SIP/2.0/UDP "):
        return None
    if not re.search(
        r"(?:^|<)" + re.escape(f"sip:trio8800@{HOST}") + r"(?=[:;>]|$)", headers["from"]
    ):
        return None
    if ";tag=" not in headers["from"].lower():
        return None
    if method == "INVITE" and ";tag=" in headers["to"].lower():
        return None
    return Request(method, headers, body)


def offer(request):
    """Only one active, direct, clear RTP audio stream with explicit Opus."""
    if request.headers.get("content-type", "").lower() != "application/sdp":
        return None
    lines = [line.strip() for line in request.body.splitlines()]
    media = [line for line in lines if line.startswith("m=")]
    addresses = [line for line in lines if line.startswith("c=")]
    if len(media) != 1 or not addresses or set(addresses) != {f"c=IN IP4 {PHONE}"}:
        return None
    if any(
        x.startswith(
            (
                "a=ice-",
                "a=candidate:",
                "a=crypto:",
                "a=inactive",
                "a=recvonly",
                "a=sendonly",
            )
        )
        for x in lines
    ):
        return None
    match = re.fullmatch(r"m=audio ([0-9]{1,5}) RTP/AVP((?: [0-9]{1,3})+)", media[0])
    if not match or not 1024 <= (port := int(match[1])) <= 65534:
        return None
    for line in lines[lines.index(media[0]) + 1 :]:
        codec = re.fullmatch(
            r"a=rtpmap:([0-9]{1,3}) +opus/48000/2", line, re.IGNORECASE
        )
        if codec and codec[1] in match[2].split() and 96 <= int(codec[1]) <= 127:
            return port, int(codec[1])
    return None
