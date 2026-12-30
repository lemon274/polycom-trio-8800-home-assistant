# Okay Nabu on a Polycom Trio 8800 (Poly Trio 8800)

Turns a Polycom Trio 8800 conference speaker, now sold under the name Poly, into a hands-free voice assistant and music speaker for [Home Assistant](https://www.home-assistant.io/). The Trio keeps its original firmware.

- Say **"Okay Nabu"** or **"Hey Nabu"** and your request in one breath. No tapping.
- The wake word runs **on the Trio**. Nothing is sent anywhere until it hears it.
- Speech recognition, the assistant and the voice are whatever your Home Assistant uses, local or not.
- When the assistant asks you something, just answer. No second wake word.
- Say the wake word again at any time, even over an answer. It stops talking and takes the new request.
- The screen shows a clock with the weather, the song with its cover, or what it heard and answered.
- **Timers and alarms** by voice, with a countdown on the screen. Music waits while they ring. Tap anywhere or say "Okay Nabu" to stop.
- **Lights and scenes** on the screen: tap the clock.
- Announcements from your automations, such as "The washing is done".
- The assistant has **its own volume**, so you can hear it over quiet music.
- Music plays through Music Assistant. Say "play…", "skip", "like this song", "set volume to 35%", "what song is this". Talking to it pauses the song.
- A Settings page for sounds (10 sets for the assistant, 16 alarms), colours, clock, brightness, night hours and how easily it wakes.
- **Private by design:** nothing you say is stored, unless you turn on debug mode. [What is kept, and where](docs/privacy.md).
- On-screen buttons for back, pause and skip, and a progress bar you can drag. The Trio's own keys set the volume.
- A soft glow around the screen while it listens, gentle fades, and no Android buttons.

![The screen: clock with weather and timers, a song, listening, an answer, a timer ringing, lights, settings](docs/screen.png)

*Pictures from an emulator with made-up content.*

## Problems this solves

You may be here because you searched for one of these on a Polycom Trio 8800:

- Getting a **wake word** such as "Okay Nabu" to work on the Trio's own microphones, without tapping the screen.
- Using the Trio as a **Home Assistant** voice satellite, or as a **Music Assistant** speaker, over Ethernet instead of Bluetooth.
- **Installing your own Android app (APK)** on it with Poly's own UC Software settings. The custom app setting does nothing until `apps.android.appSwitcher.enabled` is `1`.
- The screen **looping** after setting `apps.android.primaryApp` to `Custom`.
- The wake word only reacting to **loud or deep voices**. Poly's NoiseBlock cuts off the start of the phrase, so this project turns it off.
- Android always reporting the **microphone as muted**, although it works.
- The Trio's screen turning **sideways** after opening an app.

The last ones are explained in [docs/troubleshooting.md](docs/troubleshooting.md). Stuck on something else? [Open an issue](https://github.com/lemon274/polycom-trio-8800-home-assistant/issues), but leave out passwords and your configuration files.

## What you need

| | |
|---|---|
| **Trio** | Polycom / Poly Trio 8800 on Ethernet. Second-hand is fine: the guide starts with a factory reset. Tested only on UC Software 7.2.6.0019. |
| **Home Assistant** | Tested on 2026.12.4, Home Assistant OS, with a working voice assistant. |
| **Computer** | Linux, x86-64, about 5 GB free, JDK 17. Only needed to build, install and update the app. |
| **Music** (optional) | Music Assistant and a music service. Tested with YouTube Music Premium. |

## Set it up

**[The full guide](docs/setup.md)** goes step by step:

1. [Factory reset](docs/setup.md#1-factory-reset) the Trio, also without its password.
2. [Get into it](docs/setup.md#2-get-into-the-trio): address, web page, password, software version.
3. [Make a voice assistant](docs/setup.md#3-voice-assistant-in-home-assistant) in Home Assistant.
4. [Install the Home Assistant part](docs/setup.md#4-install-the-home-assistant-part), through HACS or by hand.
5. [Prepare the computer](docs/setup.md#5-settings-and-tools-on-the-computer), then [install the app](docs/setup.md#6-install-the-app-on-the-trio) with `./update.sh`.
6. [Test it](docs/setup.md#7-test-the-voice), and [add music](docs/setup.md#8-music-optional) if you like.

**Or let a coding agent do most of it.** Give it this repository on a Linux computer in your home network and say:

> Read AGENTS.md and set this up for me.

## Update it

```sh
./update.sh
```

This gets the newest version, keeps your settings, and builds and installs the app. The Home Assistant part shows up as an update in HACS. Details are [in the guide](docs/setup.md#9-updating), and [CHANGELOG.md](CHANGELOG.md) says what is new.

## If the AI is off

It says "The AI is unavailable right now" and shows it on the screen. Lights, music and other commands Home Assistant understands by itself keep working.

## Good to know

- This is a hobby project, not a Poly or Home Assistant product. It puts your own app on the Trio using settings the Trio already has. It also turns off Poly's NoiseBlock, so other people on a call would hear more background noise. `tools/trio.py undo` puts both back.
- Audio and the words on the screen travel between the Trio and Home Assistant **without encryption**. Use it on a home network you trust, and never open its ports to the internet.
- Phrases like "hey man" are filtered out, but something that sounds very close to "Nabu" can still wake it now and then. For "Okay Nabu" only, set `WITH_HEY_NABU=0`.
- This is a tidied copy of a setup that is in use on a real Trio. The addresses and names were moved into settings afterwards: the app builds from scratch and the tests pass, but this exact copy has not been through a first install on a fresh Trio.
- It always listens. There is no off button in the app, and whether the Trio's Mute key stops it is **not confirmed**. Unplug the Trio if you need to be sure.
- Not tested: other Trio models, other firmware, Wi-Fi, and calls. This is meant as a speaker, not for calling.

What is stored is in [docs/privacy.md](docs/privacy.md). How it works is in [docs/how-it-works.md](docs/how-it-works.md). Problems are in [docs/troubleshooting.md](docs/troubleshooting.md).

## Licence

[MIT](LICENSE) for everything in this repository. The build downloads other people's work under their own terms, listed in [THIRD_PARTY.md](THIRD_PARTY.md).
