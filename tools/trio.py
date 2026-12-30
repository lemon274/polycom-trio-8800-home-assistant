#!/usr/bin/env python3
"""Talk to a Poly Trio through its own web page. Standard library only.

  trio.py pin              remember the Trio's certificate (first time only)
  trio.py check            sign in, show firmware and app settings
  trio.py install          serve app/out/TrioLocal.apk to the Trio and tell it to install
  trio.py log [regex]      show the app's lines from the Trio's log
  trio.py undo             put the Trio's settings back

The administrator password is read from the file named in TRIO_PASSWORD_FILE,
or asked for. It is never printed, stored or put on a command line.
"""
import base64, getpass, hashlib, http.client, io, os, re, ssl, sys, tarfile, threading, time, uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

from settings import ROOT, address, load

S = load()
TRIO = address(S, "TRIO_IP")
PIN = ROOT / ".trio-cert"
XML = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<PHONE_CONFIG><ALL %s /></PHONE_CONFIG>\n'
# Slot 2 of the Trio's allowed apps. Pick another free number if yours is taken.
APP = {
    "apps.android.Custom.friendlyName": "Trio Local",
    "apps.android.Custom.startup.package": "local.trio",
    "apps.android.Custom.startup.activity": "local.trio.MainActivity",
    "apps.android.appSwitcher.Custom.enabled": "1",
    "apps.android.common.app.2.isAllowed": "1",
    "apps.android.common.app.2.name": "Trio Local",
    "apps.android.common.app.2.package": "local.trio",
    # Without this one the Trio never downloads the app.
    "apps.android.appSwitcher.enabled": "1",
    # NoiseBlock mutes the microphone until the Trio is sure someone is speaking. That cuts the start
    # off "Okay Nabu", most of all for higher and quieter voices.
    "voice.ns.hf.block": "0",
}
UNDO = {
    "apps.android.Custom.friendlyName": "Custom",
    "apps.android.Custom.startup.package": "",
    "apps.android.Custom.startup.activity": "",
    "apps.android.Custom.url.1": "",
    "apps.android.appSwitcher.Custom.enabled": "0",
    "apps.android.common.app.2.isAllowed": "0",
    "apps.android.common.app.2.name": "",
    "apps.android.common.app.2.package": "",
    "apps.android.appSwitcher.enabled": "0",
    "voice.ns.hf.block": "1",
}


def connect():
    # The Trio's certificate is self-signed, so it is checked against the pinned one instead.
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    context.check_hostname = False
    context.verify_mode = ssl.CERT_NONE
    link = http.client.HTTPSConnection(TRIO, timeout=40, context=context)
    link.connect()
    return link, hashlib.sha256(link.sock.getpeercert(binary_form=True)).hexdigest()


class Trio:
    def __init__(self):
        if not PIN.exists():
            raise SystemExit("Run 'trio.py pin' first")
        file = os.environ.get("TRIO_PASSWORD_FILE")
        password = Path(file).read_text().rstrip("\n") if file else getpass.getpass("Trio administrator password: ")
        self.basic = "Basic " + base64.b64encode(("Polycom:" + password).encode()).decode()
        self.cookies, self.token = {}, None
        if b"SUCCESS" not in self.request("POST", "/form-submit/auth.htm")[1]:
            # The Trio locks its web page after a few wrong tries.
            raise SystemExit("Sign-in failed. Check the password before trying again.")
        page = self.request("GET", "/index.htm")[1].decode("utf8", "replace")
        self.token = re.search(r'name="csrf-token" content="([^"]+)"', page).group(1)

    def request(self, method, path, body=None, kind=None):
        link, pin = connect()
        if pin != PIN.read_text().strip():
            raise SystemExit("The Trio's certificate changed. If you reset it, delete .trio-cert and pin again.")
        headers = {"Referer": f"https://{TRIO}/index.htm", "Accept": "*/*"}
        if self.token:
            headers["anti-csrf-token"] = self.token
        else:
            headers["Authorization"] = self.basic
        if self.cookies:
            headers["Cookie"] = "; ".join(f"{k}={v}" for k, v in self.cookies.items())
        if kind:
            headers["Content-Type"] = kind
        if method == "POST" and body is None:
            headers["Content-Length"] = "0"
        link.request(method, path, body=body, headers=headers)
        reply = link.getresponse()
        data = reply.read()
        for key, value in reply.getheaders():
            if key.lower() == "set-cookie":
                name, _, rest = value.split(";")[0].partition("=")
                self.cookies[name.strip()] = rest
        link.close()
        return reply.status, data

    def get(self, path):
        return self.request("GET", path + ("&" if "?" in path else "?") + "anti-csrf-token=" + self.token)[1]

    def settings(self):
        return self.get("/Utilities/configuration/exportFile?source=10").decode("utf8", "replace")

    def log(self):
        archive = tarfile.open(fileobj=io.BytesIO(self.get("/Diagnostics/log?value=boot&export=1")))
        return archive.extractfile("data/log/messages").read().decode("utf8", "replace").splitlines()

    def apply(self, values):
        data = (XML % " ".join(f'{k}="{v}"' for k, v in values.items())).encode()
        form = ""
        for page in ("/importexportconf.htm", "/Utilities/importexportconf.htm", "/Utilities/configuration/importexportconf.htm"):
            text = self.request("GET", page)[1].decode("utf8", "replace")
            if found := re.search(r"<form[^>]*importExportconfiguration[^>]*>.*?</form>", text, re.S | re.I):
                form = found.group(0)
                break
        action = re.search(r'action=["\']([^"\']+)', form)
        field = re.search(r'<input[^>]*type=["\']file["\'][^>]*', form)
        if not action or not field or "configuration/importFile" not in action.group(1):
            raise SystemExit("The Trio's import page looks different on this firmware. Nothing was sent.")
        name = re.search(r'name=["\']([^"\']+)', field.group(0)).group(1)
        self.get(f"/Utilities/configuration/importFile/checkFileSize?fileSize={len(data)}")
        edge = "----trio" + uuid.uuid4().hex
        body = (
            f'--{edge}\r\nContent-Disposition: form-data; name="{name}"; filename="trio.cfg"\r\n'
            "Content-Type: application/octet-stream\r\n\r\n"
        ).encode() + data + f"\r\n--{edge}--\r\n".encode()
        path = "/" + action.group(1).lstrip("/").split("?")[0] + "?anti-csrf-token=" + self.token
        status, reply = self.request("POST", path, body, "multipart/form-data; boundary=" + edge)
        if status != 200 or b"UPLOAD_SUCCESSFUL" not in reply:
            raise SystemExit(f"The Trio refused the settings: {status}")


def show(lines, pattern):
    private = re.compile(r"password|secret|token|credential", re.I)
    for line in lines:
        if re.search(pattern, line) and not private.search(line):
            print(line[:240])


def install():
    apk = (ROOT / "app/out/TrioLocal.apk").read_bytes()
    host, port = address(S, "BUILD_IP"), int(S.get("APP_PORT") or 8870)
    # The Trio only downloads again when the address changes, so the version is part of it.
    path = f"/trio/TrioLocal-{(ROOT / 'app/out/version').read_text().strip()}.apk"
    done = threading.Event()

    class Handler(BaseHTTPRequestHandler):
        timeout = 30

        def do_GET(self):
            if self.path.partition("?")[0] != path:
                return self.send_error(404)
            self.send_response(200)
            self.send_header("Content-Type", "application/vnd.android.package-archive")
            self.send_header("Content-Length", str(len(apk)))
            self.end_headers()
            if self.command == "GET":
                self.wfile.write(apk)
                if self.client_address[0] == TRIO:
                    done.set()

        do_HEAD = do_GET

        def log_message(self, *args):
            pass

    class Server(ThreadingHTTPServer):
        def verify_request(self, request, client):
            return client[0] in (TRIO, host)

    trio = Trio()
    with Server((host, port), Handler) as server:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        trio.apply({**APP, "apps.android.Custom.url.1": f"http://{host}:{port}{path}"})
        print("Settings accepted. Waiting for the Trio to download the app…")
        fetched = done.wait(90)
        time.sleep(12 if fetched else 0)
        server.shutdown()
    if not fetched:
        raise SystemExit(
            f"The Trio never downloaded it. Check that this computer's firewall lets {TRIO} reach TCP port {port}, "
            "that BUILD_IP is right, and that this is a new build. To open the port for the Trio only:\n"
            f"  sudo iptables -I INPUT 1 -s {TRIO} -p tcp --dport {port} -j ACCEPT\n"
            "Run this again, and afterwards close it with the same line, but -D INPUT instead of -I INPUT 1."
        )
    show(trio.log()[-600:], r"local\.trio|TrioLocal *\(")
    print("Downloaded. Lines above should show the app starting, or how the install went.")


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else ""
    if mode == "pin":
        link, pin = connect()
        link.close()
        if PIN.exists() and PIN.read_text().strip() != pin:
            raise SystemExit("A different certificate is already pinned. Delete .trio-cert if you reset the Trio.")
        PIN.write_text(pin + "\n")
        print("Pinned", pin[:16] + "…")
    elif mode == "check":
        trio = Trio()
        page = trio.request("GET", "/home.htm")[1].decode("utf8", "replace")
        print("Signed in.", *sorted(set(re.findall(r"Trio ?\d{4}|\b[5-9]\.\d+\.\d+\.\d{4}\b", page))))
        print("\n".join(re.findall(r'(?:apps\.android\.|voice\.ns\.hf\.block)[\w.]*="[^"]*"', trio.settings())) or "No app settings yet.")
    elif mode == "install":
        install()
    elif mode == "log":
        show(Trio().log(), sys.argv[2] if len(sys.argv) > 2 else r"TrioLocal *\(|AndroidRuntime")
    elif mode == "undo":
        Trio().apply(UNDO)
        print("App settings removed. The Trio may restart its screen.")
    else:
        raise SystemExit(__doc__)
