"""Expand every fixed phrase and make sure exactly one trigger can match it."""
import json,re
from pathlib import Path
a=json.loads((Path(__file__).resolve().parent/'trio_music.json').read_text())
def rx(s):
    s=re.sub(r'\{(\w+)\}',r'(?:.+)',s); out='';i=0
    s=s.replace('[','(?:').replace(']',')?')
    s=re.sub(r'\((?!\?)','(?:',s)
    return re.compile(r'\s*'+re.sub(r'\s+',r'\\s*',s)+r'\s*$')
T=[(t['id'],[rx(c) for c in t['command']]) for t in a['triggers'] if 'command' in t]
P="""play dreams by fleetwood mac|play some music|play music|play my liked songs|play the next song|play the last song|can you play fleetwood mac|could you please play sleep token|put on some jazz|i want to hear dreams|pause|pause the music|pause it|stop it|stop this song|shut up|stop playing this|turn that song off|play brick roll|stop the music|can you turn the music off|could you please turn off the music|can you stop the music please|turn that song off please|please stop playing this song|stop music|stop|stop playing|turn the music off|turn off the music|resume|resume the music|continue|play|skip|skip this song|next song|next|previous song|go back a song|turn it up|turn it down|turn the music up|turn up the volume|turn the volume up|volume up|volume down|volume 30|turn the volume up to max|can you please turn the volume up|max the volume|can you max the volume|can you turn it all the way up|turn the volume all the way up|full volume|turn it up to 100|set the volume to 50|set volume to fifty percent|turn it up to 60|turn the volume down to 20|louder|make it quieter|what song is this|whats playing|what is playing|who sings this|like this song|like this|like that song|i like this song|i love this|we love this song|like it|add this song to my likes|add this to my favourites|can you add this to my liked songs|favourite this song|thumbs up|save this song|turn the living room light off|turn off the living room light|set the living room light to 50 percent|what is two plus two|what's the weather|turn on the lights|stop the aircon""".split('|')
OTHER=P[P.index("turn the living room light off"):]
bad=0
for p in P:
    m=[i for i,c in T if any(r.match(p) for r in c)]
    if len(m)!=(0 if p in OTHER else 1): print("PROBLEM",p,m);bad=1
print("phrases checked:",len(P));raise SystemExit(bad)
