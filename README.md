# Okay Nabu on a Polycom Trio 8800 (Poly Trio 8800)

Turns a Polycom Trio 8800 conference phone, now sold under the name Poly, into a hands-free voice assistant and music speaker for [Home Assistant](https://www.home-assistant.io/). The phone keeps its original firmware.

- Say **"Okay Nabu"** or **"Hey Nabu"** and your request in one breath. No tapping.
- The wake word runs **on the phone**. Nothing is sent anywhere until it hears it.
- Speech recognition, the assistant and the voice are whatever your Home Assistant uses, local or not.
- When the assistant asks you something, just answer. No second wake word.
- Say the wake word again at any time, even over an answer. It stops talking and takes the new request.
- The screen shows a clock, the song with its cover, or what it heard and answered.
- Music plays through Music Assistant. Say "play…", "skip", "set volume to 35%", "what song is this". Talking to it pauses the song.
- On-screen buttons for back, pause and skip. The phone's own keys set the volume.

![The screen: a clock, a song, a request and its answer](docs/screen.png)

*Pictures from an emulator with a made-up song and answer.*

## Problems this solves

You may be here because you searched for one of these on a Polycom Trio 8800:

- Getting a **wake word** such as "Okay Nabu" to work on the phone's own microphones, without tapping the screen.
- Using the phone as a **Home Assistant** voice satellite, or as a **Music Assistant** speaker, over Ethernet instead of Bluetooth.
- **Installing your own Android app (APK)** on it with Poly's own UC Software settings. The custom app setting does nothing until `apps.android.appSwitcher.enabled` is `1`.
- The screen **looping** after setting `apps.android.primaryApp` to `Custom`.
- Android always reporting the **microphone as muted**, although it works.
- The phone's screen turning **sideways** after opening an app.

The last ones are explained in [docs/troubleshooting.md](docs/troubleshooting.md). Stuck on something else? [Open an issue](https://github.com/lemon274/polycom-trio-8800-home-assistant/issues), but leave out passwords and your configuration files.

## Set it up

The easy way is to give this repository to a coding agent on a Linux computer in your home network and say:

> Read AGENTS.md and set this up for me.

You can also follow [AGENTS.md](AGENTS.md) yourself. It is a plain list of steps.

You need:

| | |
|---|---|
| **Phone** | Polycom / Poly Trio 8800 on Ethernet, with its administrator password. Tested only on UC Software 7.2.6.0019. |
| **Home Assistant** | Tested on 2026.12.3, Home Assistant OS, with a working voice assistant. |
| **Computer** | Linux, x86-64, about 5 GB free, JDK 17. Only needed to build and install the app. |
| **Music** (optional) | Music Assistant and a music service. Tested with YouTube Music Premium. |

## Good to know

- This is a hobby project, not a Poly or Home Assistant product. It puts your own app on the phone using settings the phone already has. Those settings can be undone with `tools/trio.py undo`.
- Audio and the words on the screen travel between the phone and Home Assistant **without encryption**. Use it on a home network you trust, and never open its ports to the internet.
- Phrases like "hey man" are filtered out, but something that sounds very close to "Nabu" can still wake it now and then. For "Okay Nabu" only, set `WITH_HEY_NABU=0`.
- This is a tidied copy of a setup that is in use on a real phone. The addresses and names were moved into settings afterwards: the app builds from scratch and the tests pass, but this exact copy has not been through a first install on a fresh phone.
- It always listens. There is no off button in the app, and whether the phone's Mute key stops it is **not confirmed**. Unplug the phone if you need to be sure.
- Not tested: other Trio models, other firmware, Wi-Fi and music during phone calls.

How it works is in [docs/how-it-works.md](docs/how-it-works.md). Problems are in [docs/troubleshooting.md](docs/troubleshooting.md).

## Licence

[MIT](LICENSE) for everything in this repository. The build downloads other people's work under their own terms, listed in [THIRD_PARTY.md](THIRD_PARTY.md).
