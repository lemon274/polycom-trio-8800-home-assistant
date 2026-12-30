# Changes

## 0.13.3

**Update the app** (`./update.sh`). The Home Assistant part has not changed since 0.13.1.

- **Fixed:** after a restart the Trio stayed on Poly's screen until someone pressed Home. The app now comes back by itself within seconds, also when Poly's screen covers it again in the first ten minutes. If you opened Poly's screen yourself from Settings, it leaves it alone.

## 0.13.2

**Update the app** (`./update.sh`). The Home Assistant part has not changed since 0.13.1.

- Now and then Android's buttons stayed on the screen after an update or a restart. The app now notices and tries again to hide them.

## 0.13.1

**Update both parts:** the app (`./update.sh`) and the Home Assistant part, then restart Home Assistant.

- **"Okay Nabu" works more often on the first try.** The small check that filters out look-alikes such as "okay now" was also refusing real people the main model was almost certain about, so they had to say it twice. It can now only refuse those when it is certain itself. "Okay now" may wake the Trio a little more often. **Wakes up: Less easily** in Settings keeps the old rule.
- **Fixed:** with the AI off, a request such as "tell me a poem" could get "I am not aware of any device called a poem". It now says that the AI is unavailable.

## 0.13.0

**Update the app** (`./update.sh`). If you use the music commands, also run `make.py`, send the files again and expose the new script *Stop the music* to Assist (step 8). The Home Assistant part has not changed.

- **A soft glow** around the screen while it listens. It grows with your voice.
- **Gentle fades** between the clock, music and conversation, and for the Lights and Settings pages.
- **No Android buttons.** Tap **OK** once in Android's box about full screen. Swipe in from the top or bottom edge to see the buttons for a moment.
- **Drag the progress bar** to jump within a song.
- **"Stop" really stops**, however you say it. Longer sentences went to the AI, which could only pause.

## 0.12.0

**Update the app** (`./update.sh`). If you use the music commands, run `make.py` and send both automations again (step 8). The Home Assistant part has not changed.

- **Hears "Okay Nabu" much better**, above all from higher and quieter voices. Poly's NoiseBlock was muting the microphone until the Trio was sure someone was speaking, which cut off the start of the phrase. Installing the app now turns NoiseBlock off. `tools/trio.py undo` turns it back on.
- **"Like this song"** adds the song to your liked songs in the music service.
- **More sounds:** four new sets for the assistant (Bamboo, Tide, Velvet, Orbit) and ten alarms made to repeat, spread over a few pages.
- **Fixed:** now and then a song stayed silent after an answer or announcement.

## 0.11.1

**Update the app** (`./update.sh`). The Home Assistant part has not changed.

- A timer or alarm rings until someone stops it. It used to give up after 3 minutes. After 10 minutes it rings once a minute.

## 0.11.0

**Update both parts:** the app (`./update.sh`) and the Home Assistant part, then restart Home Assistant. If a firewall is between them, open TCP 15061 from the Trio to Home Assistant. If you use the music commands, run `make.py` and send both automations again (step 8).

- **Its own volume for the assistant.** You can hear it answer even when the music is quiet.
- **Timers and alarms** by voice, with a countdown on the screen.
- **Lights and scenes** on the screen: tap the clock. The wake word brings the normal screen back.
- **Weather** under the clock.
- **Announcements** with the action `trio_local.announce`.
- **Privacy:** the words of a request and the answer's sound file are no longer kept in Home Assistant. *Debug mode* turns the Debug page back on for testing. [What is kept, and where](docs/privacy.md).
- **More settings:** how easily it wakes, colour, 12 or 24 hours, clock style, brightness, night hours, and an alarm sound for every set.
- The volume keys always change the sound volume, also when nothing is playing.

## 0.10.0

**Update the app** (`./update.sh`). The Home Assistant part has not changed.

- Choose the sounds: tap *Settings* on the Trio. There are six sets, and you can mix them or turn one off. Tapping a set plays it.
- Poly's own screen is now behind *Poly settings* on that page.

## 0.9.0

**Update both parts:** the app (`./update.sh`) and the Home Assistant part.

- Says and shows "The AI is unavailable right now" when the language model is off, instead of staying silent or reading out a technical error. Lights, music and other simple commands keep working meanwhile.
- Hears high voices much better.
- Updates with one command, and the Home Assistant part through HACS.
- A full guide from factory reset to updates.
- The button at the bottom of the screen is now called *Settings*. It opens Poly's own screen.
- The setting `phone:` is now `trio:`. The old name still works.

## Before 0.9

- Say the wake word over an answer to interrupt it.
- One volume for voice, sounds and music, shared with Music Assistant.
- Back, pause and skip on the song screen.
- The Home Assistant part keeps trying when it cannot start at once.
