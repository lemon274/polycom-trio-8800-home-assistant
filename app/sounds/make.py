"""Makes every sound the app can play, as 24 kHz mono raw PCM. usage: make.py <folder>
"classic" is synthesised here. The other sets are the recordings in sets/, named <set>-<kind>.wav.
Add <name>-alarm.wav in alarms/ for a dedicated loop. Older sets fall back to the wake chime.
Register sets and standalone alarms in Sounds.java. All wav files must be 24 kHz, mono, 16 bit."""
import array,math,sys,wave
from pathlib import Path
R=24000
HERE=Path(__file__).resolve().parent
OUT=Path(sys.argv[1])
def note(f,length,decay,amp,delay=0):
    out=[0.0]*int(delay*R)
    for i in range(int(length*R)):
        t=i/R; e=min(1,t/.006)*math.exp(-t/decay)*min(1,(length-t)/.02)
        out.append(amp*e*(math.sin(2*math.pi*f*t)+.25*math.exp(-t/(decay*.4))*math.sin(4*math.pi*f*t)+.08*math.sin(6*math.pi*f*t)))
    return out
def mix(total,*notes):
    x=[0.0]*int(total*R)
    for n in notes:
        for i,v in enumerate(n[:len(x)]): x[i]+=v
    return x
S={
 "wake":mix(.24,note(880,.12,.07,.30),note(1318.5,.16,.07,.34,.08)),
 "thinking":mix(1.3,note(523.25,.35,.11,.13),note(659.25,.35,.11,.11,.16),note(783.99,.35,.11,.09,.32)),
 "gave-up":mix(.42,note(587.33,.2,.09,.24),note(440,.27,.10,.24,.14)),
}
# Peak loudness of the classic sounds, 0 to 1. The other sets are made equally loud.
PEAK={"wake":.95,"thinking":.45,"gave-up":.8}
def loudness(x):
    """Of the loudest tenth of a second."""
    n=R//10;total=best=sum(v*v for v in x[:n])
    for i in range(n,len(x)):total+=x[i]*x[i]-x[i-n]*x[i-n];best=max(best,total)
    return math.sqrt(best/n)
def write(name,x):
    (OUT/f"{name}.pcm").write_bytes(array.array("h",[int(max(-1,min(1,v))*32767) for v in x]).tobytes())
    print(f"{name:18} {len(x)/R:.2f} s  peak {max(map(abs,x)):.2f}  loudness {loudness(x):.3f}")
def legacy_alarm(name,x):
    """The wake sound three times and a pause. The app repeats it until someone stops it."""
    write(name+"-alarm",(x+[0.0]*int(max(.12*R,.4*R-len(x))))*3+[0.0]*int(.8*R))
def recording(f):
    with wave.open(str(f)) as w:
        if (w.getframerate(),w.getnchannels(),w.getsampwidth())!=(R,1,2):raise SystemExit(f"{f.name} must be 24 kHz, mono, 16 bit")
        return [v/32768 for v in array.array("h",w.readframes(w.getnframes()))]
def level(f,target):
    x=recording(f)
    gain=min(target/loudness(x),.95/max(map(abs,x)))
    x=[v*gain for v in x]
    write(f.stem,x)
    return x
OUT.mkdir(parents=True,exist_ok=True)
alarms={f.stem:f for f in (HERE/"alarms").glob("*-alarm.wav")}
want={}
for kind,x in S.items():
    top=max(map(abs,x));x=[v*PEAK[kind]/top for v in x];want[kind]=loudness(x);write("classic-"+kind,x)
    if kind=="wake" and "classic-alarm" not in alarms:legacy_alarm("classic",x)
for f in sorted((HERE/"sets").glob("*.wav")):
    kind=next((k for k in S if f.stem.endswith("-"+k)),None)
    if not kind:raise SystemExit(f"{f.name}: the name must end in -wake, -thinking or -gave-up")
    x=level(f,want[kind])
    if kind=="wake" and f.stem[:-5]+"-alarm" not in alarms:legacy_alarm(f.stem[:-5],x)
for f in sorted(alarms.values()):
    # Dedicated loops are mastered individually, including quieter high bells.
    write(f.stem,recording(f))
