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
    private static final int BRIGHT_MS=60000,SETTLING_MS=600000;
    /** On screen right now. */
    static volatile boolean shown;
    private Face face;
    private Options options;
    private Home home;
    private String drawn="";
    private long lively;
    private float light=-2;

    public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Look.load(this);
        // Without this the keys change the ringtone whenever nothing is playing.
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        bared=SystemClock.elapsedRealtime();
        face=new Face(this,ZONE);home=new Home(this);
        options=new Options(this,new Runnable(){public void run(){poly();}});
        android.widget.FrameLayout both=new android.widget.FrameLayout(this);
        both.addView(face);both.addView(home);both.addView(options);
        setContentView(both);bare();
        // Android's volume box, for one, brings the buttons back and leaves them there.
        getWindow().getDecorView().setOnSystemUiVisibilityChangeListener(new View.OnSystemUiVisibilityChangeListener(){
            public void onSystemUiVisibilityChange(int now){if((now&View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)==0)bare();}});
        face.setOnTouchListener(new View.OnTouchListener(){public boolean onTouch(View v,MotionEvent e){
            boolean down=e.getAction()==MotionEvent.ACTION_DOWN,up=e.getAction()==MotionEvent.ACTION_UP;
            // On a dark screen the first touch only lights it up.
            if(down)waking=light>=0&&light<.1f;
            lively=SystemClock.elapsedRealtime();
            if(waking)return true;
            if(down){
                int b=face.buttonAt(e.getX(),e.getY());
                Screen.Remote r=Screen.remote;
                if(b>=0&&r!=null){pressing=true;face.press(b);r.press(b);}
                else sliding=face.grab(e.getX(),e.getY());
            }else if(sliding){
                if(!up&&e.getAction()!=MotionEvent.ACTION_CANCEL){face.slide(e.getX());return true;}
                sliding=false;
                int to=face.release();Screen.Remote r=Screen.remote;
                if(up&&to>=0&&r!=null)r.seek(to);
            }else if(up||e.getAction()==MotionEvent.ACTION_CANCEL){
                boolean used=pressing;
                pressing=false;face.press(-1);
                if(used||!up)return true;
                if(face.settingsAt(e.getX(),e.getY()))options.show();
                else if(face.homeAt(e.getX(),e.getY()))home.show();
                else if(Screen.phase==Screen.IDLE&&Screen.until!=0)Screen.until=1; // Seen the answer: back to the song or the clock.
            }
            return true;
        }});
    }
    private boolean pressing,sliding,waking,hushing;
    /** No Android buttons. A swipe from the edge of the screen brings them back for a moment. */
    private void bare(){
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }
    /**
     * Android can ignore that while Poly's screen is making way, and asking for the same thing again does nothing. So let go first, then ask.
     * Sometimes it also opens this screen without giving it the focus. Then the buttons stay and no keys arrive, so come to the front once more.
     */
    private void stayBare(){
        long now=SystemClock.elapsedRealtime();
        if(barings>=5||now-bared<2000)return;
        android.util.DisplayMetrics all=new android.util.DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(all);
        if(face.getHeight()==0)return;
        if(face.getHeight()>=all.heightPixels){barings=0;return;}
        bared=now;barings++;
        boolean focus=hasWindowFocus();
        android.util.Log.i("TrioLocal","hiding the Android buttons again, focus="+focus);
        if(!focus){startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP));return;}
        getWindow().getDecorView().setSystemUiVisibility(0);
        face.postDelayed(new Runnable(){public void run(){bare();}},150);
    }
    private long bared;
    private int barings;
    @Override public void onWindowFocusChanged(boolean has){super.onWindowFocusChanged(has);if(has)bare();}
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(options.open()||home.open())lively=SystemClock.elapsedRealtime();
        // While it rings, a touch anywhere stops it and does nothing else.
        if(e.getAction()==MotionEvent.ACTION_DOWN)hushing=Alarm.silence();
        if(hushing){lively=SystemClock.elapsedRealtime();return true;}
        return super.dispatchTouchEvent(e);
    }
    @Override public void onBackPressed(){if(options.open())options.close();else if(home.open())home.close();else super.onBackPressed();}
    private void poly(){
        try{
            Intent launch=getPackageManager().getLaunchIntentForPackage("polycom.home.spipgui");
            if(launch!=null){Listener.keepOpen(this,false);startActivity(launch);return;}
        }catch(RuntimeException ignored){}
        Toast.makeText(this,"Settings unavailable",Toast.LENGTH_SHORT).show();
    }
    /** Key numbers only, to learn what the Trio's own keys send. */
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        android.util.Log.i("TrioLocal","key "+e.getKeyCode()+" action "+e.getAction());
        int k=e.getKeyCode();
        if(k==KeyEvent.KEYCODE_VOLUME_UP||k==KeyEvent.KEYCODE_VOLUME_DOWN){
            // The screen shows the volume itself, so Android's own box stays away.
            if(e.getAction()==KeyEvent.ACTION_DOWN)((android.media.AudioManager)getSystemService(AUDIO_SERVICE)).adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                k==KeyEvent.KEYCODE_VOLUME_UP?android.media.AudioManager.ADJUST_RAISE:android.media.AudioManager.ADJUST_LOWER,0);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
    /** Full light while something happens, softer when it is only a clock, and very low at night. */
    private void dim(){
        long now=SystemClock.elapsedRealtime();
        Screen.Track t=Screen.track;
        if(Face.talking()||Screen.ringing!=null||t!=null&&t.playing)lively=now;
        int hour=Calendar.getInstance(ZONE).get(Calendar.HOUR_OF_DAY);
        float want=options.open()&&now<options.previewUntil?options.preview:now-lively<BRIGHT_MS?-1:Look.idle(hour);
        if(want==light)return;
        light=want;
        WindowManager.LayoutParams p=getWindow().getAttributes();p.screenBrightness=want;getWindow().setAttributes(p);
    }
    private final Runnable update=new Runnable(){public void run(){
        if(!Face.talking()&&Screen.until!=0){Screen.until=0;Screen.heard=Screen.reply="";}
        // A request, or nobody touching it for a while, brings the normal screen back.
        if(Face.talking()||Screen.ringing!=null||SystemClock.elapsedRealtime()-lively>=BRIGHT_MS){if(options.open())options.close();if(home.open())home.close();}
        if(home.open())home.refresh();
        String key=face.key();
        if(!key.equals(drawn)){drawn=key;face.invalidate();}
        dim();stayBare();
        // The wake word shares this processor, so only move when there is something to see.
        face.postDelayed(this,Screen.phase!=Screen.IDLE||Screen.ringing!=null?50:200);
    }};
    protected void onResume(){
        super.onResume();
        shown=true;lively=SystemClock.elapsedRealtime();
        Listener.keepOpen(this,true);
        startService(new Intent(this,Listener.class));
        face.removeCallbacks(update);update.run();
    }
    protected void onPause(){
        shown=false;options.close();home.close();face.removeCallbacks(update);super.onPause();
        // Poly's screen covers this one more than once in the first minutes after a restart. Going there by hand is remembered, and left alone.
        if(SystemClock.elapsedRealtime()<SETTLING_MS)startService(new Intent(this,Listener.class).putExtra("restarted",true));
    }
}
