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

    static final class Track {
        String title="",artist="",album="",image="";
        Bitmap art;
        boolean playing;
        int seconds;          // length, 0 if unknown
        long position,at;     // milliseconds into the song, measured at this elapsedRealtime
    }
}
