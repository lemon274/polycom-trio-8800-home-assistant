package local.trio;

import android.content.Context;
import java.io.IOException;

/** Keeps listening for the wake phrase while Home Assistant thinks and talks, so it can be interrupted. */
final class Ears extends Thread {
    interface Source { void read(short[] samples) throws IOException; }
    private final Context context;
    private final Source mic;
    private volatile boolean stop;
    /** Set once the wake phrase is heard. The mic is left alone from then on. */
    volatile boolean heard;
    volatile Throwable error;
    Detector detector;

    Ears(Context c,Source s){super("TrioEars");context=c;mic=s;}

    public void run(){
        short[] frame=new short[320];
        try{
            detector=new Detector(context);
            while(!stop&&!heard){
                mic.read(frame);
                if(detector.accept(frame,0)||detector.accept(frame,160))heard=true;
            }
        }catch(IOException e){error=e;}catch(RuntimeException e){error=e;}
        java.util.Arrays.fill(frame,(short)0);
    }

    /** Stops listening. Hands over the warm detector, or null when it has fired or failed. */
    Detector finish(){
        stop=true;
        boolean interrupted=false;
        while(isAlive())try{join();}catch(InterruptedException e){interrupted=true;}
        if(interrupted)Thread.currentThread().interrupt();
        if(!heard&&error==null)return detector;
        if(detector!=null)detector.close();
        return null;
    }
}
