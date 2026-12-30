# Changes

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
