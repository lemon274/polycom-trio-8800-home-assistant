# What is kept, and where

The goal: nothing you say is stored, as sound or as text, unless you turn on debug mode.

| Where | What | Kept |
|---|---|---|
| **The Trio** | Sound is checked for the wake word in memory and thrown away. The words on the screen are cleared when they leave it. The log has scores and loudness only. | Nothing you say |
| **This Home Assistant part** | Works on each request in memory. It refuses to run while Home Assistant's Assist audio recording is on. It keeps alarm times, without names. | Nothing you say |
| **Home Assistant's Debug page** | The words, answer and timing of recent requests. They are removed right after each request, unless debug mode is on. Even then they are only in memory. | Debug mode only |
| **Spoken answers** | Home Assistant normally saves every answer as a sound file. That is switched off for the Trio. Files from before stay until you run the action `tts.clear_cache`, which clears them for every assistant. | Nothing new |
| **The conversation** | The assistant remembers it in memory, to understand a follow-up. | About 5 minutes |
| **Music commands** | Home Assistant's automation traces would contain the words. `make.py` switches them off. | Nothing |

**Debug mode** is on the Trio's Settings page and is off by default. "Debug mode" stands at the top of the screen while it is on. It keeps recent requests on Home Assistant's Debug page and writes the wake word scores to the Trio's log every 2 seconds.

## Not under this project's control

- **Speech-to-text.** The Whisper app for Home Assistant writes the words of every request to its own log, and has no setting to stop that. Home Assistant keeps app logs for a while. A cloud service has its own rules.
- **The language model** may keep logs, wherever it runs. Check its settings.
- **Music Assistant** and the music service know what was played.
- **Home Assistant's history** records that a light was switched, and which user did it. It does not record the words.
- Words and sound cross your home network **without encryption** during a request.
