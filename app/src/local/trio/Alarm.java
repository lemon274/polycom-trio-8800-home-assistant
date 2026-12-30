package local.trio;

import android.content.*;
import android.os.SystemClock;
import java.util.*;

/** Rings when a timer or alarm is over. Runs on the Trio, so it works without Home Assistant too. */
final class Alarm {
    private static final int CONSTANT_MS=600000,REMIND_MS=60000;
    private final Context context;private final Music music;private final Sounds sounds;
    private final SharedPreferences saved;
    private final LinkedList<String> rung=new LinkedList<String>();
    private volatile boolean on=true,stop;
    static volatile Alarm current;
    /** Rang, but nobody has stopped it yet. Outlives a restart of the listener. */
    private static volatile Screen.Timer pending;
    private static void log(String m){android.util.Log.i("TrioLocal","alarm: "+m);}

    Alarm(Context c,Music music)throws java.io.IOException{
        context=c;this.music=music;sounds=new Sounds(c);saved=c.getSharedPreferences("setup",Context.MODE_PRIVATE);
        rung.addAll(Arrays.asList(saved.getString("rung","").split(",")));
    }
    void start(){current=this;new Thread(new Runnable(){public void run(){while(on){Screen.Timer t=due();if(t!=null)ring(t);else SystemClock.sleep(150);}}},"TrioAlarm").start();}
    void close(){on=false;if(current==this)current=null;}
    /** True if it was ringing. */
    static boolean silence(){Alarm a=current;if(a==null||Screen.ringing==null)return false;a.stop=true;return true;}

    private Screen.Timer due(){
        long now=SystemClock.elapsedRealtime();
        // Someone is talking to it: ring right afterwards.
        if(Screen.phase!=Screen.IDLE)return null;
        if(pending!=null)return pending;
        for(Screen.Timer t:Screen.timers)if(!t.paused&&t.end<=now&&!rung.contains(t.id))return t;
        return null;
    }
    private void done(Screen.Timer t){
        rung.add(t.id);while(rung.size()>30)rung.removeFirst();
        StringBuilder b=new StringBuilder();for(String s:rung)b.append(b.length()>0?",":"").append(s);
        saved.edit().putString("rung",b.toString()).apply();
    }
    private void ring(Screen.Timer t){
        stop=false;pending=t;
        Screen.ringing=t.alarm?"Alarm":t.name.isEmpty()?"Timer":Character.toUpperCase(t.name.charAt(0))+t.name.substring(1);
        log("ringing");
        if(music!=null)music.hold(Music.RING,true);
        if(!MainActivity.shown&&context instanceof Listener)
            context.startActivity(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        sounds.play(Sounds.ALARM,-1);
        long calm=SystemClock.elapsedRealtime()+CONSTANT_MS;boolean busy=false,slow=false;
        // Only a person ends this. Woken in the same moment: the request goes first, and it rings again afterwards.
        while(on&&!stop&&!(busy=Screen.phase!=Screen.IDLE)){
            SystemClock.sleep(50);
            long now=SystemClock.elapsedRealtime();
            if(now<calm)continue;
            // Nobody came for a long time: ring once a minute instead of without a pause.
            sounds.play(Sounds.ALARM);calm=now+REMIND_MS;
            if(!slow){slow=true;log("nobody came, now once a minute");}
        }
        sounds.stop();
        if(stop){
            done(t);pending=null;
            // Others that ended while this one rang were heard as well.
            for(Screen.Timer x;(x=due())!=null;)done(x);
        }
        Screen.ringing=null;log(stop?"stopped":busy?"waits for a request":"interrupted");
        if(music!=null)music.hold(Music.RING,false);
    }
}
