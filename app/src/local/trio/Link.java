package local.trio;

import android.content.Context;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** The line to Home Assistant between requests: lights, weather, timers and announcements. One JSON object per line. */
final class Link {
    static final int PORT=15061,MOST=4<<20;
    private static final long STALE_MS=20*60000;
    private static final BlockingQueue<String> out=new LinkedBlockingQueue<String>(50);
    private final Context context;private final Music music;private final Sounds sounds;private final String host;private final int port;
    private volatile boolean on=true;
    private volatile Socket socket;
    private String boot;
    private long last;
    private static void log(String m){android.util.Log.i("TrioLocal","link: "+m);}

    Link(Context c,Music music,Sounds sounds,String host,int port){context=c;this.music=music;this.sounds=sounds;this.host=host;this.port=port;}
    void start(){new Thread(new Runnable(){public void run(){work();}},"TrioLink").start();}
    void close(){on=false;hush();shut(socket);Screen.linked=false;}
    private static void shut(Socket s){if(s!=null)try{s.close();}catch(IOException ignored){}}

    /** Safe on the main thread. Lost if there is no connection. */
    static void tap(String id){try{out.offer(new JSONObject().put("tap",id).toString());}catch(JSONException ignored){}}
    static void debug(){try{out.offer(new JSONObject().put("debug",Look.debug()).toString());}catch(JSONException ignored){}}

    private void work(){
        long wait=1000;
        while(on){
            final Socket s=new Socket();socket=s;
            try{
                s.connect(new InetSocketAddress(host,port),5000);s.setTcpNoDelay(true);
                // Home Assistant says something at least every 20 seconds.
                s.setSoTimeout(50000);
                out.clear();debug();
                Thread writer=new Thread(new Runnable(){public void run(){write(s);}},"TrioLinkOut");writer.start();
                BufferedReader in=new BufferedReader(new InputStreamReader(s.getInputStream(),"UTF-8"),32768);
                for(String line;on&&(line=line(in))!=null;){
                    last=SystemClock.elapsedRealtime();
                    if(!Screen.linked){Screen.linked=true;log("connected");wait=1000;}
                    try{read(new JSONObject(line));}catch(JSONException e){log("unreadable");}
                }
            }catch(IOException e){if(on&&Screen.linked)log("lost: "+e);}
            shut(s);Screen.linked=false;
            if(SystemClock.elapsedRealtime()-last>STALE_MS)Screen.weather=null;
            if(on)SystemClock.sleep(wait);
            wait=Math.min(15000,wait*2);
        }
    }
    private static String line(Reader in)throws IOException{
        StringBuilder b=new StringBuilder();
        for(int c;(c=in.read())!=-1;){if(c=='\n')return b.toString();if(b.length()>MOST)throw new IOException("line too long");b.append((char)c);}
        return null;
    }
    private void write(Socket s){
        try{
            OutputStream o=s.getOutputStream();
            while(on&&!s.isClosed()){String m=out.poll(1,TimeUnit.SECONDS);if(m!=null){o.write((m+"\n").getBytes("UTF-8"));o.flush();}}
        }catch(IOException e){shut(s);}catch(InterruptedException e){shut(s);}
    }
    private static String text(JSONObject o,String k){return o.isNull(k)?"":o.optString(k,"");}
    private static Integer number(JSONObject o,String k){return o.isNull(k)?null:Integer.valueOf(o.optInt(k));}
    private void read(JSONObject m)throws JSONException{
        if(m.has("weather")){
            JSONObject w=m.optJSONObject("weather");
            if(w==null)Screen.weather=null;
            else{Screen.Weather x=new Screen.Weather();x.sky=text(w,"sky");x.now=number(w,"now");x.high=number(w,"high");x.low=number(w,"low");Screen.weather=x;}
        }
        JSONArray list=m.optJSONArray("buttons");
        if(list!=null){
            Screen.Button[] all=new Screen.Button[list.length()];
            for(int i=0;i<all.length;i++){
                JSONObject b=list.getJSONObject(i);Screen.Button x=all[i]=new Screen.Button();
                x.id=text(b,"id");x.name=text(b,"name");x.room=text(b,"room");x.on=b.optBoolean("on");x.off=b.optBoolean("off");
            }
            Screen.buttons=all;
        }
        list=m.optJSONArray("timers");
        if(list!=null)timers(list,text(m,"boot"));
        if(m.has("voice"))music.voice(m.getInt("voice"));
        if(m.has("louder"))music.voice(Look.voice()+m.getInt("louder"));
        if(m.has("say"))say(text(m,"say"),android.util.Base64.decode(text(m,"pcm"),android.util.Base64.DEFAULT));
    }
    private void timers(JSONArray list,String from)throws JSONException{
        long now=SystemClock.elapsedRealtime();
        List<Screen.Timer> all=new ArrayList<Screen.Timer>();
        Set<String> known=new HashSet<String>();
        for(int i=0;i<list.length();i++){
            JSONObject o=list.getJSONObject(i);Screen.Timer t=new Screen.Timer();
            t.id=text(o,"id");t.name=text(o,"name");t.left=o.optLong("left")*1000;t.end=now+t.left;t.paused=o.optBoolean("paused");t.alarm=o.optBoolean("alarm");
            all.add(t);known.add(t.id);
        }
        // Home Assistant forgets its timers when it restarts. The Trio still counts them down.
        if(boot!=null&&!boot.equals(from))for(Screen.Timer t:Screen.timers)t.orphan=!t.alarm&&!t.paused;
        for(Screen.Timer t:Screen.timers)if(t.orphan&&!known.contains(t.id)&&t.end>now-2000)all.add(t);
        boot=from;
        Collections.sort(all,new Comparator<Screen.Timer>(){public int compare(Screen.Timer a,Screen.Timer b){return a.end<b.end?-1:a.end>b.end?1:0;}});
        Screen.timers=all.toArray(new Screen.Timer[all.size()]);
    }

    private final Object mouth=new Object();
    private volatile int turn;
    /** Cuts off an announcement. */
    void hush(){turn++;}
    private void say(final String text,final byte[] pcm){
        new Thread(new Runnable(){public void run(){synchronized(mouth){speak(text,pcm);}}},"TrioSay").start();
    }
    private void speak(String text,byte[] pcm){
        // Never into a conversation or over an alarm.
        for(int i=0;i<600&&on&&(Screen.phase!=Screen.IDLE||Screen.ringing!=null);i++)SystemClock.sleep(200);
        if(!on||Screen.phase!=Screen.IDLE||Screen.ringing!=null)return;
        int mine=turn;AudioTrack track=null;
        music.hold(Music.SAY,true);
        Screen.heard="";Screen.reply=text;Screen.phase=Screen.SPEAKING;
        try{
            sounds.play(Sounds.WAKE);SystemClock.sleep(Sounds.millis(Sounds.WAKE)+150);
            int size=Math.max(4096,AudioTrack.getMinBufferSize(16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT));
            track=new AudioTrack(AudioManager.STREAM_MUSIC,16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT,size,AudioTrack.MODE_STREAM);
            track.play();
            for(int at=0;at<pcm.length&&on&&turn==mine;){int n=track.write(pcm,at,Math.min(1280,pcm.length-at));if(n<=0)break;at+=n;}
            if(turn==mine){track.stop();SystemClock.sleep(size*1000L/32000+100);}
        }catch(RuntimeException e){log("announcement "+e);}
        finally{
            if(track!=null)track.release();
            // Someone talked over it: the screen is theirs now.
            if(turn==mine){Screen.until=SystemClock.elapsedRealtime()+10000;Screen.phase=Screen.IDLE;}
            music.hold(Music.SAY,false);
        }
    }
}
