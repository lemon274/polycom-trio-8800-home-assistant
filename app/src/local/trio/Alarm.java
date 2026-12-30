package local.trio;

import android.content.*;
import android.os.SystemClock;
import java.util.*;

/** Rings when a timer or alarm is over. Runs on the Trio, so it works without Home Assistant too. */
final class Alarm {
    private static final int RING_MS=180000;
    private final Context context;private final Music music;private final Sounds sounds;
    private final SharedPreferences saved;
    private final LinkedList<String> rung=new LinkedList<String>();
    private volatile boolean on=true,stop;
    static volatile Alarm current;
    private static void log(String m){android.util.Log.i("TrioLocal","alarm: "+m);}

    Alarm(Context c,Music music)throws java.io.IOException{
        context=c;this.music=music;sounds=new Sounds(c);saved=c.getSharedPreferences("setup",Context.MODE_PRIVATE);
        rung.addAll(Arrays.asList(saved.getString("rung","").split(",")));
    }
    void start(){current=this;new Thread(new Runnable(){public void run(){while(on){Screen.Timer t=due();if(t!=null)ring(t);else SystemClock.sleep(150);}}},"TrioAlarm").start();}
    void close(){on=false;stop=true;if(current==this)current=null;}
    /** True if it was ringing. */
    static boolean silence(){Alarm a=current;if(a==null||Screen.ringing==null)return false;a.stop=true;return true;}

    private Screen.Timer due(){
        long now=SystemClock.elapsedRealtime();
        // Someone is talking to it: ring right afterwards.
        if(Screen.phase!=Screen.IDLE)return null;
        for(Screen.Timer t:Screen.timers)if(!t.paused&&t.end<=now&&!rung.contains(t.id))return t;
        return null;
    }
    private void done(Screen.Timer t){
        rung.add(t.id);while(rung.size()>30)rung.removeFirst();
        StringBuilder b=new StringBuilder();for(String s:rung)b.append(b.length()>0?",":"").append(s);
        saved.edit().putString("rung",b.toString()).apply();
    }
    private void ring(Screen.Timer t){
        stop=false;
        Screen.ringing=t.alarm?"Alarm":t.name.isEmpty()?"Timer":Character.toUpperCase(t.name.charAt(0))+t.name.substring(1);
        done(t);log("ringing");
        if(music!=null)music.hold(Music.RING,true);
        if(!MainActivity.shown&&context instanceof Listener)
            context.startActivity(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        sounds.play(Sounds.ALARM,-1);
        long end=SystemClock.elapsedRealtime()+RING_MS;boolean busy=false;
        // Woken in the same moment: the request goes first, and it rings again afterwards.
        while(on&&!stop&&!(busy=Screen.phase!=Screen.IDLE)&&SystemClock.elapsedRealtime()<end)SystemClock.sleep(50);
        sounds.stop();
        if(busy)rung.remove(t.id);
        // Others that ended while this one rang were heard as well.
        for(Screen.Timer x;stop&&(x=due())!=null;)done(x);
        Screen.ringing=null;log(stop?"stopped":"gave up");
        if(music!=null)music.hold(Music.RING,false);
    }
}
