package local.trio;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.*;
import android.widget.Toast;
import java.util.*;

/** The screen. Opening it always starts listening. */
public final class MainActivity extends Activity {
    private static final TimeZone ZONE=TimeZone.getTimeZone(Config.TIME_ZONE);
    private static final int BRIGHT_MS=60000,NIGHT_FROM=22,NIGHT_TO=7;
    /** On screen right now. */
    static volatile boolean shown;
    private Face face;
    private String drawn="";
    private long lively;
    private float light=-2;

    public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        face=new Face(this,ZONE);
        setContentView(face);
        face.setOnTouchListener(new View.OnTouchListener(){public boolean onTouch(View v,MotionEvent e){
            boolean down=e.getAction()==MotionEvent.ACTION_DOWN,up=e.getAction()==MotionEvent.ACTION_UP;
            // On a dark screen the first touch only lights it up.
            if(down)waking=light>=0&&light<.1f;
            lively=SystemClock.elapsedRealtime();
            if(waking)return true;
            if(down){
                int b=face.buttonAt(e.getX(),e.getY());
                if(b>=0){holding=b;face.press(b);act.run();}
            }else if(up||e.getAction()==MotionEvent.ACTION_CANCEL){
                boolean used=holding>=0;
                holding=-1;face.removeCallbacks(act);face.press(-1);
                if(used||!up)return true;
                if(face.phoneAt(e.getX(),e.getY()))phone();
                else if(Screen.phase==Screen.IDLE&&Screen.until!=0)Screen.until=1; // Seen the answer: back to the song or the clock.
            }
            return true;
        }});
    }
    private int holding=-1;
    private boolean waking;
    /** One press, or a steady change while a volume button is held. */
    private final Runnable act=new Runnable(){public void run(){
        Screen.Remote r=Screen.remote;int b=holding;
        if(r==null||b<0)return;
        r.press(b);
        if(b==Screen.SOFTER||b==Screen.LOUDER)face.postDelayed(this,300);
    }};
    private void phone(){
        try{
            Intent launch=getPackageManager().getLaunchIntentForPackage("polycom.home.spipgui");
            if(launch!=null){Listener.keepOpen(this,false);startActivity(launch);return;}
        }catch(RuntimeException ignored){}
        Toast.makeText(this,"Phone screen unavailable",Toast.LENGTH_SHORT).show();
    }
    /** Key numbers only, to learn what the phone's own keys send. */
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        android.util.Log.i("TrioLocal","key "+e.getKeyCode()+" action "+e.getAction());
        return super.dispatchKeyEvent(e);
    }
    /** Full light while something happens, softer when it is only a clock, and very low at night. */
    private void dim(){
        long now=SystemClock.elapsedRealtime();
        Screen.Track t=Screen.track;
        if(Face.talking()||t!=null&&t.playing)lively=now;
        int hour=Calendar.getInstance(ZONE).get(Calendar.HOUR_OF_DAY);
        float want=now-lively<BRIGHT_MS?-1:hour>=NIGHT_FROM||hour<NIGHT_TO?.02f:.35f;
        if(want==light)return;
        light=want;
        WindowManager.LayoutParams p=getWindow().getAttributes();p.screenBrightness=want;getWindow().setAttributes(p);
    }
    private final Runnable update=new Runnable(){public void run(){
        if(!Face.talking()&&Screen.until!=0){Screen.until=0;Screen.heard=Screen.reply="";}
        String key=face.key();
        if(!key.equals(drawn)){drawn=key;face.invalidate();}
        dim();
        // The wake word shares this processor, so only move when there is something to see.
        face.postDelayed(this,Screen.phase!=Screen.IDLE?50:200);
    }};
    protected void onResume(){
        super.onResume();
        shown=true;lively=SystemClock.elapsedRealtime();
        Listener.keepOpen(this,true);
        startService(new Intent(this,Listener.class));
        face.removeCallbacks(update);update.run();
    }
    protected void onPause(){shown=false;face.removeCallbacks(update);super.onPause();}
}
