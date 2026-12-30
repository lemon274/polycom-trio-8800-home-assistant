package local.trio;

import android.content.*;
import android.media.*;
import java.io.*;

/** Short feedback sounds, played from memory so they start quickly. Each of the four can come from its own set. */
final class Sounds {
    static final int WAKE=0,THINK=1,NONE=2,ALARM=3,COUNT=4;
    /** File names start with these. The words are for the options page. */
    static final String[] SETS={"classic","droplet","maple","halo","ember","skip"},
        ABOUT={"The original","Soft and round","Warm and woody","Bright and glassy","Slow and mellow","Quick and playful"};
    static final String OFF="off";
    private static final String[] KINDS={"wake","thinking","gave-up","alarm"};
    private static final int RATE=24000;
    private static final String[] chosen={SETS[0],SETS[0],SETS[0],SETS[0]};
    private static final short[][] pcm=new short[COUNT][];
    private AudioTrack track;

    Sounds(Context c)throws IOException{load(c);}
    /** Reads the saved choice. */
    static synchronized void load(Context c)throws IOException{
        SharedPreferences saved=saved(c);
        for(int i=0;i<COUNT;i++)if(pcm[i]==null){
            // Until one is picked, the alarm goes with the wake sound.
            String set=saved.getString("sound-"+KINDS[i],i==ALARM&&!OFF.equals(chosen[WAKE])?chosen[WAKE]:SETS[0]);
            // A later version may no longer have the saved set.
            if(!OFF.equals(set)&&!java.util.Arrays.asList(SETS).contains(set))set=SETS[0];
            pcm[i]=read(c,set,i);chosen[i]=set;
        }
    }
    static synchronized void choose(Context c,int kind,String set)throws IOException{
        pcm[kind]=read(c,set,kind);chosen[kind]=set;
        saved(c).edit().putString("sound-"+KINDS[kind],set).apply();
    }
    static synchronized String chosen(int kind){return chosen[kind];}
    static synchronized int millis(int kind){return pcm[kind].length*1000/RATE;}
    private static synchronized short[] get(int kind){return pcm[kind];}
    private static SharedPreferences saved(Context c){return c.getSharedPreferences("setup",Context.MODE_PRIVATE);}
    private static short[] read(Context c,String set,int kind)throws IOException{
        if(OFF.equals(set))return new short[0];
        DataInputStream in=new DataInputStream(c.getAssets().open("sounds/"+set+"-"+KINDS[kind]+".pcm"));
        try{
            ByteArrayOutputStream all=new ByteArrayOutputStream();byte[] b=new byte[8192];
            for(int n;(n=in.read(b))!=-1;)all.write(b,0,n);
            short[] x=new short[all.size()/2];
            java.nio.ByteBuffer.wrap(all.toByteArray()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(x);
            return x;
        }finally{in.close();}
    }
    void play(int kind){play(kind,0);}
    /** Repeats this many times more, or for ever with -1. A sound that fails to play must never stop the voice turn. */
    void play(int kind,int more){
        stop();
        short[] x=get(kind);
        if(x.length==0)return;
        try{
            track=new AudioTrack(AudioManager.STREAM_MUSIC,RATE,AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,x.length*2,AudioTrack.MODE_STATIC);
            track.write(x,0,x.length);
            if(more!=0)track.setLoopPoints(0,x.length,more);
            track.play();
        }catch(RuntimeException e){android.util.Log.i("TrioLocal","sound: "+e);stop();}
    }
    void stop(){
        if(track==null)return;
        try{track.stop();}catch(IllegalStateException ignored){}
        track.release();track=null;
    }
}
