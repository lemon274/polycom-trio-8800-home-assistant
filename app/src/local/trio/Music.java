package local.trio;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Network player for Music Assistant (SlimProto, plain PCM). Talks only to the Home Assistant host. */
final class Music implements Screen.Remote {
    static final String HOST=Config.HOME_ASSISTANT;
    private static final int PORT=3483,LIMIT=3<<20,PIECE=8192;
    /** One song: what has arrived, and what has been handed to the speaker. */
    private static final class Song{
        final ArrayDeque<byte[]> data=new ArrayDeque<byte[]>();
        int size,rate=44100,channels=2,threshold;boolean auto,ended,ready,begun;long received,startFrame;Socket socket;
    }
    private final ArrayDeque<Song> songs=new ArrayDeque<Song>();
    private final Object lock=new Object();
    private volatile boolean on=true;
    private boolean running,go;          // running: not paused. go: server released the stream body.
    private boolean held;                // held: silent while someone is talking to the Trio.
    /** The quietest an alarm rings. */
    private static final int ALARM=40;
    private boolean mute;                // Volume 0 in Music Assistant silences music only, never the spoken answers.
    private final AudioManager manager;private final SharedPreferences saved;
    private int shared=-1;               // The volume the Trio and Music Assistant agree on. -1: not told yet.
    private long tellAt=Long.MAX_VALUE;
    private final LinkedBlockingQueue<Integer> presses=new LinkedBlockingQueue<Integer>();
    private Boolean wish;private long wishUntil; // What pause or play was asked for, until the server has caught up.
    private AudioTrack out;private int outRate,outChannels;private long written,room;
    private Socket link;private OutputStream send;
    private Song playing;
    private static void log(String m){android.util.Log.i("TrioLocal","music: "+m);}

    Music(Context c){
        manager=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE);
        saved=c.getSharedPreferences("setup",Context.MODE_PRIVATE);
        // The Trio falls back to 5 of 100 whenever it restarts.
        int now=level(),last=saved.getInt("volume",-1);
        if(last>=0&&last!=now)level(last);else if(now<15)level(15);
        Screen.volume=level();
        log("volume "+level()+" of 100");
    }
    private int most(){return Math.max(1,manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));}
    /** The Trio's own volume. The volume keys change it too. */
    private int level(){return Math.round(manager.getStreamVolume(AudioManager.STREAM_MUSIC)*100f/most());}
    private void level(int v){manager.setStreamVolume(AudioManager.STREAM_MUSIC,Math.round(Math.max(1,Math.min(100,v))*most()/100f),0);}
    /** What Music Assistant sends for each volume, the same sum as in its player library. */
    static int gainOf(int v){
        if(v<=0)return 0;
        double db=v>25?37/75.*(v-100):37/25.*v-74,x=Math.pow(10,db/20);
        return db>=-30?(int)(x*256+.5)*256:(int)(x*65536+.5);
    }
    static int levelOf(int gain){
        int best=1;
        for(int v=1;v<=100;v++)if(Math.abs(gainOf(v)-gain)<=Math.abs(gainOf(best)-gain))best=v;
        return best;
    }
    /** Music Assistant changed the volume, by voice or from its own screen. */
    private void louder(int gain){
        synchronized(lock){
            mute=gain<=0;volume();
            // Right after connecting it repeats an old value. The Trio knows better.
            if(mute||shared<0||gainOf(shared)==gain)return;
            // Asked for by voice, so the assistant is still talking: it applies when the music is back.
            if(before>=0)shared=before=levelOf(gain);
            else{level(levelOf(gain));shared=level();}
        }
        volumeMoved(shared);log("volume "+shared+" from Music Assistant");
    }
    private void volumeMoved(int v){
        Screen.volume=v;Screen.volumeVoice=false;Screen.volumeAt=SystemClock.elapsedRealtime();
        saved.edit().putInt("volume",v).apply();
    }
    /** The Trio's own keys change its volume, so tell Music Assistant. */
    private void share(){
        int now;boolean moved;
        synchronized(lock){
            if(before>=0){keys();return;}
            now=level();
            // The Trio needs a moment to go back to the music's volume. That is not a key press.
            if(now!=shared&&SystemClock.elapsedRealtime()<settled)return;
            if(shared<0&&SystemClock.elapsedRealtime()<tellAt)return;
            moved=now!=shared;if(!moved)return;
            if(shared>=0)mute=false;
            shared=now;volume();
        }
        if(now!=Screen.volume)volumeMoved(now);
        tell("mixer","volume",now);log("volume "+now+" from the Trio");
    }
    public void press(int button){if(button!=Screen.PAUSE)busy=SystemClock.elapsedRealtime()+6000;presses.offer(button);}
    /** Until when the song may be missing because the next one, or another part of it, is on its way. */
    private volatile long busy;
    /** Until when the server may still report the place from before a jump. */
    private volatile long jumped;
    /** Jumps within the song. Music Assistant starts it there, also when it was paused. */
    public void seek(int seconds){
        long now=SystemClock.elapsedRealtime();
        busy=now+6000;jumped=now+3000;
        Screen.Track t=Screen.track;if(t!=null)t.move(seconds);
        presses.offer(-1-seconds);
    }
    private void buttons(){
        while(on)try{
            Integer b=presses.poll(1,TimeUnit.SECONDS);
            if(b==null)continue;
            if(b<0){
                synchronized(lock){if(!playingNow()){wish=true;wishUntil=SystemClock.elapsedRealtime()+6000;}}
                Screen.Track t=Screen.track;if(t!=null)t.show(true);
                tell("time",-1-b);log("jump to "+(-1-b)+" s");continue;
            }
            if(b==Screen.PAUSE){
                boolean play;
                synchronized(lock){
                    play=!playingNow();wish=play;wishUntil=SystemClock.elapsedRealtime()+4000;
                    // Quiet at once. The server confirms a moment later.
                    if(!play){running=false;if(out!=null)try{out.pause();}catch(IllegalStateException ignored){}}
                }
                Screen.Track t=Screen.track;if(t!=null)t.show(play);
                if(play)tell("play");else tell("pause",1);
            }else tell("button",b==Screen.NEXT?"jump_fwd":"jump_rew");
            log("button "+b);
        }catch(InterruptedException e){return;}
    }
    /** Playing, or about to. Call with the lock held. */
    private boolean playingNow(){
        if(wish!=null&&(wish==running||SystemClock.elapsedRealtime()>=wishUntil))wish=null;
        return wish!=null?wish:running;
    }
    private boolean tell(Object... command){
        try{ask(command);return true;}
        catch(IOException e){log("request "+e);}catch(org.json.JSONException e){log("request unreadable");}
        return false;
    }
    private static org.json.JSONObject ask(Object... command)throws IOException,org.json.JSONException{
        org.json.JSONArray words=new org.json.JSONArray();for(Object o:command)words.put(o);
        org.json.JSONObject body=new org.json.JSONObject().put("id",1).put("method","slim.request")
            .put("params",new org.json.JSONArray().put("02:54:52:49:4f:01").put(words));
        org.json.JSONObject r=new org.json.JSONObject(new String(get("http://"+HOST+":9000/jsonrpc.js",body.toString(),1<<18),"UTF-8")).optJSONObject("result");
        return r==null?new org.json.JSONObject():r;
    }

    void start(){
        Screen.remote=this;current=this;
        new Thread(new Runnable(){public void run(){buttons();}},"TrioMusicKeys").start();
        new Thread(new Runnable(){public void run(){control();}},"TrioMusicLink").start();
        new Thread(new Runnable(){public void run(){speaker();}},"TrioMusicOut").start();
        new Thread(new Runnable(){public void run(){details();}},"TrioMusicInfo").start();
    }
    void close(){hold(~0,false);if(current==this)current=null;if(Screen.remote==this)Screen.remote=null;on=false;synchronized(lock){drop();shut(link);lock.notifyAll();}}
    /** Freezes the music while someone is talking to the Trio. It carries on afterwards unless told to stop. */
    void hold(int who,boolean yes){
        synchronized(lock){
            holders=yes?holders|who:holders&~who;held=holders!=0;
            if(held&&out!=null)try{out.pause();}catch(IllegalStateException ignored){}
            balance();lock.notifyAll();
        }
    }
    static final int VOICE=1,RING=2,SAY=4,TRY=8;
    /** The one that is running, for the Settings page. */
    static volatile Music current;
    private int holders;
    /** The assistant has its own volume. The music's is kept here meanwhile, or -1. */
    private int before=-1,lifted;private long settled;
    /** Call with the lock held, after the music went quiet and before it carries on. */
    private void balance(){
        if(holders==0){
            if(before<0)return;
            keys();level(before);before=-1;settled=SystemClock.elapsedRealtime()+700;return;
        }
        if(before<0)before=level();else keys();
        // An alarm must be heard, however low the voice is.
        level((holders&RING)!=0?Math.max(ALARM,Look.voice()):Look.voice());lifted=level();
    }
    /** Changes the assistant's volume by voice: the answer is already spoken at the new one. */
    void voice(int v){
        synchronized(lock){
            if(before>=0)keys();
            Look.voice(saved,Math.max(5,Math.min(100,v)));
            if(before>=0&&(holders&RING)==0){level(Look.voice());lifted=level();}
            Screen.volume=Look.voice();Screen.volumeVoice=true;Screen.volumeAt=SystemClock.elapsedRealtime();log("voice volume "+Look.voice());
        }
    }
    /** The volume keys, pressed while the assistant is talking, change the assistant's volume. Lock held. */
    private void keys(){
        int now=level();
        if(now==lifted)return;
        lifted=now;
        if((holders&RING)!=0)return;
        Look.voice(saved,now);
        Screen.volume=now;Screen.volumeVoice=true;Screen.volumeAt=SystemClock.elapsedRealtime();log("voice volume "+now);
    }
    boolean active(){synchronized(lock){return running&&playing!=null;}}

    private static void shut(Socket s){if(s!=null)try{s.close();}catch(IOException ignored){}}
    private void volume(){if(out!=null){float v=mute?0:1;out.setStereoVolume(v,v);}}
    /** Forgets everything queued. Call with the lock held. */
    private void drop(){
        for(Song s:songs)shut(s.socket);
        songs.clear();playing=null;running=false;go=false;
        if(out!=null){try{out.pause();out.flush();}catch(IllegalStateException ignored){}}
        written=0;rebuild=true;
    }
    private boolean rebuild;

    private void message(String op,byte[] body){
        try{
            synchronized(this){
                OutputStream o=send;if(o==null)return;
                o.write(ByteBuffer.allocate(8+body.length).put(op.getBytes("US-ASCII")).putInt(body.length).put(body).array());o.flush();
            }
        }catch(IOException e){shut(link);}
    }
    private void status(String event,int stamp){
        long bytes=0;int queued=0,ms=0;
        synchronized(lock){
            Song s=playing!=null?playing:songs.peek();
            for(Song x:songs)queued+=x.size;
            if(s!=null){bytes=s.received;if(s.begun&&out!=null&&!rebuild)ms=(int)(Math.max(0,head()-s.startFrame)*1000/s.rate);}
        }
        ByteBuffer b=ByteBuffer.allocate(51);
        try{b.put(event.getBytes("US-ASCII"));}catch(UnsupportedEncodingException e){return;}
        b.put((byte)0).put((byte)0).put((byte)0).putInt(LIMIT).putInt(queued).putInt((int)(bytes>>>32)).putInt((int)bytes)
            .putShort((short)-1).putInt((int)SystemClock.elapsedRealtime()).putInt(LIMIT).putInt(queued)
            .putInt(ms/1000).putShort((short)0).putInt(ms).putInt(stamp);
        message("STAT",b.array());
    }
    /** Keeps the title, artist and picture on the screen up to date. Asks the same host the music comes from. */
    private void details(){
        Song last=null;long next=0,gone=0;
        while(on){
            Song s;boolean play;
            share();
            synchronized(lock){s=playing!=null?playing:songs.peek();play=playingNow();}
            Screen.Track t=Screen.track;
            long now=SystemClock.elapsedRealtime();
            if(s!=null)gone=0;else if(gone==0)gone=now;
            // Between two songs, and during a jump, there is none for a moment. The screen stays.
            if(s==null){if(now>=busy&&now-gone>=900){Screen.track=null;last=null;}}
            else if(s!=last||now>=next||t!=null&&t.playing!=play&&now>=next-3500){
                last=s;next=now+4000;
                try{Screen.Track got=look(t);if(got!=null){synchronized(lock){got.playing=playingNow();}
                    if(t!=null&&t==Screen.track&&got.title.equals(t.title)&&SystemClock.elapsedRealtime()<jumped){got.position=t.position;got.at=t.at;}
                    if(on)Screen.track=got;if(t==null||!got.image.equals(t.image)||!got.title.equals(t.title))next=now+1500;}}
                catch(IOException e){log("details "+e);}
                catch(org.json.JSONException e){log("details unreadable");}
            }
            SystemClock.sleep(300);
        }
        Screen.track=null;
    }
    private static byte[] get(String url,String body,int limit)throws IOException{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        try{
            c.setConnectTimeout(4000);c.setReadTimeout(8000);c.setInstanceFollowRedirects(false);
            if(body!=null){
                c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
                c.getOutputStream().write(body.getBytes("UTF-8"));
            }
            if(c.getResponseCode()!=200)throw new IOException("HTTP "+c.getResponseCode());
            InputStream in=c.getInputStream();ByteArrayOutputStream all=new ByteArrayOutputStream();byte[] b=new byte[8192];
            for(int n;(n=in.read(b))!=-1;){all.write(b,0,n);if(all.size()>limit)throw new IOException("too large");}
            return all.toByteArray();
        }finally{c.disconnect();}
    }
    private static Screen.Track look(Screen.Track old)throws IOException,org.json.JSONException{
        org.json.JSONObject r=ask("status","-",1,"tags:aAlKd");
        org.json.JSONArray list=r.optJSONArray("playlist_loop");
        if(list==null||list.length()==0)return null;
        org.json.JSONObject item=list.getJSONObject(0);
        Screen.Track t=new Screen.Track();
        t.title=text(item,"title");t.artist=text(item,"artist");t.album=text(item,"album");t.image=text(item,"artwork_url");
        if(t.title.startsWith("http"))t.title="Music";
        t.seconds=(int)item.optDouble("duration",0);
        t.position=(long)(r.optDouble("time",0)*1000);t.at=SystemClock.elapsedRealtime();
        if(old!=null&&old.image.equals(t.image))t.art=old.art;
        else if(t.image.startsWith("http://"+HOST+":")){
            try{
                byte[] b=get(t.image,null,4<<20);
                android.graphics.BitmapFactory.Options o=new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeByteArray(b,0,b.length,o);
                o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>1100)o.inSampleSize*=2;
                o.inJustDecodeBounds=false;t.art=android.graphics.BitmapFactory.decodeByteArray(b,0,b.length,o);
            }catch(IOException e){log("picture "+e);}
        }
        return t;
    }
    private static String text(org.json.JSONObject o,String key){return o.isNull(key)?"":o.optString(key,"").trim();}
    private long head(){return out==null?0:out.getPlaybackHeadPosition()&0xffffffffL;}

    private void control(){
        long wait=2000;
        while(on){
            try{
                Socket s=new Socket();
                synchronized(lock){link=s;}
                s.connect(new InetSocketAddress(HOST,PORT),5000);s.setTcpNoDelay(true);s.setSoTimeout(20000);
                synchronized(this){send=s.getOutputStream();}
                byte[] caps="Model=squeezelite,ModelName=Trio,AccuratePlayPoints=1,HasDigitalOut=1,Name=Trio,MaxSampleRate=48000,pcm".getBytes("US-ASCII");
                ByteBuffer hello=ByteBuffer.allocate(36+caps.length);
                hello.put((byte)12).put((byte)0).put(new byte[]{2,0x54,0x52,0x49,0x4f,1}).put(new byte[16]).putShort((short)0).putLong(0).put((byte)'e').put((byte)'n').put(caps);
                message("HELO",hello.array());log("connected");wait=2000;
                synchronized(lock){shared=-1;tellAt=SystemClock.elapsedRealtime()+2500;}
                DataInputStream in=new DataInputStream(new BufferedInputStream(s.getInputStream()));
                while(on){
                    int n=in.readUnsignedShort();
                    if(n<4)throw new IOException("bad message");
                    byte[] m=new byte[n];in.readFully(m);
                    handle(new String(m,0,4,"US-ASCII"),ByteBuffer.wrap(m,4,n-4).slice());
                }
            }catch(IOException e){if(on)log("link "+e);}
            catch(RuntimeException e){if(on)log("link "+e);}
            synchronized(this){send=null;}
            synchronized(lock){shut(link);drop();lock.notifyAll();}
            if(on)SystemClock.sleep(wait);
            wait=Math.min(60000,wait*2);
        }
    }
    private void handle(String op,ByteBuffer b){
        if("audg".equals(op)&&b.remaining()>=18){louder(b.getInt(10));return;}
        if("cont".equals(op)){synchronized(lock){go=true;lock.notifyAll();}return;}
        if("codc".equals(op)&&b.remaining()>=5){synchronized(lock){Song s=songs.peekLast();if(s!=null&&!s.begun)format(s,b,0);}return;}
        if(!"strm".equals(op)||b.remaining()<24)return;
        char what=(char)b.get(0);
        if(what=='t'){status("STMt",b.getInt(14));return;}
        if(what=='q'||what=='f'){synchronized(lock){drop();lock.notifyAll();}status("STMf",0);return;}
        if(what=='p'){
            if(b.getInt(14)!=0)return;
            synchronized(lock){running=false;if(out!=null)out.pause();}
            log("paused");status("STMp",0);return;
        }
        if(what=='u'){synchronized(lock){running=true;lock.notifyAll();}status("STMr",0);return;}
        if(what!='s')return;
        final Song s=new Song();
        char auto=(char)b.get(1);final boolean hold=auto=='2'||auto=='3';s.auto=auto=='1'||auto=='3';
        s.threshold=Math.max(65536,(b.get(7)&255)*1024);format(s,b,2);
        final int port=b.getShort(18)&0xffff;
        final byte[] request=new byte[b.remaining()-24];b.position(24);b.get(request);
        synchronized(lock){go=false;songs.add(s);}
        new Thread(new Runnable(){public void run(){fetch(s,port,request,hold);}},"TrioMusicIn").start();
    }
    /** Reads p, sample size, sample rate, channels, byte order. Only 16-bit little-endian is requested. */
    private static void format(Song s,ByteBuffer b,int at){
        if(b.get(at)!='p')return;
        if(b.get(at+2)=='4')s.rate=48000;else if(b.get(at+2)=='3')s.rate=44100;
        if(b.get(at+3)=='1')s.channels=1;else if(b.get(at+3)=='2')s.channels=2;
    }
    private boolean wanted(Song s){return on&&songs.contains(s);}
    private void fetch(Song s,int port,byte[] request,boolean hold){
        Socket c=new Socket();
        try{
            synchronized(lock){if(!wanted(s))return;s.socket=c;}
            c.connect(new InetSocketAddress(HOST,port),5000);c.setSoTimeout(30000);
            c.getOutputStream().write(request);
            InputStream in=new BufferedInputStream(c.getInputStream(),32768);
            ByteArrayOutputStream top=new ByteArrayOutputStream();int tail=0;
            while(tail!=0x0d0a0d0a){int v=in.read();if(v<0||top.size()>16384)throw new IOException("no stream");top.write(v);tail=tail<<8|v;}
            status("STMc",0);message("RESP",top.toByteArray());
            if(hold)synchronized(lock){for(int i=0;i<50&&wanted(s)&&!go;i++)lock.wait(100);}
            while(true){
                byte[] piece=new byte[PIECE];int got=0;
                while(got<PIECE){int n=in.read(piece,got,PIECE-got);if(n<0)break;got+=n;}
                boolean end=got<PIECE,ready=false;
                got-=got%(s.channels*2);
                synchronized(lock){
                    if(!wanted(s))return;
                    if(got>0){if(got<PIECE)piece=java.util.Arrays.copyOf(piece,got);s.data.add(piece);s.size+=got;s.received+=got;}
                    if(!s.ready&&(end||s.received>=s.threshold)){
                        s.ready=true;
                        if(s.auto)running=true;else ready=true;
                    }
                    if(end)s.ended=true;
                    lock.notifyAll();
                }
                if(ready)status("STMl",0);
                if(end){status("STMd",0);return;}
                synchronized(lock){while(wanted(s)&&s.size>LIMIT)lock.wait(500);if(!wanted(s))return;}
            }
        }catch(IOException e){
            synchronized(lock){if(!wanted(s))return;s.ended=s.ready=true;lock.notifyAll();}
            log("stream "+e);status("STMd",0);
        }catch(InterruptedException ignored){}
        finally{shut(c);}
    }
    private void speaker(){
        try{
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            while(on)step();
        }catch(InterruptedException ignored){}
        catch(RuntimeException e){log("speaker "+e);}
        finally{synchronized(lock){if(out!=null){out.release();out=null;}}}
    }
    private void step()throws InterruptedException{
        byte[] piece=null;AudioTrack to=null;boolean began=false,finished=false;Song s;
        synchronized(lock){
            s=songs.peek();
            if(s==null||!running||held||!s.ready){lock.wait(200);return;}
            // What was left in the speaker when it was silenced comes first.
            if(out!=null&&!rebuild&&head()<written)awake(out);
            if(!s.data.isEmpty()){
                if(!s.begun){
                    if(rebuild||out==null||outRate!=s.rate||outChannels!=s.channels){if(!prepare(s))return;}
                    s.begun=began=true;s.startFrame=written;playing=s;
                }
                piece=s.data.poll();s.size-=piece.length;lock.notifyAll();to=out;
            }else if(s.ended){
                // Another song queued: run straight on. Otherwise let the speaker finish first.
                if(songs.size()>1||head()>=written||rebuild){songs.poll();finished=songs.isEmpty();if(finished){playing=null;running=false;if(out!=null)out.pause();}lock.notifyAll();}
                else{lock.wait(30);return;}
            }else{lock.wait(50);return;}
        }
        if(began){log("song started, "+s.rate+" Hz");status("STMs",0);}
        if(finished){log("queue finished");status("STMu",0);}
        if(piece!=null)push(to,piece,s.channels*2);
    }
    private static void awake(AudioTrack t){if(t.getPlayState()!=AudioTrack.PLAYSTATE_PLAYING)t.play();}
    /** Writes only what fits, so a paused speaker can never block this thread. */
    private void push(AudioTrack to,byte[] piece,int frame)throws InterruptedException{
        for(int at=0;at<piece.length;){
            synchronized(lock){
                if(!on||rebuild||to!=out)return;
                if(!running||held){lock.wait(15);continue;}
                // Before looking for space: a speaker silenced while full never gets any.
                awake(to);
                long space=(room-(written-head()))*frame;
                if(space<=0){lock.wait(15);continue;}
                int n=to.write(piece,at,(int)Math.min(space,piece.length-at));
                if(n<0){log("write "+n);rebuild=true;return;}
                at+=n;written+=n/frame;
                if(n==0)lock.wait(10);
            }
        }
    }
    /** Opens the speaker for this format, letting the previous format finish. Lock held. */
    private boolean prepare(Song s)throws InterruptedException{
        if(out!=null){
            if(!rebuild&&head()<written){lock.wait(30);return false;}
            out.release();out=null;
        }
        int shape=s.channels==1?AudioFormat.CHANNEL_OUT_MONO:AudioFormat.CHANNEL_OUT_STEREO;
        int min=AudioTrack.getMinBufferSize(s.rate,shape,AudioFormat.ENCODING_PCM_16BIT);
        int frame=s.channels*2,bytes=Math.max(min,s.rate*2/5*frame);bytes-=bytes%frame;room=bytes/frame;
        try{
            out=new AudioTrack(AudioManager.STREAM_MUSIC,s.rate,shape,AudioFormat.ENCODING_PCM_16BIT,bytes,AudioTrack.MODE_STREAM);
        }catch(IllegalArgumentException e){log("speaker "+e);lock.wait(1000);return false;}
        outRate=s.rate;outChannels=s.channels;written=0;rebuild=false;volume();
        return true;
    }
}
