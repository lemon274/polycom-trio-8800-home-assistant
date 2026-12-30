# Guide for agents

You are setting up, updating or fixing a Polycom Trio 8800 (also called Poly Trio 8800) as a hands-free Home Assistant voice assistant. It is used as a smart speaker, not for calls.

**Follow [docs/setup.md](docs/setup.md) in order** and check each step before the next. It covers everything from factory reset to updates. The person may not be technical: do what you can yourself, and ask for one thing at a time. Problems are in [docs/troubleshooting.md](docs/troubleshooting.md), the design in [docs/how-it-works.md](docs/how-it-works.md), what is stored in [docs/privacy.md](docs/privacy.md).

## Rules

- **Secrets:** never ask for a password, token or cookie in chat, and never print one, commit one or put one on a command line. Use a private file or have the person type it into the real form.
- **Ask before** a factory reset, restarting Home Assistant or the Trio, opening a firewall port, or playing sound. Each yes covers one time.
- **Wrong password:** stop after one failed sign-in to the Trio. It locks its web page after a few.
- **Never commit** `config.env`, `keys/` or `.trio-cert`. They are in `.gitignore`.
- **Never** upload the app to the Trio's firmware update page, and never set `apps.android.primaryApp` to `Custom`. That makes the screen loop and does not open the app.
- **Leave the Trio's other settings alone.** This project changes only the settings listed in `tools/trio.py`: the ones for the app, and Poly's NoiseBlock, which it turns off.

## Ask for these first

1. The Trio's IP address, and whether they have its administrator password. If not, start with the factory reset.
2. Home Assistant's address, and this computer's address as the Trio sees it.
3. The software version (Settings, Status, Platform on the Trio). Only UC Software 7.2.6.0019 is tested. On another version, say so before continuing.
4. Whether they want music, and from which service.

The Trio and Home Assistant may be on different subnets if the router passes traffic between them.

## When you finish

- Close any firewall port you opened. Delete the password file, unless the person wants it for updates.
- Say what works, what you did not test, and that `keys/` must be backed up.
- Say that the app always listens, and that nobody has confirmed the Mute key stops it.

## Changing the code

- **Build and install:** `./update.sh --force`. Version numbers for the Trio are made automatically.
- **Release:** raise `version` in `custom_components/trio_local/manifest.json`, add it to `CHANGELOG.md`, then make a GitHub release with the tag `v<version>`. HACS shows it as an update.
- **Tests:** in a Python environment with Home Assistant, its Assist dependencies and `voip-utils`, run `PYTHONPATH=. python -m unittest discover -s tests`.
- **Two copies of one rule:** the end-of-speech rules live in `speech.py` and in `VoiceCall.finished`. Change both together.
