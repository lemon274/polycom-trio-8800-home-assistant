# Setup guide for agents

You are setting up a Polycom Trio 8800 (also called Poly Trio 8800) as a hands-free Home Assistant voice assistant. Work through the steps in order and check each one before moving on. The person may not be technical: do what you can yourself, and ask for one thing at a time.

## Rules

- **Secrets:** never ask for a password, token or cookie in chat, and never print one, commit one or put one on a command line. Use a private file or have the person type it into the real form.
- **Ask before** restarting Home Assistant, restarting the phone, opening a firewall port or playing sound. Each yes covers one time.
- **Wrong password:** stop after one failed sign-in to the phone. It locks its web page after a few.
- **Never commit** `config.env`, `keys/` or `.trio-cert`. They are in `.gitignore`.
- **Never** upload the app to the phone's firmware update page, and never set `apps.android.primaryApp` to `Custom`. That makes the phone's screen loop and does not open the app.
- **Leave the phone's other settings alone.** This guide changes only the app settings listed in `tools/trio.py`.

## 1. Collect the facts

Ask for, or find out:

1. The phone's IP address. On the phone: Settings, Status, Network. It should be on **Ethernet**.
2. Home Assistant's LAN IP address.
3. This computer's IP address, as the phone sees it.
4. Whether they want music, and from which service.

The first two must not change later, because the app is built for them. Ask the person to reserve both in their router. The phone and Home Assistant may be on different subnets if the router passes traffic between them.

Check the software version in the phone's Settings, Status, Platform, Phone. Only UC Software 7.2.6.0019 is tested. On another version, say so before continuing.

```sh
cp config.example.env config.env      # then fill in TRIO_IP, HA_IP, BUILD_IP and TIME_ZONE
```

## 2. Reach the phone

Open `https://<TRIO_IP>`. If nothing answers, the web page is switched off: on the phone, open Settings, Advanced (administrator password), Administration Settings, Web Server Configuration, and enable HTTPS.

Have the person put the administrator password in a private file. For example, have them run this themselves in their own terminal:

```sh
(umask 077; read -rsp 'Trio password: ' p; printf %s "$p" > ~/.trio-password)
```

Then:

```sh
export TRIO_PASSWORD_FILE=~/.trio-password
python3 tools/trio.py pin        # remembers the phone's certificate
python3 tools/trio.py check      # signs in and shows app settings
```

If `check` already lists a different app in `apps.android.common.app.2`, change the slot number in `tools/trio.py` (both `APP` and `UNDO`) to a free one. Save a copy of the current settings from the phone's page, Utilities, Import & Export Configuration, before changing anything.

## 3. Voice assistant in Home Assistant

In Settings, Voice assistants, make one named exactly **Trio Local** (or set another name in step 4):

- **Speech-to-text, conversation agent and text-to-speech:** any that already work. The original setup uses the Whisper and Piper apps and a local language model.
- **Prefer handling commands locally:** on. Simple commands then skip the language model and are much faster.
- **Wake word:** none. The phone does that part.
- Expose the devices it should control, in the Expose tab.

Test it by typing a request in Home Assistant's own Assist window first. If it does not work there, it will not work on the phone.

Reply length matters: long answers are read out in full. If the agent has an instructions box, add "Answer in one or two short sentences, without formatting".

## 4. Install the Home Assistant component

1. Copy `homeassistant/custom_components/trio_local/` to `custom_components/trio_local/` in Home Assistant's configuration folder. The Samba, SSH or File editor app can do this.
2. Add this to `configuration.yaml`, with the real addresses:

   ```yaml
   trio_local:
     host: 192.168.1.10     # Home Assistant's own LAN address (HA_IP)
     phone: 192.168.1.50    # the Trio (TRIO_IP)
     # pipeline: Trio Local # only if you used another name
   ```
3. Run Home Assistant's configuration check. **Ask**, then restart Home Assistant.
4. Check the log for `Trio Local not listening yet`. The message after it says what is wrong. It tries again every 15 seconds, and logs `Trio Local is listening now` once that works. No message means it is listening on UDP 15060 (calls) and 15062 (audio).

If Home Assistant runs in Docker, it needs host networking.

## 5. Build the app

Needs a JDK (17 is tested), `make`, `curl`, `unzip` and `openssl`. Set `JAVA_HOME` if `javac` is not on the path. Both scripts keep everything inside this folder.

```sh
app/setup.sh      # once. Downloads about 1.3 GB with pinned checksums
app/build.sh      # makes app/out/TrioLocal.apk
```

Tell the person to back up the `keys/` folder. Without it, a later build cannot update the installed app. The finished app contains their network addresses and the path of this folder, so it is not for sharing.

## 6. Install the app

The phone downloads the app from this computer over plain HTTP, so TCP port 8870 must be reachable **from the phone only**. If a firewall is active, ask, then open it for that one address and close it again afterwards. Example with iptables, which goes away at the next restart:

```sh
sudo iptables -I INPUT 1 -s <TRIO_IP> -p tcp --dport 8870 -j ACCEPT
python3 tools/trio.py install
sudo iptables -D INPUT -s <TRIO_IP> -p tcp --dport 8870 -j ACCEPT
```

On the phone, press **Home**. If it asks which app to use, pick **Trio Local** and **Always**. The clock appears and it listens straight away. It starts by itself after an app update and should do the same after a restart. Tell the person that it always listens, and that nobody has confirmed the Mute key stops it.

Installing always brings Poly's own screen to the front for a few seconds. The app then returns by itself.

## 7. Test the voice

Ask the person to say **"Okay Nabu, what time is it?"** They should hear a chime, a soft pulse while it thinks, and an answer, and see the question and answer on the screen. Then look at what the phone logged:

```sh
python3 tools/trio.py log
```

| Line | Meaning |
|---|---|
| `WAKE 1 okay 97% check=99%` | Heard the wake word, and which rule matched |
| `voice turn 1 finished … interrupted=false levels=0014787…` | One request, and whether the wake word cut it short. `levels` is loudness per tenth of a second, 0 to 9 |
| `peak=… score=82% hey=95% check=60%` | Written every 2 seconds. The best scores since the last wake show near misses |

The log never contains audio or words. What was understood is in Home Assistant: Settings, Voice assistants, Trio Local, Debug.

The phone starts quiet. Use its volume keys, or with music set up, say "set volume to 60%". The voice, the sounds and the music share one volume.

## 8. Music (optional)

**Install.** In Home Assistant's app store, add the repository `https://github.com/music-assistant/home-assistant-addon` and install **Music Assistant**. For YouTube Music, also install **YT Music PO Token Generator**. Start both.

**Connect the music service.** In Music Assistant, Settings, Providers, add it. YouTube Music needs Premium and asks for:

- *Username:* the account's email address, or the brand account ID if they use a second profile.
- *Login cookie:* the person pastes it into that form themselves. In a browser signed in to music.youtube.com, it is the `Cookie` request header of any `browse` request in the developer tools' Network tab. It is as good as a password. Afterwards they should close that window **without signing out**, because signing out cancels it.
- *PO Token Server URL:* leave `http://127.0.0.1:4416`.

**Add the phone.** Still in Music Assistant:

1. Add the player provider **Squeezelite**. A player called **Trio** appears within a minute, because the app connects to TCP port 3483 on Home Assistant.
2. Open the Trio player's settings and set the playback quality to **Lossless, uncompressed**. This is required: the app plays plain PCM only, and the default (FLAC) will not work.
3. In the player's queue menu, turn on autoplay (also called "Don't stop the music") if they want similar songs to follow.

**Connect it to Home Assistant.** Settings, Devices & services, add the discovered **Music Assistant**. Check that `media_player.trio` exists, or put its real name in `config.env` as `MUSIC_PLAYER`.

**Voice commands.** Put the Music Assistant entry ID in `config.env` as `MUSIC_ASSISTANT_ENTRY`. It is 26 characters long. Open Music Assistant under Devices & services and click its device list: the address bar then shows `config_entry=…`. The websocket command `config_entries/get` also returns it as `entry_id`. Then:

```sh
python3 homeassistant/automations/make.py
python3 homeassistant/automations/check.py
```

This writes two automations. For each file, either create a new automation in Home Assistant, choose *Edit in YAML* and paste the file (JSON is valid YAML), or send it with a long-lived token the person keeps in a private file:

```sh
for a in trio_music trio_music_player; do
  curl -fsS -H @"$HA_HEADER_FILE" -H 'Content-Type: application/json' \
    --data @homeassistant/automations/$a.json http://<HA_IP>:8123/api/config/automation/config/$a
done
```

`HA_HEADER_FILE` holds one line: `Authorization: Bearer <token>`. No restart is needed.

**Ask** before testing, then say "Okay Nabu, play some music", and "Hey Nabu, stop" while it plays. "Play some music" uses the playlist named in `LIKED_PLAYLIST`.

These phrases work for every voice assistant in that Home Assistant, not only the phone, and always play on the Trio.

## 9. Finish

- Close any firewall port you opened and delete the password file.
- Tell the person what works, what you did not test, and where `keys/` is.

## Changing things later

- **New app build:** raise `APP_VERSION` in `config.env`, then `app/build.sh` and `tools/trio.py install`.
- **Different addresses:** change `config.env`, build and install again, and change `configuration.yaml`.
- **Different voice or language model:** change it in the voice assistant. Nothing here needs editing.
- **Remove everything:** `tools/trio.py undo`, delete the `trio_local` block and folder, and delete the two automations.
- **Tests:** in a Python environment with Home Assistant, its Assist dependencies and `voip-utils`, run `cd homeassistant && PYTHONPATH=. python -m unittest discover -s tests`.
- **Two copies of one rule:** the end-of-speech rules live in `speech.py` and in `VoiceCall.finished`. Change both together.
