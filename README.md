# Okay Nabu on a Poly Trio 8800

Turns a Poly Trio 8800 conference phone into a hands-free voice assistant and music speaker for [Home Assistant](https://www.home-assistant.io/). The phone keeps its original firmware.

- Say **"Okay Nabu"** or **"Hey Nabu"** and your request in one breath. No tapping.
- The wake word runs **on the phone**. Nothing is sent anywhere until it hears it.
- Speech recognition, the assistant and the voice are whatever your Home Assistant uses, local or not.
- When the assistant asks you something, just answer. No second wake word.
- Music plays through Music Assistant. Say "play…", "skip", "volume 50", "what song is this". Talking to it pauses the song.

## Set it up

The easy way is to give this repository to a coding agent on a Linux computer in your home network and say:

> Read AGENTS.md and set this up for me.

You can also follow [AGENTS.md](AGENTS.md) yourself. It is a plain list of steps.

You need:

| | |
|---|---|
| **Phone** | Poly Trio 8800 on Ethernet, with its administrator password. Tested only on UC Software 7.2.6.0019. |
| **Home Assistant** | Tested on 2026.12.3, Home Assistant OS, with a working voice assistant. |
| **Computer** | Linux, x86-64, about 5 GB free, JDK 17. Only needed to build and install the app. |
| **Music** (optional) | Music Assistant and a music service. Tested with YouTube Music Premium. |

## Good to know

- This is a hobby project, not a Poly or Home Assistant product. It puts your own app on the phone using settings the phone already has. Those settings can be undone with `tools/trio.py undo`.
- Audio between the phone and Home Assistant is **not encrypted**. Use it on a home network you trust, and never open its ports to the internet.
- Phrases like "hey man" are filtered out, but something that sounds very close to "Nabu" can still wake it now and then. For "Okay Nabu" only, set `WITH_HEY_NABU=0`.
- This is a tidied copy of a setup that is in use on a real phone. The addresses and names were moved into settings afterwards: the app builds from scratch and the tests pass, but this exact copy has not been through a first install on a fresh phone.
- Not tested: other Trio models, other firmware, Wi-Fi, music during phone calls, and whether the Mute key stops the wake word.

How it works is in [docs/how-it-works.md](docs/how-it-works.md). Problems are in [docs/troubleshooting.md](docs/troubleshooting.md).

## Licence

[MIT](LICENSE) for everything in this repository. The build downloads other people's work under their own terms, listed in [THIRD_PARTY.md](THIRD_PARTY.md).
