package local.trio;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.*;
import android.os.*;
import java.io.IOException;
import java.net.NetworkInterface;
import java.net.InetAddress;

public final class Listener extends Service implements VoiceCall.Audio, Ears.Source {
    private int wakes;
    private volatile boolean running;
    private Thread worker;
    private AudioManager manager;
    private AudioRecord recorder;
    private AudioTrack player;
    private Sounds sounds;
    private Music music;
    private Link link;
    private Alarm alarm;
    private final short[] buffer=new short[960];
    private int ratio;
    private PowerManager.WakeLock lock;
    /** Signal-shape numbers for one report: rms, offset, clipping, lag-1 correlation and zero crossings. */
    private long sSum,sSq,sLag; private int sN,sClip,sZero,sPeak; private short sPrev;
    private void measure(short[] x){
        for(short v:x){
            sSum+=v;sSq+=(long)v*v;sLag+=(long)v*sPrev;sN++;
            if(v>=32700||v<=-32700)sClip++;
            if((v<0)!=(sPrev<0))sZero++;
            sPeak=Math.max(sPeak,Math.abs((int)v));sPrev=v;
        }
    }
    private String shape(){
        if(sN==0)return "none";
        String r="peak="+sPeak+" rms="+(int)Math.sqrt((double)sSq/sN)+" offset="+(sSum/sN)+" clipped="+(sClip*1000L/sN)
            +"/1000 smooth="+(sSq==0?0:sLag*100/sSq)+"% crossings="+(sZero*16000L/sN)+"/s";
        sSum=sSq=sLag=0;sN=sClip=sZero=sPeak=0;return r;
    }
    /** Status, levels and scores only. Never audio or words. */
    private static void log(String m){android.util.Log.i("TrioLocal",m);}
    /** Whether this app was the screen last chosen. Poly's own screen takes over after an app update or a restart. */
    static void keepOpen(Context c,boolean on){
        SharedPreferences p=c.getSharedPreferences("setup",MODE_PRIVATE);
        if(p.getBoolean("front",true)!=on)p.edit().putBoolean("front",on).commit();
    }
    private void reopen(){
        final Handler main=new Handler(Looper.getMainLooper());
        for(int after:new int[]{4000,12000,30000})main.postDelayed(new Runnable(){public void run(){
            if(MainActivity.shown||manager.getMode()!=AudioManager.MODE_NORMAL||!getSharedPreferences("setup",MODE_PRIVATE).getBoolean("front",true))return;
            log("reopening the app screen");
            startActivity(new Intent(Listener.this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }},after);
    }
    public IBinder onBind(Intent i){return null;}
    public int onStartCommand(Intent intent,int flags,int startId){
        manager=(AudioManager)getSystemService(AUDIO_SERVICE);
        // Before anything else: after a restart Android opens the app first, so it is already listening when this arrives.
        if(intent!=null&&intent.getBooleanExtra("restarted",false))reopen();
        if(worker!=null)return START_STICKY;
        PendingIntent show=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class),0);
        startForeground(11,new Notification.Builder(this).setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Trio Local").setContentText("Listening for Okay Nabu").setOngoing(true).setContentIntent(show).build());
        lock=((PowerManager)getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"TrioLocal:Voice");
        lock.acquire();
        running=true;
        worker=new Thread(new Runnable(){public void run(){
            // Always listening: whatever goes wrong, tidy up and try again.
            while(running){
                try{listen();}
                catch(IOException e){trouble(e.getMessage(),e);}
                catch(RuntimeException e){trouble("Audio unavailable. Trying again",e);}
                catch(LinkageError e){trouble("Voice library unavailable",e);running=false;}
                finally{
                    releasePlayer();deaf();forget();end();
                    if(sounds!=null)sounds.stop();
                    if(link!=null){link.close();link=null;}
                    if(alarm!=null){alarm.close();alarm=null;}
                    if(music!=null){music.close();music=null;}
                    Screen.phase=Screen.IDLE;
                }
                if(running)SystemClock.sleep(5000);
            }
            if(lock.isHeld())lock.release();
        }},"TrioVoice");
        worker.start();
        return START_STICKY;
    }
    private void trouble(String shown,Throwable why){if(running){Screen.problem=shown;log("trouble: "+why);}}
    /** Back to the clock or the song. The answer stays up long enough to read. */
    private void rest(){
        int words=Screen.reply.length();
        Screen.until=words==0&&Screen.heard.isEmpty()?0:SystemClock.elapsedRealtime()+Math.min(15000,5000+words*30);
        Screen.phase=Screen.IDLE;
    }
    public void heard(String words){Screen.reply="";Screen.heard=words;}
    public void reply(String words){Screen.reply=words;}
    public void onDestroy(){running=false;super.onDestroy();}
    public boolean enabled(){return running;}
    private void open() throws IOException {
        // This Trio's Android mute flag stays true even when Poly reports mute off. Log it, don't trust it.
        log("open mic, androidMuteFlag="+manager.isMicrophoneMute());
        for(int source:new int[]{MediaRecorder.AudioSource.VOICE_RECOGNITION,MediaRecorder.AudioSource.MIC}){
            for(int rate:new int[]{16000,48000}){
                int min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
                if(min<=0)continue;
                try{
                    recorder=new AudioRecord(source,rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,rate*4));
                    if(recorder.getState()==AudioRecord.STATE_INITIALIZED){
                        recorder.startRecording();
                        if(recorder.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING){ratio=rate/16000;
                            log("recording "+(source==MediaRecorder.AudioSource.MIC?"mic":"speech")+" at "+rate);
                            return;}
                    }
                    log("source "+source+" rate "+rate+" not usable");
                }catch(IllegalArgumentException e){log("source "+source+" rate "+rate+" "+e);}catch(IllegalStateException e){log("source "+source+" rate "+rate+" "+e);}
                end();
            }
        }
        throw new IOException("Microphone unavailable or in use");
    }
    public void read(short[] samples)throws IOException{
        int got=0,total=samples.length*ratio;
        while(running&&got<total){
            int count=recorder.read(buffer,got,total-got);
            if(count<=0)throw new IOException("Microphone stopped");
            got+=count;
        }
        if(!running)throw new IOException("Stopped");
        int peak=0;
        for(int i=0,p=0;i<samples.length;i++){
            int sum=0;
            for(int j=0;j<ratio;j++)sum+=buffer[p++];
            samples[i]=(short)(sum/ratio);
            peak=Math.max(peak,Math.abs((int)samples[i]));
        }
        Screen.level=Math.max(Screen.level*9/10,peak);
    }
    public void end(){
        if(recorder!=null){
            try{recorder.stop();}catch(IllegalStateException ignored){}
            recorder.release();recorder=null;
        }
        java.util.Arrays.fill(buffer,(short)0);
        Screen.level=0;
    }
    public void begin()throws IOException{if(recorder==null)open();Screen.phase=Screen.LISTENING;}
    public void play(short[] pcm,int count)throws IOException{
        if(player==null){
            sounds.stop();
            int size=AudioTrack.getMinBufferSize(16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(size<=0)throw new IOException("Speaker unavailable");
            player=new AudioTrack(AudioManager.STREAM_MUSIC,16000,AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,Math.max(size,4096),AudioTrack.MODE_STREAM);
            player.play();Screen.phase=Screen.SPEAKING;
        }
        int offset=0;
        while(running&&offset<count){
            int n=player.write(pcm,offset,count-offset);
            if(n<=0)throw new IOException("Speaker stopped");
            offset+=n;written+=n;
        }
    }
    public void thinking(){Screen.phase=Screen.THINKING;sounds.play(Sounds.THINK,-1);}
    private int written;
    private void releasePlayer(){
        if(player!=null){
            // Let the last words finish, unless someone is talking over them.
            for(int i=0;i<60&&running&&!interrupted()&&player.getPlaybackHeadPosition()<written;i++)SystemClock.sleep(10);
            written=0;
            try{
                if(interrupted()){player.pause();player.flush();}
                else player.stop();
            }catch(IllegalStateException ignored){}
            player.release();player=null;
        }
    }
    private Detector detector;
    private volatile Ears ears;
    public void listened(){if(ears==null&&recorder!=null){ears=new Ears(this,this);ears.start();}}
    public boolean interrupted(){Ears e=ears;return e!=null&&e.heard;}
    /** Takes the mic back. The detector carries on with no gap, unless it has fired and has to start afresh. */
    private Ears deaf(){
        Ears e=ears;
        if(e==null)return null;
        forget();
        detector=e.finish();ears=null;
        if(e.error!=null){log("ears: "+e.error);end();}
        return e;
    }
    private void forget(){nearest[0]=nearest[1]=0;if(detector!=null){detector.close();detector=null;}}
    private void woken(Detector d){
        music.hold(Music.VOICE,true);link.hush();
        Screen.heard=Screen.reply="";Screen.phase=Screen.LISTENING;
        // The Trio cancels this from its own mic (level 10 against 150 for speech), so talking over it is fine.
        sounds.play(Sounds.WAKE);wakes++;
        log("WAKE "+wakes+" "+d.reason+" "+d.peak*100/1275+"% check="+(int)((d.reason.equals("okay")?d.okayPeak:d.checkPeak)*100)+"%");
    }
    /** Outside debug mode only a near miss is worth a line: a new best score of at least half. */
    private final int[] nearest=new int[2];
    private int near(int which){return Math.max(nearest[which],637);}
    private void listen()throws IOException{
        while(running&&NetworkInterface.getByInetAddress(InetAddress.getByName(Config.TRIO))==null){
            Screen.problem="Waiting for the network";SystemClock.sleep(2000);
        }
        sounds=new Sounds(this);
        Look.load(this);
        music=new Music(this);music.start();
        link=new Link(this,music,new Sounds(this),Music.HOST,Link.PORT);link.start();
        alarm=new Alarm(this,music);alarm.start();
        short[] frame=new short[320];
        int frames=0;
        Detector probe=new Detector(this);
        log("wake check takes "+probe.time()+" ms");
        probe.close();
        while(running){
            try{
                if(recorder==null)open();
                if(detector==null)detector=new Detector(this);
                Screen.problem="";
                while(running){
                    read(frame);
                    boolean wake=detector.accept(frame,0)||detector.accept(frame,160);
                    measure(frame);
                    if(++frames>=100){String shape=shape();boolean near=detector.peak>near(0)||detector.heyPeak>near(1);if(near||Look.debug())log(shape+" score="+detector.peak*100/1275+"% hey="+detector.heyPeak*100/1275+"% check="+(int)(detector.checkPeak*100)+"/"+(int)(detector.okayPeak*100)+"%"+(music.active()?" with music":""));if(near){nearest[0]=detector.peak;nearest[1]=detector.heyPeak;}frames=0;}
                    if(wake)break;
                }
            }catch(IOException e){
                if(!running)return;
                trouble(e.getMessage()+". Trying again",e);
                forget();end();SystemClock.sleep(3000);
                continue;
            }finally{java.util.Arrays.fill(frame,(short)0);}
            if(!running)return;
            // While it rings, the wake phrase alone means "stop".
            if(Alarm.silence()){log("WAKE stops the alarm");forget();continue;}
            woken(detector);
            forget();
            respond();
        }
    }
    /** The mic stays open throughout, so words said straight after the wake phrase are kept. */
    private void respond(){
        boolean clean=false,gaveUp=false;
        try{
            boolean more=false;
            for(int turn=1;turn<=8&&running;turn++){
                VoiceCall call=new VoiceCall(this);
                call.answering=more;
                call.run();
                more=call.question;
                releasePlayer();
                Ears e=deaf();
                boolean again=e!=null&&e.heard;
                log("voice turn "+turn+" finished, question="+more+" interrupted="+again+" levels="+call.levels);
                if(!running)break;
                if(again){woken(e.detector);more=false;turn=0;continue;}
                if(!call.replied){gaveUp=true;sounds.play(Sounds.NONE);break;}
                if(!more)break;
                // Close the mic for the chime, so it cannot be mistaken for an answer.
                forget();end();
                Screen.heard="";Screen.phase=Screen.LISTENING;
                sounds.play(Sounds.WAKE);SystemClock.sleep(Sounds.millis(Sounds.WAKE)+20);
                open();
            }
            clean=true;
        }catch(java.net.SocketException e){
            if(running){log("call: "+e);gaveUp=true;sounds.play(Sounds.NONE);Screen.heard="";Screen.reply="I can’t reach Home Assistant.";}
        }catch(IOException e){
            if(running){log("call: "+e);gaveUp=true;sounds.play(Sounds.NONE);Screen.heard="";Screen.reply=e.getMessage()+".";}
        }finally{
            releasePlayer();deaf();
            if(!clean){forget();end();}
            if(!running)sounds.stop();
            // The volume goes back to the music's, so let the last sound out first. The mic keeps its own queue meanwhile.
            if(running)SystemClock.sleep(gaveUp?Sounds.millis(Sounds.NONE)+80:120);
            music.hold(Music.VOICE,false);rest();
        }
        if(!clean&&running)SystemClock.sleep(600);
    }
}
