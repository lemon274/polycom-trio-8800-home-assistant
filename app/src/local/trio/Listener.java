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

public final class Listener extends Service implements VoiceCall.Audio {
    static final String START="listen", STOP="stop", CHECK="check";
    static volatile String status="Microphone off";
    static volatile boolean active;
    static volatile int level, peakScore, wakes;
    static volatile String input="";
    static volatile boolean gettingSignal;
    private int silence;
    private volatile boolean running;
    private Thread worker;
    private AudioManager manager;
    private AudioRecord recorder;
    private AudioTrack player;
    private Sounds sounds;
    private Music music;
    private final short[] buffer=new short[960];
    private int ratio;
    private PowerManager.WakeLock lock;
    static boolean wanted(Context c){return c.getSharedPreferences("setup",MODE_PRIVATE).getBoolean("listen",false);}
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
    private void want(boolean on){getSharedPreferences("setup",MODE_PRIVATE).edit().putBoolean("listen",on).commit();}
    public IBinder onBind(Intent i){return null;}
    public int onStartCommand(Intent intent,int flags,int startId){
        String action=intent==null?(wanted(this)?START:STOP):intent.getAction();
        if(STOP.equals(action)){
            if(intent!=null)want(false);
            running=false;
            if(worker==null)stopSelf();
            return START_NOT_STICKY;
        }
        if(worker!=null)return START_NOT_STICKY;
        final boolean check=CHECK.equals(action);
        if(!check&&!START.equals(action)){stopSelf();return START_NOT_STICKY;}
        if(!check)want(true);
        boolean restarted=intent!=null&&intent.getBooleanExtra("restarted",false);
        manager=(AudioManager)getSystemService(AUDIO_SERVICE);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,Listener.class).setAction(STOP),0);
        Notification notice=new Notification.Builder(this).setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(check?"Trio Local • Microphone test":"Trio Local • Okay Nabu")
            .setContentText("Tap to stop the microphone").setOngoing(true).setContentIntent(stop).build();
        startForeground(11,notice);
        lock=((PowerManager)getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"TrioLocal:Voice");
        lock.acquire();
        peakScore=0;gettingSignal=false;input="";silence=0;
        active=running=true;
        status=check?"Checking microphone…":"Starting…";
        worker=new Thread(new Runnable(){public void run(){
            String result="Microphone off";
            try{
                if(check)result=checkMic();
                else listen();
            }catch(IOException e){
                if(running)result=e instanceof java.net.SocketException?"Check the Ethernet connection":e.getMessage();
            }catch(RuntimeException e){if(running)result="Audio unavailable on this device";}
            catch(LinkageError e){result="Native audio library unavailable";}
            finally{
                end();releasePlayer();if(music!=null)music.close();
                final String message=running?result:"Microphone off";
                running=false;
                new Handler(Looper.getMainLooper()).post(new Runnable(){public void run(){
                    if(lock.isHeld())lock.release();
                    status=message;active=false;worker=null;
                    stopForeground(true);stopSelf();
                }});
            }
        }},"TrioVoice");
        worker.start();
        if(restarted)reopen();
        return check?START_NOT_STICKY:START_STICKY;
    }
    public void onDestroy(){running=false;super.onDestroy();}
    public boolean enabled(){return running;}
    private void open() throws IOException {
        // This phone's Android mute flag stays true even when Poly reports mute off. Log it, don't trust it.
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
                            input=(source==MediaRecorder.AudioSource.MIC?"Mic":"Speech")+" · "+(rate/1000)+" kHz";
                            silence=0;log("recording "+input);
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
        level=Math.max(level*9/10,peak);
        silence=peak>12?0:Math.min(150,silence+1);
        gettingSignal=silence<150&&level>12;
    }
    public void end(){
        if(recorder!=null){
            try{recorder.stop();}catch(IllegalStateException ignored){}
            recorder.release();recorder=null;
        }
        java.util.Arrays.fill(buffer,(short)0);
        level=0;
        if(running&&"Speak now".equals(status))status="Waiting for a reply…";
    }
    public void begin()throws IOException{if(recorder==null)open();status="Speak now";}
    public void play(short[] pcm,int count)throws IOException{
        if(player==null){
            sounds.stop();
            int size=AudioTrack.getMinBufferSize(16000,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(size<=0)throw new IOException("Speaker unavailable");
            player=new AudioTrack(AudioManager.STREAM_MUSIC,16000,AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,Math.max(size,4096),AudioTrack.MODE_STREAM);
            player.play();status="Home Assistant is speaking";
        }
        int offset=0;
        while(running&&offset<count){
            int n=player.write(pcm,offset,count-offset);
            if(n<=0)throw new IOException("Speaker stopped");
            offset+=n;written+=n;
        }
    }
    public void thinking(){status="Thinking…";sounds.play(sounds.think,true);}
    private int written;
    private void releasePlayer(){
        if(player!=null){
            // Let the last words finish so they are neither clipped nor heard by the reopened mic.
            for(int i=0;i<60&&running&&player.getPlaybackHeadPosition()<written;i++)SystemClock.sleep(10);
            written=0;
            try{player.stop();}catch(IllegalStateException ignored){}
            player.release();player=null;
        }
    }
    private String checkMic()throws IOException{
        open();
        short[] samples=new short[320];int max=0;
        for(int i=0;i<100&&running;i++){read(samples);max=Math.max(max,level);}
        log("mic test level="+max);
        return max>32?"Microphone signal detected":"No clear microphone signal";
    }
    private static final int LEVEL=15;
    private void listen()throws IOException{
        while(running&&NetworkInterface.getByInetAddress(InetAddress.getByName(Config.TRIO))==null){
            status="Waiting for Ethernet";SystemClock.sleep(2000);
        }
        sounds=new Sounds(this);
        music=new Music();music.start();
        // The phone starts at 5 of 100. The volume keys still work until the next restart.
        if(manager.getStreamVolume(AudioManager.STREAM_MUSIC)<LEVEL)manager.setStreamVolume(AudioManager.STREAM_MUSIC,LEVEL,0);
        log("volume "+manager.getStreamVolume(AudioManager.STREAM_MUSIC)+" of "+manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        short[] frame=new short[320];
        int frames=0;
        Detector probe=new Detector(this);
        log("wake check takes "+probe.time()+" ms");
        probe.close();
        while(running){
            Detector detector=new Detector(this);
            boolean woke=false;
            try{
                open();peakScore=0;status="Listening for Okay Nabu";
                while(running){
                    read(frame);
                    boolean busy=music.active();
                    boolean wake=detector.accept(frame,0)||detector.accept(frame,160);
                    peakScore=detector.peak*100/1275;
                    measure(frame);
                    if(++frames>=100){log(shape()+" score="+peakScore+"% hey="+detector.heyPeak*100/1275+"% check="+(int)(detector.checkPeak*100)+"%"+(busy?" with music":""));frames=0;}
                    if(wake){
                        music.hold(true);
                        // The phone cancels this from its own mic (level 10 against 150 for speech), so talking over it is fine.
                        sounds.play(sounds.wake,false);wakes++;log("WAKE "+wakes+" "+detector.reason+" "+peakScore+"% check="+(int)(detector.checkPeak*100)+"%");woke=true;break;}
                }
            }catch(IOException e){
                if(!running)return;
                status=e.getMessage()+". Retrying";log(status);
                end();SystemClock.sleep(3000);
                continue;
            }finally{if(!woke)end();detector.close();java.util.Arrays.fill(frame,(short)0);}
            if(!running)return;
            // The mic stays open while connecting, so words said straight after the wake phrase are kept.
            status="Connecting to Home Assistant…";
            try{
                boolean more=false;
                for(int turn=1;turn<=8&&running;turn++){
                    VoiceCall call=new VoiceCall(this);
                    call.answering=more;
                    call.run();
                    more=call.question;
                    log("voice turn "+turn+" finished, question="+more+" levels="+call.levels);
                    releasePlayer();
                    if(!running)break;
                    if(!call.replied){sounds.play(sounds.none,false);break;}
                    if(!more)break;
                    // The mic is still closed, so the chime cannot be mistaken for an answer.
                    sounds.play(sounds.wake,false);SystemClock.sleep(260);
                    open();status="Speak now";
                }
            }
            catch(java.net.SocketException e){
                if(running){log("call: "+e);sounds.play(sounds.none,false);status="Home Assistant connection lost";SystemClock.sleep(1800);}
            }catch(IOException e){
                if(running){log("call: "+e);sounds.play(sounds.none,false);status=e.getMessage();SystemClock.sleep(1800);}
            }finally{end();releasePlayer();if(!running)sounds.stop();music.hold(false);}
            if(running){status="Returning to standby…";SystemClock.sleep(600);}
        }
    }
}
