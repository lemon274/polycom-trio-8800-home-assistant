# How it works

```
 Poly Trio 8800                                Home Assistant
 ┌───────────────────────────┐                 ┌──────────────────────────────┐
 │ Trio Local app            │  SIP + Opus     │ trio_local component         │
 │  mic → wake word models   │  UDP 15060/62   │  → your voice assistant:     │
 │  one call per request  ───┼───────────────► │    speech → agent → voice    │
 │  plays the reply          │ ◄───────────────┤                              │
 │  screen, timers        ◄──┼───────────────► │  lights, weather, timers,    │
 │                           │  TCP 15061      │  announcements               │
 │  music player          ◄──┼─────────────────┤ Music Assistant (TCP 3483,   │
 └───────────────────────────┘  SlimProto+PCM  │  HTTP 8097)                  │
                                               └──────────────────────────────┘
```

**The app** (`app/`) is a small Android 4.4 app. Poly's own settings can download and allow one custom app, and `tools/trio.py` uses them. It runs next to the Trio software, in its own process. The Trio cancels its own speaker from the microphone, which is why it hears you over music.

**Wake word** (`Detector.java`). Two microWakeWord models listen together. "Okay Nabu" is strict. "Hey Nabu" is looser: it also recognises "Okay Nabu", but on its own it takes "hey man" for "Hey Nabu". So a third, very small network (`Check.java`, `models/check.bin`) looks at the last second of sound and decides whether it really was "Nabu". It only runs when one of the others is already sure. The Trio wakes when:

- the strict model is at least 60% sure and the check does not object, or
- the strict model is at least 85% sure and the check is not certain that it is wrong (under 4%), or
- the loose one is at least 80% sure and the check is at least 75% sure.

These are the limits for *Normal*. *Wakes up* on the Settings page has a stricter and a looser step.

**The Trio's microphone and NoiseBlock.** Poly's NoiseBlock keeps the microphone completely silent until the Trio is sure someone is speaking. That is good for meetings, but it cuts off the start of "Okay Nabu", and it did so most for higher and quieter voices. `tools/trio.py install` therefore turns it off (`voice.ns.hf.block`), and `undo` turns it back on. Models trained in real rooms also dislike perfect digital silence, so the app adds very faint noise to what the detector hears. Home Assistant gets the sound without that noise.

Measured in a simulation of the Trio's microphone with computer-generated voices, on *Normal*: about 99% of wake words in low voices and 93% in high voices were heard. When the start was cut off, it was about 90% and 80%. Of noisy clips of similar phrases such as "hey now" and "okay maybe", about 4 to 5 in 100 woke it wrongly. There were no false alarms in 4.2 hours of recorded dinner-party chatter. The measurements are a guide, not a promise for your room.

**A request** (`VoiceCall.java`, `endpoint.py`). After the wake word the app opens a direct SIP call to Home Assistant, sends the microphone as Opus and plays what comes back. The microphone stays open while connecting, so nothing you say in the same breath is lost. No SIP account or server is involved, and the Trio's own lines are not used.

**End of speech** (`speech.py`, `VoiceCall.finished`). Home Assistant's own detector is deaf for the first 0.76 seconds and can miss short answers. The Trio's microphone is almost silent between words, so plain loudness works better: about 0.7 seconds of quiet ends the request.

**Interrupting** (`Ears.java`). While Home Assistant thinks and talks, a second thread keeps listening for the wake word. Hearing it ends the call and starts a new one straight away. Home Assistant may need a moment to drop the old call and answers `486 Busy Here` until then, so the app asks again every 0.15 seconds. When nobody interrupts, the same detector simply carries on after the answer, so there is no moment when the Trio is deaf.

**Follow-up questions.** If the reply is a question, Home Assistant adds `X-Trio-Continue: 1` when it hangs up and the app listens again, up to 8 turns.

**Memory** (`__init__.py`). A new wake word starts a fresh conversation after 2 quiet minutes, or once the conversation passes 8,000 characters. It never forgets between a question and its answer. Change `QUIET_SECONDS` and `MAX_HISTORY` to taste.

**When the AI is off** (`agent.py`). Before each request the component checks for up to 1.5 seconds whether the agent's own server answers. If not, Home Assistant's built-in agent takes the request, so lights and music still work, and anything it does not understand gets "The AI is unavailable right now". The same message replaces technical errors, and an AI that goes silent for 30 seconds.

**The screen** (`Face.java`, state in `Screen.java`). A clock when idle, dimmed after a minute and very dim at night (`Look.java` has the choices from the Settings page). A song shows its title, cover and progress, which the Trio asks Music Assistant for (TCP 9000, picture from 8097). During a request, Home Assistant sends the words it understood and the answer as SIP `MESSAGE`s inside the call. They are never logged or stored on the Trio.

While it listens, a soft light glows around the edges. When the screen changes, the last one is drawn once more from a kept copy of what it showed and fades out under the new one. Both redraw only while something moves, because the wake word shares the processor.

The app asks Android for full screen (`MainActivity.bare`). It handles the volume keys itself, because Android's volume box would bring the buttons back.

**Sounds** (`Sounds.java`, `Options.java`). In Settings → Sounds, use the arrows at the bottom to change pages. All selects a complete set. The Alarm tab also has standalone choices and controls both timers and alarms. Tap a sound to hear one preview and save it. Thinking and alarms repeat during use.

`app/sounds/make.py` generates Classic and levels the voice cues in `app/sounds/sets/`. Each set has `<name>-wake.wav`, `<name>-thinking.wav` and `<name>-gave-up.wav`. Put a dedicated loop in `app/sounds/alarms/<name>-alarm.wav` at its intended volume. A set without one uses three wake chimes and a pause. Use 24 kHz mono 16-bit PCM WAVs. Register complete sets in both `SETS` and `ALARMS` in `Sounds.java`, and standalone loops only in `ALARMS`.

**Music** (`Music.java`). The app acts as a Squeezelite player for Music Assistant and plays plain 16-bit PCM. It connects out to Home Assistant, so it works across subnets. Dragging the progress bar sends Music Assistant `time <seconds>`, and it starts the song from there. Talking to the Trio freezes the song and it carries on afterwards, unless you said stop.

**Volume.** The Trio has one volume, but the app keeps two numbers. While the assistant talks, a sound plays or an alarm rings, the music is stopped and the volume is moved to the assistant's. Afterwards the music's comes back. Music Assistant only knows the music's: the app turns volume changes from Music Assistant into the Trio's volume, and tells Music Assistant (TCP 9000) when the Trio's keys change it. Volume 0 silences only the music, so spoken answers are still heard. The app remembers the volume, because the Trio goes back to 5 of 100 when it restarts.

**The second line** (`Link.java`, `link.py`). The Trio keeps one TCP connection open to port 15061 and both sides send one JSON object per line. Home Assistant sends exposed lights and scenes, the weather, timers and announcements whenever they change. The Trio sends taps and whether debug mode is on. A tap only works for something that is exposed to Assist.

**Timers and alarms** (`Alarm.java`, `alarms.py`). Timers are Home Assistant's own. It has no alarm clock, so the component adds sentences for one and saves the times. The Trio counts down by itself and rings by itself, so a lost connection does not matter.

**Music commands** (`homeassistant/automations/make.py`) are sentence triggers. Two triggers that match the same phrase would both run, so `check.py` tests for that. The spoken reply is released first, because starting a song takes about 4 seconds. "Like this song" presses the button *Favorite current song* that Music Assistant adds for the player. That also likes the song in the music service, on the account Music Assistant signs in with.

## Security

- The component accepts packets from the Trio's address only, and the app talks to Home Assistant's address only. That is a filter, not encryption or proof of identity.
- The component uses its own Home Assistant user, local only, without a login or administrator rights.
- The microphone is always read by the app for the wake word. Audio leaves the Trio only during a request.
- It refuses to run while Home Assistant's Assist audio recording is on.
