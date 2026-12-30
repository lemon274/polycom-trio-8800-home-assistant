# Troubleshooting the Polycom Trio 8800

Start with `python3 tools/trio.py log`. The log is short, so look soon after the problem.

| What happens | Likely cause and fix |
|---|---|
| The Trio never downloads the app | The firewall on the computer, or a wrong `BUILD_IP`. `apps.android.appSwitcher.enabled` must be `1`; the custom app setting alone does nothing. |
| It downloads but the old version stays | The app was signed with another key, usually because `keys/` was lost. Run `tools/trio.py undo`, then `./update.sh --force`. |
| The app says the microphone is muted, or shows no signal | Android's mute flag is always on for this Trio and is ignored. Check Poly's own Mute key and that no call is active. |
| No reaction to the wake word, or only to loud or deep voices | Run `python3 tools/trio.py check`. It must show `voice.ns.hf.block="0"`. If not, run `./update.sh --force`: Poly's NoiseBlock is cutting off the start of the phrase. Then see `score=` and `hey=` in the log. High scores without `WAKE` are near misses: speak a little closer. If `hey=` is high and `check=` is just under the limit, set *Wakes up* to *More easily* on the Settings page. Scores near 0 mean it did not hear the phrase. |
| It wakes by itself | See which rule fired in the `WAKE` line. Set *Wakes up* to *Less easily* on the Settings page. If it is always `hey`, set `WITH_HEY_NABU=0`, run `app/setup.sh` and build again. |
| It wakes, then gives up with a falling tone | Home Assistant did not answer. Look for `Trio Local not listening yet` in its log, and check that UDP 15060 and 15062 can pass between the two. |
| It says "The AI is unavailable" | The conversation agent did not answer. Check that its computer or service is on, then try the same words in Home Assistant's Assist window. If the AI works from another computer but not there, Home Assistant cannot reach it. When the two are on different networks (such as 192.168.0.x and 192.168.1.x), the router must allow connections from Home Assistant to the AI's address and port. Restarting the Trio does not help. |
| It says "Speech recognition is unavailable" | The speech-to-text app, such as Whisper, is stopped or still loading. |
| It wakes for some people but not others | Send `tools/trio.py log` lines from right after a miss in a new issue. They hold no words or sound. |
| The Trio shows a company name or refuses `456` after a reset | See [the reset step](setup.md#1-factory-reset). Its old owner must release it. |
| It hears you but the answer is an error | Try the same words in Home Assistant's Assist window. With debug mode on, Settings, Voice assistants, Debug shows each step. |
| Answers are slow | The Debug page shows the time per step. Language models with long answers are the usual reason. Ask for short replies. |
| It cuts you off, or waits too long | Compare `levels=` with what you said. The limits are in `speech.py` **and** `VoiceCall.finished`, and must match. |
| The assistant is too quiet or too loud | It has its own volume: *Voice volume* on the Settings page, or the volume keys while it is talking. |
| No weather, no lights, or "Not connected" on the lights page | The Trio must reach Home Assistant on TCP 15061, and both parts must be 0.11.0 or newer. Lights must be exposed to Assist. With several weather services, choose one with `weather:` in `configuration.yaml`. |
| The Debug page in Home Assistant is empty | That is on purpose. Turn on debug mode on the Trio, see [privacy.md](privacy.md). |
| Music shows as playing but is silent or stops | The Trio's playback quality in Music Assistant must be *Lossless, uncompressed*. Then check the volume. |
| YouTube Music stops with a login error | The cookie expired. The person pastes a fresh one into Music Assistant's form. |
| "Sorry, I could not like that one" | The button `button.<player>_favorite_current_song` must exist in Home Assistant, where `<player>` is the name in `MUSIC_PLAYER`. Not every music service supports likes. |
| Likes land in the wrong account | They go to the account or profile Music Assistant signs in with. For another YouTube profile, reconfigure YouTube Music in Music Assistant and enter that profile's 21-digit ID as the username. |
| The wrong song plays | See what was heard on the Debug page. Common mishearings can be fixed in `CLEAN` in `make.py`; "brick roll" is there as an example. |
| The screen keeps looping or restarting its menus | `apps.android.primaryApp` is set to `Custom`. It never opens the app. Set it back to its previous value, normally `UCS`. |
| The clock is wrong | Set `TIME_ZONE` in `config.env`, then run `./update.sh`. |
| It works but the words do not appear on the screen | Update the `trio_local` folder in Home Assistant and restart it. The app shows words only if the component sends them. |
| No title or picture while music plays | The Trio asks Music Assistant on TCP 9000 and 8097. Check that nothing blocks them. |
| Touching the screen does nothing | Android's one-time box about full screen is waiting for **OK**. |
| Android's buttons are gone | On purpose. Swipe in from the top or bottom edge to see them for a moment. |
| "Stop the music" only pauses it | A longer sentence goes to the AI, which needs the script *Stop the music*. See [setup, step 8](setup.md#8-music-optional). |
| The screen is sideways | A landscape app turns the Trio's own screen too, because the panel is upright. Keep `screenOrientation="portrait"`. |
