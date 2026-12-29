# How it works

```
 Poly Trio 8800                                Home Assistant
 ┌───────────────────────────┐                 ┌──────────────────────────────┐
 │ Trio Local app            │  SIP + Opus     │ trio_local component         │
 │  mic → wake word models   │  UDP 15060/62   │  → your voice assistant:     │
 │  one call per request  ───┼───────────────► │    speech → agent → voice    │
 │  plays the reply          │ ◄───────────────┤                              │
 │  music player          ◄──┼─────────────────┤ Music Assistant (TCP 3483,   │
 └───────────────────────────┘  SlimProto+PCM  │  HTTP 8097)                  │
                                               └──────────────────────────────┘
```

**The app** (`app/`) is a small Android 4.4 app. Poly's own settings can download and allow one custom app, and `tools/trio.py` uses them. It runs next to the phone software, in its own process. The phone cancels its own speaker from the microphone, which is why it hears you over music.

**Wake word** (`Detector.java`). Two microWakeWord models listen together. "Okay Nabu" is strict. "Hey Nabu" is looser: it also recognises "Okay Nabu", but on its own it takes "hey man" for "Hey Nabu". So a third, very small network (`Check.java`, `models/check.bin`) looks at the last second of sound and decides whether it really was "Nabu". It only runs when one of the others is already sure. The phone wakes when:

- the strict model is at least 90% sure and the check does not object, or
- the loose one is at least 97% sure and the check is at least 80% sure.

Measured with computer-generated voices and recorded dinner-party chatter: "Okay Nabu" 440 of 450, "Hey Nabu" 626 of 630, similar phrases such as "hey man", "hey now" and "okay now" 3 of 156 (not counting ones that contain the sound "Naboo"), and no false alarms in 4.4 hours of chatter. The measurements are a guide, not a promise for your room.

**A request** (`VoiceCall.java`, `endpoint.py`). After the wake word the app opens a direct SIP call to Home Assistant, sends the microphone as Opus and plays what comes back. The microphone stays open while connecting, so nothing you say in the same breath is lost. No SIP account or server is involved, and the phone's own lines are not used.

**End of speech** (`speech.py`, `VoiceCall.finished`). Home Assistant's own detector is deaf for the first 0.76 seconds and can miss short answers. The Trio's microphone is almost silent between words, so plain loudness works better: about 0.7 seconds of quiet ends the request.

**Interrupting** (`Ears.java`). While Home Assistant thinks and talks, a second thread keeps listening for the wake word. Hearing it ends the call and starts a new one straight away. Home Assistant may need a moment to drop the old call and answers `486 Busy Here` until then, so the app asks again every 0.15 seconds. When nobody interrupts, the same detector simply carries on after the answer, so there is no moment when the phone is deaf.

**Follow-up questions.** If the reply is a question, Home Assistant adds `X-Trio-Continue: 1` when it hangs up and the app listens again, up to 8 turns.

**Memory** (`__init__.py`). A new wake word starts a fresh conversation after 2 quiet minutes, or once the conversation passes 8,000 characters. It never forgets between a question and its answer. Change `QUIET_SECONDS` and `MAX_HISTORY` to taste.

**The screen** (`Face.java`, state in `Screen.java`). A clock when idle, dimmed after a minute and very dim from 22:00 to 07:00. A song shows its title, cover and progress, which the phone asks Music Assistant for (TCP 9000, picture from 8097). During a request, Home Assistant sends the words it understood and the answer as SIP `MESSAGE`s inside the call. They are never logged or stored on the phone.

**Music** (`Music.java`). The app acts as a Squeezelite player for Music Assistant and plays plain 16-bit PCM. It connects out to Home Assistant, so it works across subnets. Talking to the phone freezes the song and it carries on afterwards, unless you said stop.

**Volume.** There is one volume: the phone's own. The app turns volume changes from Music Assistant into the phone's volume, and tells Music Assistant (TCP 9000) when the keys or on-screen buttons change it. Volume 0 silences only the music, so spoken answers are still heard. The app remembers the volume, because the phone goes back to 5 of 100 when it restarts.

**Music commands** (`homeassistant/automations/make.py`) are sentence triggers. Two triggers that match the same phrase would both run, so `check.py` tests for that. The spoken reply is released first, because starting a song takes about 4 seconds.

## Security

- The component accepts packets from the phone's address only, and the app talks to Home Assistant's address only. That is a filter, not encryption or proof of identity.
- The component uses its own Home Assistant user, local only, without a login or administrator rights.
- The microphone is always read by the app for the wake word. Audio leaves the phone only during a request.
- It refuses to run while Home Assistant's Assist audio recording is on.
