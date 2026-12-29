package local.trio;

import android.content.Context;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;

/**
 * On-device wake word. No file writes or network access.
 * Two models listen together. "nabu" is strict and trained on Okay Nabu. "hey" is trained on Hey Nabu, but also
 * knows Okay Nabu, and mistakes "hey man" for it. Wakes when:
 *  - nabu is at least 90% sure, or
 *  - nabu is at least 40% sure and hey is sure within 0.4 s, which catches quieter or higher voices, or
 *  - hey is sure for 0.4 s in a row (0.1 s over music, where a mistake only pauses the song).
 */
final class Detector implements Closeable {
    private static final int SURE=1148,HALF=510,HEY=1237,HEY_LONG=5049,NEAR=40;
    private long network, hey, state;
    private final byte[] features = new byte[40];
    private final byte[] input = new byte[120];
    private final int[] scores = new int[5];
    // Hey Nabu takes two feature rows per step, Okay Nabu three.
    private final byte[] heyInput = new byte[80];
    private final int[] heyScores = new int[20];
    private int index, sum, offset, heyIndex, heySum, heyLong, heyOffset;
    private int now, lastHalf=-1000, lastHey=-1000; // in 10 ms feature rows
    int peak, heyPeak;
    /** Which rule fired. */
    String reason="";

    Detector(Context context) throws IOException {
        network=load(context,"nabu.tflite");
        if(network==0) throw new IOException("Wake model unavailable");
        // Optional. Without it only Okay Nabu works, with the strict rule.
        try { hey=load(context,"hey.tflite"); } catch(java.io.FileNotFoundException e) { hey=0; }
        if(hey==0) android.util.Log.i("TrioLocal","hey model unavailable");
        state=Native.create();
        if(state==0) { close(); throw new IOException("Audio frontend unavailable"); }
    }
    private static long load(Context context,String name) throws IOException {
        ByteArrayOutputStream model=new ByteArrayOutputStream(65536);
        InputStream asset=context.getAssets().open(name);
        try {
            byte[] chunk = new byte[8192];
            for(int n;(n=asset.read(chunk))!=-1;) model.write(chunk,0,n);
        } finally { asset.close(); }
        return Native.wakeCreate(model.toByteArray());
    }

    boolean accept(short[] samples, int pos, boolean music) throws IOException {
        int status=Native.features(state,samples,pos,features);
        if(status<0) throw new IOException("Invalid microphone frame");
        if(status==0) return false;
        now++;
        hey();
        System.arraycopy(features,0,input,offset,40);
        offset=(offset+40)%120;
        if(offset==0) {
            int value=Native.infer(network,input);
            if(value<0) throw new IOException("Inference failed");
            sum+=value-scores[index];
            scores[index]=value;
            index=(index+1)%scores.length;
            peak=Math.max(peak,sum);
            if(sum>=HALF) lastHalf=now;
        }
        if(sum>=SURE) reason="okay";
        else if(now-lastHalf<NEAR&&now-lastHey<NEAR) reason="both";
        else if(heyLong>=HEY_LONG||music&&heySum>=HEY) reason="hey";
        else return false;
        return true;
    }

    private void hey() {
        if(hey==0) return;
        System.arraycopy(features,0,heyInput,heyOffset,40);
        heyOffset=(heyOffset+40)%80;
        if(heyOffset!=0) return;
        int value=Math.max(0,Native.infer(hey,heyInput)), n=heyScores.length;
        heySum+=value-heyScores[(heyIndex+n-5)%n];
        heyLong+=value-heyScores[heyIndex];
        heyScores[heyIndex]=value;
        heyIndex=(heyIndex+1)%n;
        heyPeak=Math.max(heyPeak,heySum);
        if(heySum>=HEY) lastHey=now;
    }

    public void close() {
        if(state!=0) { Native.free(state); state=0; }
        if(hey!=0) { Native.wakeFree(hey); hey=0; }
        if(network!=0) { Native.wakeFree(network); network=0; }
    }
}
