"""Voice control of music on the Trio. Writes trio_music.json and trio_music_player.json,
two Home Assistant automations, and the script trio_music_stop.json, using the music settings in config.env."""
import json,re,sys
from pathlib import Path
HERE=Path(__file__).resolve().parent
sys.path.insert(0,str(HERE.parents[1]/"tools"))
from settings import load
S=load();P=S.get("MUSIC_PLAYER") or "media_player.trio";ENTRY=S.get("MUSIC_ASSISTANT_ENTRY","");LIKED=S.get("LIKED_PLAYLIST") or "Liked Music (YouTube Music)"
if not re.fullmatch("[0-9A-Z]{26}",ENTRY):raise SystemExit("Set MUSIC_ASSISTANT_ENTRY in config.env first (see docs/setup.md, step 8)")
say=lambda t:{"set_conversation_response":t}
act=lambda a,**d:{"action":a,"target":{"entity_id":P},"data":d}
def trig(i,*c):return{"trigger":"conversation","id":i,"command":list(c)}
CLEAN=r"""{% set t = (trigger.slots.what | default('')) | lower | regex_replace('[.,!?]+$', '') | trim %}
{% set t = t | regex_replace('\\s+(on|through|from) (the |my )?(trio|speaker|youtube music|youtube)$', '') %}
{% set t = t | regex_replace('^(me |us )?(some |a bit of |the song |the track |the band |the artist |songs by |music by |something by )*', '') %}
{% set t = t | regex_replace('\\s+(please|for me)$', '') %}{% set t = t | regex_replace('\\s+', ' ') | trim %}
{# Whisper hears "rick roll" as "brick roll", which finds a drum and bass track. #}
{{ 'never gonna give you up rick astley' if t | regex_match("^(the )?(b?rick|ric|rick's|brick's)[ -]?(roll|role|rolls|rolled|rolling)$") else t }}"""
# Starting a song takes about 4 seconds, so it runs after the spoken reply is released.
begin=lambda uri,kind,mix:{"event":"trio_music_play","event_data":{"uri":uri,"kind":kind,"mix":mix}}
KEY=r"""{% macro key(s) %}{{ s | lower | regex_replace('^the ', '') | regex_replace('[^a-z0-9]', '') }}{% endmacro %}"""
PICK=KEY+r"""{% set q = key(want) %}{% set ns = namespace(uri='', type='', text='') %}
{% for a in found.artists | default([]) if not ns.uri and key(a.name) == q %}{% set ns.uri = a.uri %}{% set ns.type = 'artist' %}{% set ns.text = a.name %}{% endfor %}
{% set kinds = ['playlists','albums','tracks','artists'] if 'playlist' in want else ['albums','tracks','playlists','artists'] if 'album' in want else ['tracks','albums','playlists','artists'] %}
{% for k in kinds if not ns.uri and found[k] | default([]) %}{% set i = found[k][0] %}{% set ns.uri = i.uri %}{% set ns.type = k[:-1] %}
{% set by = (i.artists | default([]) | map(attribute='name') | list)[:1] | join %}{% set ns.text = i.name ~ (' by ' ~ by if by else '') %}{% endfor %}
{{ {'uri': ns.uri, 'type': ns.type, 'text': ns.text | regex_replace('\\s*[\\(\\[][^\\)\\]]*[\\)\\]]', '')} }}"""
# Works out the new volume from whatever was said after "volume": "50", "up to max", "down by ten", "up a bit". -1 if unclear.
NUM=r"""{% set w = {'zero':0,'five':5,'ten':10,'fifteen':15,'twenty':20,'thirty':30,'forty':40,'fifty':50,'sixty':60,'seventy':70,'eighty':80,'ninety':90,'hundred':100,'half':50,'halfway':50} %}
{% set s = (trigger.slots.level | default('')) | lower | regex_replace('[^a-z0-9 ]', ' ') %}{% set words = s.split() %}
{% set d = s | regex_findall('[0-9]+') %}{% set ns = namespace(n=(d[0] | int) if d else -1) %}
{% for k in words if ns.n < 0 and k in w %}{% set ns.n = w[k] %}{% endfor %}
{% set old = (state_attr('PLAYER','volume_level') | float(0.5) * 100) | round | int %}
{% set down = 'down' in words or 'lower' in words %}{% set up = 'up' in words or 'higher' in words %}
{% if ns.n >= 0 and 'by' in words %}{{ [[old + (0 - ns.n if down else ns.n), 100] | min, 5] | max }}
{% elif ns.n >= 0 %}{{ [ns.n, 100] | min }}
{% elif s | regex_search('max|full|all the way|highest|loudest|top') %}{{ 5 if down else 100 }}
{% elif s | regex_search('min|lowest|quietest') %}5
{% elif down %}{{ [old - 10, 5] | max }}{% elif up %}{{ [old + 10, 100] | min }}{% else %}-1{% endif %}""".replace("PLAYER",P)
LIKE="button."+P.split(".")[1]+"_favorite_current_song"
now="state_attr('%s','media_title')"%P
wanted=lambda p:[{"condition":"template","value_template":"{{ want | regex_match('%s$') }}"%p}]
when=lambda i,seq:{"conditions":[{"condition":"trigger","id":i}],"sequence":seq}
vol=lambda sign:[act("media_player.volume_set",volume_level="{{ [[(state_attr('%s','volume_level') | float(0.5)) %s 0.1, 1] | min, 0.05] | max }}"%(P,sign)),say("Okay.")]
a={
 "alias":"Trio music by voice","description":"Play and control music on the Trio.",
 "mode":"parallel","max":6,"trace":{"stored_traces":0},
 "triggers":[
  # Two matching triggers would both run, so no phrase below may fit two of them.
  trig("play","[(can|could|will|would) you] [please] play {what}","put on some {what}","i (want|wanna|want to) (hear|listen to) {what}"),
  trig("pause","pause","pause [(the|this)] (music|song|it)","pause it"),
  trig("stop","stop","[(can|could|will|would) you] [please] (stop|end|kill) [(the|this|that|my)] (music|song) [please]","stop (it|this|that)","[(can|could|will|would) you] [please] stop playing [(music|the music|this|that|it|this song|that song)] [please]","shut up","[(can|could|will|would) you] [please] turn [(the|this|that|my)] (music|song) off [please]","[(can|could|will|would) you] [please] turn off [(the|this|that|my)] (music|song) [please]"),
  trig("resume","(resume|unpause|continue|keep playing|play)","(resume|unpause|continue) (the music|the song|music|playing|it)"),
  trig("next","skip","skip (this|it|song|this song|the song|this one)","(next|skip to the next) (song|track|one)","next [please]"),
  trig("previous","(previous|last) (song|track)","go back to the (previous|last) (song|track|one)","go back a song"),
  trig("louder","turn (it|the music|the song|music) up","turn up the (music|volume|song)","[make it] louder"),
  trig("quieter","turn (it|the music|the song|music) down","turn down the (music|volume|song)","[make it] quieter"),
  trig("level","[(can|could) you] [please] [(set|turn|change|put)] [the] [(music|song|speaker)] volume [(to|at)] {level}","turn (it|the music) (up|down) to {level}"),
  trig("max","[(can|could) you] (max|max out|maximise|maximize) [(the|your)] volume","[(can|could) you] turn (it|the music) all the way up","(full|maximum) volume"),
  trig("what","what (song|track|music) is (this|playing|that)","(whats|what's|what is) (playing|this song)","who (sings|is singing|made) this [song]","what is this song"),
  trig("like","like (this|the|that) [(song|track|one|music)]","(i|we) (like|love) (this|that|the) (song|track|one|music)","i (like|love) (this|it)","like it","[(can|could) you] [please] add (this|it) [song] to [(my|the)] (likes|liked songs|favourites|favorites)","(favourite|favorite) (this|it) [song]","thumbs up","save this [song]"),
 ],
 "conditions":[],
 "actions":[{"choose":[
  when("play",[
   {"variables":{"want":CLEAN}},
   {"choose":[
    {"conditions":wanted("(my |the )?(music|tunes|songs|something|anything|(liked|favou?rite) (songs|music)|likes|favou?rites)?"),"sequence":[
     begin(LIKED,"playlist",True),
     say("Playing your liked songs.")]},
    {"conditions":wanted("(the )?next (song|track|one)"),"sequence":[act("media_player.media_next_track"),say("Skipping.")]},
    {"conditions":wanted("(the )?(previous|last) (song|track|one)"),"sequence":[act("media_player.media_previous_track"),say("Going back.")]},
   ],"default":[
   {"action":"music_assistant.search","data":{"config_entry_id":ENTRY,"name":"{{ want }}","media_type":["artist","track","album","playlist"],"limit":5},"response_variable":"found","continue_on_error":True},
   {"variables":{"pick":"{% if found is defined and found %}"+PICK+"{% else %}{{ {'uri':''} }}{% endif %}"}},
   {"if":[{"condition":"template","value_template":"{{ pick.uri != '' }}"}],
    "then":[begin("{{ pick.uri }}","{{ pick.type }}","{{ pick.type in ['artist','playlist'] }}"),
            say("Playing {{ pick.text }}.")],
    "else":[say("Sorry, I couldn't find {{ want }}.")]}]}]),
  when("pause",[begin("","pause",False),say("Paused.")]),
  when("stop",[begin("","stop",False),say("Stopped.")]),
  when("resume",[act("media_player.media_play"),say("Okay.")]),
  when("next",[act("media_player.media_next_track"),say("Skipping.")]),
  when("previous",[act("media_player.media_previous_track"),say("Going back.")]),
  when("louder",vol("+")),when("quieter",vol("-")),
  when("level",[{"variables":{"n":NUM}},{"if":[{"condition":"template","value_template":"{{ n | int(-1) >= 0 }}"}],
     "then":[act("media_player.volume_set",volume_level="{{ (n | int) / 100 }}"),say("Volume {{ n }}.")],"else":[say("Sorry, what volume?")]}]),
  when("max",[act("media_player.volume_set",volume_level=1),say("Full volume.")]),
  when("what",[say("{% if is_state('"+P+"','playing') or is_state('"+P+"','paused') %}This is {{ "+now+" }} by {{ state_attr('"+P+"','media_artist') }}.{% else %}Nothing is playing.{% endif %}")]),
  # Music Assistant's own button: also puts a real Like on the song in the music service.
  when("like",[{"if":[{"condition":"template","value_template":"{{ states('"+P+"') in ['playing','paused'] and "+now+" is not none }}"}],
     "then":[{"variables":{"song":"{{ "+now+" }}","liked":False}},
      # If the press fails, the inner steps stop there and "liked" stays false.
      {"sequence":[{"action":"button.press","target":{"entity_id":LIKE}},{"variables":{"liked":True}}],"continue_on_error":True},
      say("{{ 'Added ' ~ song ~ ' to your liked songs.' if liked else 'Sorry, I could not like that one.' }}")],"else":[say("Nothing is playing.")]}]),
 ]}]}
# Music Assistant handles these in order, so a stop said while a song is still loading lands after it.
E="trigger.event.data."
b={"alias":"Trio music player","description":"Starts what 'Trio music by voice' picked. Same source file.","mode":"parallel","max":8,"trace":{"stored_traces":0},
 "triggers":[{"trigger":"event","event_type":"trio_music_play"}],"conditions":[],
 "actions":[{"choose":[{"conditions":[{"condition":"template","value_template":"{{ "+E+"kind in ['stop','pause'] }}"}],
   "sequence":[{"action":"media_player.media_{{ "+E+"kind }}","target":{"entity_id":P}}]}],
  "default":[act("media_player.shuffle_set",shuffle="{{ "+E+"mix }}"),
   act("music_assistant.play_media",media_id="{{ "+E+"uri }}",media_type="{{ "+E+"kind }}",enqueue="replace")]}]}
# For the AI: whatever is said in other words. Expose this script to Assist.
c={"alias":"Stop the music","description":"Stops the music on the speaker completely and clears the song from its screen. Use this whenever someone wants the music or song stopped, turned off or ended, or does not want to hear it any more, also when it is already paused. Not for a short pause.",
 "icon":"mdi:music-off","mode":"single","sequence":[act("media_player.media_stop")]}
for name,body in(("trio_music",a),("trio_music_player",b),("trio_music_stop",c)):(HERE/(name+".json")).write_text(json.dumps(body,indent=1))
