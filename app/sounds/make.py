"""Phone sounds, synthesised here. usage: make.py <folder>
Writes 16 kHz mono raw PCM for the app. Add --wav for copies you can listen to."""
import math,struct,sys,wave
from pathlib import Path
OUT=Path(sys.argv[1])
R=16000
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
 "think":mix(1.3,note(523.25,.35,.11,.13),note(659.25,.35,.11,.11,.16),note(783.99,.35,.11,.09,.32)),
 "none":mix(.42,note(587.33,.2,.09,.24),note(440,.27,.10,.24,.14)),
}
# Peak loudness of each sound, 0 to 1. Change these to make them louder or softer.
PEAK={"wake":.95,"think":.45,"none":.8}
for k,x in S.items():
    top=max(map(abs,x)); x=[v*PEAK[k]/top for v in x]
    p=b"".join(struct.pack("<h",int(max(-1,min(1,v))*32767)) for v in x)
    (OUT/f"{k}.pcm").write_bytes(p)
    if "--wav" in sys.argv:
     with wave.open(str(OUT/f"{k}.wav"),"wb") as w: w.setnchannels(1);w.setsampwidth(2);w.setframerate(R);w.writeframes(p)
