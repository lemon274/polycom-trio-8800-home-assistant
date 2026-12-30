package local.trio;

import android.graphics.Bitmap;

/** What the screen should show. Written by the listener and the music player, read by {@link Face}. Never saved or logged. */
final class Screen {
    static final int IDLE=0,LISTENING=1,THINKING=2,SPEAKING=3;
    static volatile int phase;
    /** Loudness of the microphone, for the moving bars. */
    static volatile int level;
    /** The last request and its answer. Cleared once they leave the screen. */
    static volatile String heard="",reply="";
    /** Keep showing the answer until this moment (elapsedRealtime). */
    static volatile long until;
    /** Why it is not listening right now. Empty when all is well. */
    static volatile String problem="Starting…";
    static volatile Track track;
    /** Volume from 0 to 100, and when it last changed (elapsedRealtime). */
    static volatile int volume;
    static volatile long volumeAt=-9999;
    /** It was the assistant's volume that changed, not the music's. */
    static volatile boolean volumeVoice;
    /** Connected to Home Assistant, outside of a request. */
    static volatile boolean linked;
    static volatile Weather weather;
    static volatile Button[] buttons={};
    static volatile Timer[] timers={};
    /** The name of the timer that rings right now, or null. */
    static volatile String ringing;
    static final class Weather { String sky;Integer now,high,low; }
    static final class Button { String id,name,room;volatile boolean on;boolean off; }
    static final class Timer {
        String id,name;
        long end,left;        // milliseconds: end is an elapsedRealtime, left counts only while paused
        boolean paused,alarm,orphan;
        long left(){return paused?left:Math.max(0,end-android.os.SystemClock.elapsedRealtime());}
    }
    static final int BACK=0,PAUSE=1,NEXT=2;
    /** Takes button presses. Null while nothing can act on them. */
    interface Remote { void press(int button);void seek(int seconds); }
    static volatile Remote remote;

    static final class Track {
        String title="",artist="",album="",image="";
        Bitmap art;
        boolean playing;
        int seconds;          // length, 0 if unknown
        long position,at;     // milliseconds into the song, measured at this elapsedRealtime
        /** Shows a press straight away, before the server answers. */
        void show(boolean play){
            long now=android.os.SystemClock.elapsedRealtime();
            if(playing)position+=now-at;
            at=now;playing=play;
        }
        /** Shows the new place straight away, too. */
        void move(int to){position=to*1000L;at=android.os.SystemClock.elapsedRealtime();}
    }
}
