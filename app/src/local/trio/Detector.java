package local.trio;

import android.content.Context;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;

/**
 * On-device wake word. No file writes or network access.
 * Two models listen together. "nabu" is strict and trained on Okay Nabu. "hey" is trained on Hey Nabu, but also
 * knows Okay Nabu, and mistakes "hey man" for it, so {@link Check} has to agree that it ended in "Nabu". Wakes when:
 *  - nabu is at least 60% sure and Check does not object, or
 *  - nabu is at least 85% sure and Check is not certain that it is wrong, or
 *  - hey is at least 80% sure and Check agrees.
 * The Settings page can move these limits.
 */
final class Detector implements Closeable {
    /** Limits for: wakes less easily, normally, more easily. Of 1275. */
    private static final int[] SURES={1109,765,574},HEYS={1199,1020,829};
    private static final float[] AGREES={.85f,.75f,.65f},DENIES={.5f,.55f,.5f};
    /** From here on the strict model wins, unless Check gives less than BARELY. Check often refuses real people's first try. */
    private static final int CERTAIN=1084;
    private static final float BARELY=.04f;
    private long network, hey, state;
    private final byte[] features = new byte[40];
    private final short[] noisy = new short[160];
    private int seed=0x2545f491;
    private final byte[] input = new byte[120];
    private final int[] scores = new int[5];
    // Hey Nabu takes two feature rows per step, Okay Nabu three.
    private final byte[] heyInput = new byte[80];
    private final int[] heyScores = new int[5];
    private int index, sum, offset, heyIndex, heySum, heyOffset;
    private Check check;
    // The last three opinions, taken 20 ms apart; the average has to pass.
    private final float[] opinions=new float[3];
    private int opinion;
    private boolean agreed, okayed;
    int peak, heyPeak;
    /** Highest average opinion since the log last asked. */
    float checkPeak;
    /** Highest single opinion while nabu was sure. */
    float okayPeak;
    /** Which rule fired. */
    String reason="";

    Detector(Context context) throws IOException {
        network=load(context,"nabu.tflite");
        if(network==0) throw new IOException("Wake model unavailable");
        // Optional. Without it only Okay Nabu works, with the strict rule.
        try { hey=load(context,"hey.tflite"); } catch(java.io.FileNotFoundException e) { hey=0; }
        if(hey==0) android.util.Log.i("TrioLocal","hey model unavailable");
        if(hey!=0) check=new Check(context.getAssets().open("check.bin"));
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

    boolean accept(short[] samples, int pos) throws IOException {
        // Digital silence between words, as the Trio's mic gives, confuses models trained in real rooms.
        for(int i=0;i<160;i++) { seed^=seed<<13; seed^=seed>>>17; seed^=seed<<5; noisy[i]=(short)Math.max(-32768,Math.min(32767,samples[pos+i]+(seed>>>8)%209-104)); }
        int status=Native.features(state,noisy,0,features);
        if(status<0) throw new IOException("Invalid microphone frame");
        if(status==0) return false;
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
            okayed=sum>=SURES[Look.WAKES.at]&&okayed();
        }
        if(okayed) reason="okay";
        else if(agreed) reason="hey";
        else return false;
        return true;
    }

    /** "Okay now" can fool the strict model as well, so Check may refuse it. */
    private boolean okayed() {
        if(check==null) return true;
        float score=check.score();
        okayPeak=Math.max(okayPeak,score);
        return score>=DENIES[Look.WAKES.at]||Look.WAKES.at>0&&sum>=CERTAIN&&score>=BARELY;
    }

    private void hey() {
        if(hey==0) return;
        check.add(features);
        System.arraycopy(features,0,heyInput,heyOffset,40);
        heyOffset=(heyOffset+40)%80;
        if(heyOffset!=0) return;
        int value=Math.max(0,Native.infer(hey,heyInput)), n=heyScores.length;
        heySum+=value-heyScores[heyIndex];
        heyScores[heyIndex]=value;
        heyIndex=(heyIndex+1)%n;
        heyPeak=Math.max(heyPeak,heySum);
        if(heySum<HEYS[Look.WAKES.at]) { opinions[0]=opinions[1]=opinions[2]=0; agreed=false; return; }
        opinions[opinion]=check.score();
        opinion=(opinion+1)%3;
        float average=(opinions[0]+opinions[1]+opinions[2])/3;
        checkPeak=Math.max(checkPeak,average);
        agreed=average>=AGREES[Look.WAKES.at];
    }

    /** Milliseconds one opinion takes on this Trio. Must stay under 20. */
    long time() {
        if(check==null) return 0;
        for(int i=0;i<20;i++) check.score();
        long start=System.nanoTime();
        for(int i=0;i<10;i++) check.score();
        return (System.nanoTime()-start)/10000000;
    }

    public void close() {
        if(state!=0) { Native.free(state); state=0; }
        if(hey!=0) { Native.wakeFree(hey); hey=0; }
        if(network!=0) { Native.wakeFree(network); network=0; }
    }
}
