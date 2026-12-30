# Full setup, from factory reset to music

For a Polycom / Poly Trio 8800 and Home Assistant. Plan an evening for it. You need a Linux computer in the same home for steps 5 and 6.

1. [Factory reset](#1-factory-reset)
2. [Get into the Trio](#2-get-into-the-trio)
3. [Voice assistant in Home Assistant](#3-voice-assistant-in-home-assistant)
4. [Install the Home Assistant part](#4-install-the-home-assistant-part)
5. [Settings and tools on the computer](#5-settings-and-tools-on-the-computer)
6. [Install the app on the Trio](#6-install-the-app-on-the-trio)
7. [Test the voice](#7-test-the-voice)
8. [Music](#8-music-optional)
9. [Updating](#9-updating)
10. [Going back](#10-going-back)

## 1. Factory reset

Skip this if you already have the administrator password and nobody else manages the device. A second-hand Trio usually needs it, because the old owner's password and server settings are still on it.

A reset clears the settings, passwords, network settings and certificates. It keeps Poly's own software (UC Software). **It cannot be undone.**

*The reset steps come from Poly resellers' guides. They were not repeated on software 7.2.6 for this guide, so a menu name may differ slightly.*

**If you know the administrator password** (`456` unless someone changed it):

1. On the Trio: **Settings, Advanced**, enter the password.
2. **Administration Settings, Reset to Defaults, Reset to Factory**. Confirm.
3. It restarts, which takes several minutes. Leave the cable in.

**If you do not know the password:**

1. Unplug the network cable (and the power supply, if it has one). Wait ten seconds and plug it back in.
2. When the Poly or Polycom logo appears, press and hold **all four corners of the screen** at once, with two fingers of each hand.
3. Let go when the Mute lights start to flash. It resets and restarts.

If that does nothing, try again and press as soon as the logo shows. The 1-3-5 key trick you may read about is for the Trio 8300, which has real keys.

**After the reset** the administrator password is `456` again. Skip any question about a calling service or account: none is needed.

**If the old company comes back.** When a freshly reset Trio shows a company name, asks for a company sign-in, or refuses `456`, it has fetched its old settings from the internet. It is still registered to its previous owner at Poly. Only they, or the seller, can release it there. Ask them to remove its serial number from their Poly / HP device management (Lens or Zero Touch Provisioning), then reset again.

## 2. Get into the Trio

1. **Cable.** Connect it by Ethernet. It needs a PoE switch port or Poly's own power injector. Wi-Fi is not tested.
2. **Address.** On the Trio: **Settings, Status, Network**. Write down the IP address, and reserve it for the Trio in your router. Do the same for Home Assistant. The app is built for these exact addresses, so they must not change.
3. **Web page on.** Open `https://<Trio address>` on your computer. The browser warns about the certificate, which is normal for this device. If nothing answers, on the Trio open **Settings, Advanced, Administration Settings, Web Server Configuration**, switch the web server on and choose HTTPS.
4. **Sign in** as *Admin* with the administrator password. It locks for a while after a few wrong tries.
5. **New password.** Change `456` to your own, and keep it safe. The Trio may insist on this.
6. **Software version.** On the Trio: **Settings, Status, Platform**. Everything here was tested on **UC Software 7.2.6.0019** only. To update, use **Utilities, Software Upgrade** on the web page: choose *Polycom Hosted Server*, *Check for Updates*, then *Install*. An update may bring a newer version than the tested one. That may work, but nobody has tried it.
7. **Save a copy** of the settings: **Utilities, Import & Export Configuration**.

## 3. Voice assistant in Home Assistant

In **Settings, Voice assistants**, make one named exactly **Trio Local** (or set another name in step 4):

- **Speech-to-text, conversation agent and text-to-speech:** any that already work. The original setup uses the Whisper and Piper apps and a local language model on another computer.
- **Prefer handling commands locally:** on. Simple commands then skip the AI, are much faster, and keep working while the AI is off.
- **Wake word:** none. The Trio does that part.
- In the **Expose** tab, choose the devices it may control. The lights and scenes you choose are also the ones on the Trio's screen.

Test it by typing a request in Home Assistant's own Assist window first. If it does not work there, it will not work on the Trio.

Long answers are read out in full. If the agent has an instructions box, add "Answer in one or two short sentences, without formatting".

## 4. Install the Home Assistant part

**With HACS** (built into newer Home Assistant versions as the *Marketplace*). This way it tells you about updates:

1. Open HACS. In the three-dot menu choose **Custom repositories**.
2. Add `https://github.com/lemon274/polycom-trio-8800-home-assistant` with the type **Integration**.
3. Open **Trio Local** in the list and download it.

**Without HACS:** copy the folder `custom_components/trio_local/` to `custom_components/trio_local/` in Home Assistant's configuration folder. The Samba, SSH or File editor app can do this.

Then, either way:

1. Add this to `configuration.yaml`, with your own addresses:

   ```yaml
   trio_local:
     host: 192.168.1.10     # Home Assistant's own address
     trio: 192.168.1.50     # the Trio
     # pipeline: Trio Local # only if you used another name
     # weather: weather.home # only if you have more than one
   ```
2. Check the configuration under Developer tools, then restart Home Assistant.
3. Look in the log for `Trio Local not listening yet`. The words after it say what is wrong. It tries again every 15 seconds, and logs `Trio Local is listening now` once that works. No message means it is listening, on UDP 15060 (calls), UDP 15062 (audio) and TCP 15061 (screen, timers and announcements).

If Home Assistant runs in Docker, it needs host networking.

**When something is off,** the Trio says so: "The AI is unavailable right now. Simple commands still work." or "Speech recognition is unavailable right now." For another language, change the two sentences at the top of `custom_components/trio_local/agent.py`. An update puts the English ones back.

## 5. Settings and tools on the computer

Needs Linux on x86-64, about 5 GB free, `git`, `make`, `curl`, `unzip`, `openssl`, Python 3 and a JDK (version 17 is tested). Set `JAVA_HOME` if `javac` is not on the path. Everything stays inside this one folder.

```sh
git clone https://github.com/lemon274/polycom-trio-8800-home-assistant
cd polycom-trio-8800-home-assistant
cp config.example.env config.env      # then fill in the addresses and your time zone
```

Put the Trio's administrator password in a private file, so you do not type it every time:

```sh
(umask 077; read -rsp 'Trio password: ' p; printf %s "$p" > ~/.trio-password)
export TRIO_PASSWORD_FILE=~/.trio-password
python3 tools/trio.py pin        # remembers this Trio's certificate
python3 tools/trio.py check      # signs in and shows the app settings
```

If `check` already lists a different app in `apps.android.common.app.2`, change the slot number in `tools/trio.py` (both `APP` and `UNDO`) to a free one.

## 6. Install the app on the Trio

The Trio downloads the app from your computer, so TCP port 8870 must be reachable **from the Trio only**. If your computer has a firewall, open it for that one address and close it again afterwards. With iptables, for example:

```sh
sudo iptables -I INPUT 1 -s <TRIO_IP> -p tcp --dport 8870 -j ACCEPT
./update.sh                      # downloads the tools (1.3 GB, first time only), builds and installs
sudo iptables -D INPUT -s <TRIO_IP> -p tcp --dport 8870 -j ACCEPT
```

On the Trio, press **Home**. If it asks which app to use, pick **Trio Local** and **Always**. The clock appears and it listens straight away. The first time, Android shows a blue box about leaving full screen: tap **OK**, because no other touch works until then. Swipe in from the top or bottom edge whenever you need Android's buttons. It should also start by itself after a power cut.

Installing always brings Poly's own screen to the front for a few seconds. The app then returns by itself.

**Back up the `keys/` folder now.** Without it, no later version can be installed over this one. Never share it, or the finished app: that contains your addresses.

`./update.sh` is these three steps in one: `app/setup.sh`, `app/build.sh`, `python3 tools/trio.py install`.

## 7. Test the voice

Say **"Okay Nabu, what time is it?"** in one breath. You should hear a chime, a soft pulse while it thinks, and an answer, and see the question and answer on the screen. Then look at what the Trio logged:

```sh
python3 tools/trio.py log
```

| Line | Meaning |
|---|---|
| `WAKE 1 okay 97% check=99%` | Heard the wake word, and which rule matched |
| `voice turn 1 finished … interrupted=false levels=0014787…` | One request, and whether the wake word cut it short. `levels` is loudness per tenth of a second, 0 to 9 |
| `peak=… score=82% hey=95% check=60/70%` | The best scores since the last wake show near misses. `check` is for "hey" and for "okay" |

The last kind is written only for a new near miss, or always while debug mode is on.

The log never contains audio or words. To see what was understood, turn on **debug mode** on the Trio (tap *Settings*), try again, and look in Home Assistant: Settings, Voice assistants, Trio Local, Debug. Turn it off again afterwards.

**Two volumes.** The assistant has its own, 40% at first. Change it on the Settings page, with the Trio's volume keys while it is talking, or by saying "set your voice volume to 60%" or "speak up". At any other time the keys set the music, as does "set volume to 60%".

**Timers and alarms.** Say "set a pizza timer for 10 minutes", "how long is left on the pizza timer", "wake me at 6:30", "cancel my alarm". They ring on the Trio, at 40% or louder, until someone taps the screen or says "Okay Nabu". After 10 minutes without either, it rings once a minute instead of without a pause. Alarms ring once; repeating ones are not possible. A running timer still rings if Home Assistant restarts meanwhile, but it can then no longer be cancelled by voice.

**Lights and weather.** Tap the clock for the lights and scenes you exposed in step 3. The weather comes from Home Assistant's weather integration.

**Announcements.** In any automation, use the action `trio_local.announce` with a `message`. The Trio plays a chime, shows it and says it. If someone is talking to it, the message waits.

## 8. Music (optional)

**Install.** In Home Assistant's app store, add the repository `https://github.com/music-assistant/home-assistant-addon` and install **Music Assistant**. For YouTube Music, also install **YT Music PO Token Generator**. Start both.

**Connect the music service.** In Music Assistant, Settings, Providers, add it. YouTube Music needs Premium and asks for:

- *Username:* the account's email address, or the brand account ID if you use a second profile.
- *Login cookie:* paste it into that form yourself, never into a chat. In a browser signed in to music.youtube.com, it is the `Cookie` request header of any `browse` request in the developer tools' Network tab. It is as good as a password. Afterwards close that window **without signing out**, because signing out cancels it.
- *PO Token Server URL:* leave `http://127.0.0.1:4416`.

**Add the Trio.** Still in Music Assistant:

1. Add the player provider **Squeezelite**. A player called **Trio** appears within a minute, because the app connects to TCP port 3483 on Home Assistant.
2. Open the Trio player's settings and set the playback quality to **Lossless, uncompressed**. This is required: the app plays plain PCM only, and the default (FLAC) will not work.
3. In the player's queue menu, turn on autoplay (also called "Don't stop the music") if you want similar songs to follow.

**Connect it to Home Assistant.** Settings, Devices & services, add the discovered **Music Assistant**. Check that `media_player.trio` exists, or put its real name in `config.env` as `MUSIC_PLAYER`.

**Voice commands.** Put the Music Assistant entry ID in `config.env` as `MUSIC_ASSISTANT_ENTRY`. It is 26 characters long. Open Music Assistant under Devices & services and click its device list: the address bar then shows `config_entry=…`. The websocket command `config_entries/get` also returns it as `entry_id`. Then:

```sh
python3 homeassistant/automations/make.py
python3 homeassistant/automations/check.py
```

This writes two automations and a script, `trio_music_stop.json`. For each file, either create a new automation (or script) in Home Assistant, choose *Edit in YAML* and paste the file (JSON is valid YAML), or send them with a long-lived token kept in a private file:

```sh
for a in trio_music trio_music_player; do
  curl -fsS -H @"$HA_HEADER_FILE" -H 'Content-Type: application/json' \
    --data @homeassistant/automations/$a.json http://<HA_IP>:8123/api/config/automation/config/$a
done
curl -fsS -H @"$HA_HEADER_FILE" -H 'Content-Type: application/json' \
  --data @homeassistant/automations/trio_music_stop.json http://<HA_IP>:8123/api/config/script/config/trio_music_stop
```

`HA_HEADER_FILE` holds one line: `Authorization: Bearer <token>`. No restart is needed.

Then expose the script *Stop the music* to Assist (Settings, Voice assistants, Expose). An AI has no other way to stop music, so without it a longer sentence such as "I don't like this one, turn the music off" only pauses it.

Then say "Okay Nabu, play some music", and "Hey Nabu, stop" while it plays. "Play some music" uses the playlist named in `LIKED_PLAYLIST`.

These phrases work for every voice assistant in that Home Assistant, not only the Trio, and always play on the Trio.

## 9. Updating

There are two parts, and [CHANGELOG.md](../CHANGELOG.md) says what changed.

**The app on the Trio.** On the computer you installed it from:

```sh
cd polycom-trio-8800-home-assistant
export TRIO_PASSWORD_FILE=~/.trio-password
./update.sh
```

It fetches the newest version, keeps your own settings, builds the app and installs it. If nothing is new, it says so and stops. If your computer has a firewall, open the port first as in step 6. The Trio is back after about a minute.

**The Home Assistant part.** Press **Update** at *Trio Local* in HACS, or copy the folder again as in step 4. Then restart Home Assistant. `./update.sh` tells you when this is needed.

After a factory reset, or when an address changed: delete `.trio-cert` if the Trio was reset, correct `config.env`, run `python3 tools/trio.py pin`, then `./update.sh --force`. Correct `configuration.yaml` too.

Coming from a version before 0.9: the setting `phone:` in `configuration.yaml` is now called `trio:`. The old name still works. `APP_VERSION` in `config.env` is no longer used.

## 10. Going back

- **Remove the app:** `python3 tools/trio.py undo`. Poly's own screen returns, and NoiseBlock is turned back on.
- **Remove the Home Assistant part:** delete the `trio_local` block from `configuration.yaml`, remove it in HACS (or delete its folder), delete the two music automations, and restart.
- **Start completely fresh:** factory reset, as in step 1.
