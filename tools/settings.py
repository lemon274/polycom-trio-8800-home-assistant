"""Reads config.env. Used by the build, the Trio tool and the automations."""
import json
import shlex
import time
from ipaddress import IPv4Address
from pathlib import Path
from zoneinfo import available_timezones

ROOT = Path(__file__).resolve().parents[1]


def load():
    path = ROOT / "config.env"
    if not path.exists():
        raise SystemExit("config.env is missing. Copy config.example.env and fill it in.")
    out = {}
    for line in path.read_text().splitlines():
        if line.strip() and not line.lstrip().startswith("#"):
            key, _, value = line.partition("=")
            out[key.strip()] = "".join(shlex.split(value, comments=True)[:1])
    return out


def address(settings, key):
    try:
        ip = IPv4Address(settings.get(key, ""))
    except ValueError:
        raise SystemExit(f"{key} in config.env must be an IPv4 address") from None
    if not ip.is_private:
        raise SystemExit(f"{key} must be a private LAN address")
    return str(ip)


def zone(settings):
    name = settings.get("TIME_ZONE", "")
    if name not in available_timezones():
        raise SystemExit("TIME_ZONE in config.env must be a name such as Europe/London")
    return name


def version():
    """The release, such as 1.2.0. Kept where Home Assistant looks for it."""
    return json.loads((ROOT / "custom_components/trio_local/manifest.json").read_text())["version"]


def java():
    s = load()
    return (
        "package local.trio;\n"
        "/** Generated from config.env by build.sh. */\n"
        "final class Config {\n"
        f'    static final String TRIO="{address(s, "TRIO_IP")}";\n'
        f'    static final String HOME_ASSISTANT="{address(s, "HA_IP")}";\n'
        f'    static final String TIME_ZONE="{zone(s)}";\n'
        "}\n"
    )


if __name__ == "__main__":
    import sys

    if sys.argv[1] == "java":
        print(java(), end="")
    elif sys.argv[1] == "version":
        print(version())
    elif sys.argv[1] == "number":
        # The Trio only installs a higher number than it has. Minutes since 1970 always are.
        print(int(time.time() // 60))
    else:
        print(load().get(sys.argv[1], ""))
