package local.trio;

import android.content.Context;
import android.media.*;
import java.io.*;

/** Short feedback sounds, played from memory so they start quickly. */
final class Sounds {
    final short[] wake,think,none;
    private AudioTrack track;
    Sounds(Context c)throws IOException{wake=load(c,"wake");think=load(c,"think");none=load(c,"none");}
    private static short[] load(Context c,String name)throws IOException{
        DataInputStream in=new DataInputStream(c.getAssets().open(name+".pcm"));
        try{
            ByteArrayOutputStream all=new ByteArrayOutputStream();byte[] b=new byte[4096];
            for(int n;(n=in.read(b))!=-1;)all.write(b,0,n);
            short[] pcm=new short[all.size()/2];
            java.nio.ByteBuffer.wrap(all.toByteArray()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
            return pcm;
        }finally{in.close();}
    }
    /** A sound that fails to play must never stop the voice turn. */
    void play(short[] pcm,boolean repeat){
        stop();
        try{
            track=new AudioTrack(AudioManager.STREAM_MUSIC,16000,AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,pcm.length*2,AudioTrack.MODE_STATIC);
            track.write(pcm,0,pcm.length);
            if(repeat)track.setLoopPoints(0,pcm.length,-1);
            track.play();
        }catch(RuntimeException e){android.util.Log.i("TrioLocal","sound: "+e);stop();}
    }
    void stop(){
        if(track==null)return;
        try{track.stop();}catch(IllegalStateException ignored){}
        track.release();track=null;
    }
}
