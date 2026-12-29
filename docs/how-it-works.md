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

**Wake word** (`Detector.java`). Two microWakeWord models listen together. "Okay Nabu" is strict. "Hey Nabu" is looser and also recognises "Okay Nabu". The phone wakes when:

- the strict model is at least 90% sure, or
- the strict model is at least 40% sure and the loose one agrees within 0.4 seconds, or
- the loose one stays sure for 0.4 seconds (0.1 over music, where a mistake only pauses the song).

Measured with computer-generated voices and recorded dinner-party chatter: "Okay Nabu" 440 of 450, "Hey Nabu" 629 of 630, and no false alarms in 8.6 hours. "Hey man" and similar do wake it. The measurements are a guide, not a promise for your room.

**A request** (`VoiceCall.java`, `endpoint.py`). After the wake word the app opens a direct SIP call to Home Assistant, sends the microphone as Opus and plays what comes back. The microphone stays open while connecting, so nothing you say in the same breath is lost. No SIP account or server is involved, and the phone's own lines are not used.

**End of speech** (`speech.py`, `VoiceCall.finished`). Home Assistant's own detector is deaf for the first 0.76 seconds and can miss short answers. The Trio's microphone is almost silent between words, so plain loudness works better: about 0.7 seconds of quiet ends the request.

**Follow-up questions.** If the reply is a question, Home Assistant adds `X-Trio-Continue: 1` when it hangs up and the app listens again, up to 8 turns.

**Memory** (`__init__.py`). A new wake word starts a fresh conversation after 2 quiet minutes, or once the conversation passes 8,000 characters. It never forgets between a question and its answer. Change `QUIET_SECONDS` and `MAX_HISTORY` to taste.

**Music** (`Music.java`). The app acts as a Squeezelite player for Music Assistant and plays plain 16-bit PCM. It connects out to Home Assistant, so it works across subnets. Talking to the phone freezes the song and it carries on afterwards, unless you said stop.

**Music commands** (`homeassistant/automations/make.py`) are sentence triggers. Two triggers that match the same phrase would both run, so `check.py` tests for that. The spoken reply is released first, because starting a song takes about 4 seconds.

## Security

- The component accepts packets from the phone's address only, and the app talks to Home Assistant's address only. That is a filter, not encryption or proof of identity.
- The component uses its own Home Assistant user, local only, without a login or administrator rights.
- The microphone is always read by the app for the wake word. Audio leaves the phone only during a request.
- It refuses to run while Home Assistant's Assist audio recording is on.
