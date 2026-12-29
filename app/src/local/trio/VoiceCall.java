package local.trio;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.Random;
import java.util.UUID;
import android.os.SystemClock;

/** One short, direct SIP dialog with the installed Trio Local component. No discovery or redirects. */
final class VoiceCall {
    interface Audio {
        boolean enabled();
        void begin() throws IOException;
        void read(short[] samples) throws IOException;
        /** The command is over. From here the mic is only used to hear the wake phrase again. */
        void listened();
        /** The wake phrase was said again: drop this call. */
        boolean interrupted();
        void thinking();
        /** The words Home Assistant understood, and its answer. Only for the screen. */
        void heard(String words);
        void reply(String words);
        void play(short[] samples,int n) throws IOException;
    }
    private final String local,host,uri,from,id=UUID.randomUUID().toString();
    private final Audio audio;
    /** Set before run when this call continues a question. Ends early if nobody answers. */
    boolean answering;
    /** Set after run when Home Assistant ended its reply with a question. */
    boolean question;
    /** Set once a spoken reply starts. */
    boolean replied;
    /** Same rules as speech.py in the Home Assistant component, so both sides stop together. */
    private int ticks,spoken,quiet,top;
    private boolean finished(short[] x){
        for(int at=0;at<x.length;at+=160){
            ticks++;
            if(!answering&&ticks<=40)continue;
            int level=0;for(int i=at;i<at+160;i++)level+=Math.abs((int)x[i]);
            level/=160;top=Math.max(top,level);
            if(level>Math.max(150,top*8/100)){spoken++;quiet=0;}else quiet++;
            if(quiet>=(spoken>=25?70:150)){if(spoken>=10)return true;spoken=0;}
            if(spoken<10&&ticks>=500)return true;
        }
        return false;
    }
    /** Loudness of each tenth of a second sent, 0 quiet to 9 loud. For the log. Never audio. */
    final StringBuilder levels=new StringBuilder();
    private int levelSum,levelFrames;
    private void measure(short[] x){
        long sum=0;for(short v:x)sum+=Math.abs((int)v);
        levelSum+=(int)(sum/x.length);
        if(++levelFrames<5)return;
        int mean=levelSum/5,digit=0;
        for(int step=20;digit<9&&mean>=step;step*=2)digit++;
        levels.append(digit);levelSum=levelFrames=0;
    }
    private String to;
    private DatagramChannel sip,rtp;
    private final ByteBuffer signal=ByteBuffer.allocate(4096);
    VoiceCall(Audio a) {
        audio=a;
        local=Config.TRIO;
        host=Config.HOME_ASSISTANT;
        uri="sip:homeassistant@"+host+":15060";
        from="<sip:trio8800@"+host+">;tag="+id.substring(0,12);
        to="<"+uri+">";
    }
    private DatagramChannel open(int port) throws IOException {
        DatagramChannel ch=DatagramChannel.open();
        try {
            ch.socket().bind(new InetSocketAddress(local,0));
            ch.connect(new InetSocketAddress(host,port));
            ch.configureBlocking(false);
            return ch;
        } catch(IOException e){ ch.close(); throw e; }
    }
    private void send(String s) throws IOException {
        sip.write(ByteBuffer.wrap(s.getBytes("US-ASCII")));
    }
    private void request(String method,String body) throws IOException {
        String address=local+":"+sip.socket().getLocalPort();
        send(method+" "+uri+" SIP/2.0\r\nVia: SIP/2.0/UDP "+address+
             ";branch=z9hG4bK"+id+method+";rport\r\nMax-Forwards: 1\r\nFrom: "+from+
             "\r\nTo: "+to+"\r\nCall-ID: "+id+"\r\nCSeq: "+(method.equals("BYE")?2:1)+" "+method+
             "\r\nContact: <sip:trio8800@"+address+">\r\n"+
             (body.isEmpty()?"":"Content-Type: application/sdp\r\n")+
             "Content-Length: "+body.length()+"\r\n\r\n"+body);
    }
    static String field(String msg,String key) {
        for(String line:msg.split("\r\n")){
            if(line.isEmpty())break;
            if(line.startsWith(key+": "))return line.substring(key.length()+2);
        }
        return "";
    }
    private String receive() throws IOException {
        signal.clear();
        int n=sip.read(signal);
        if(n<=0||n>=signal.capacity())return "";
        String s=new String(signal.array(),0,n,"UTF-8");
        return id.equals(field(s,"Call-ID"))?s:"";
    }
    private void connect() throws IOException {
        String body="v=0\r\no=trio8800 1 1 IN IP4 "+local+"\r\ns=Trio Local\r\nc=IN IP4 "+local+
            "\r\nt=0 0\r\nm=audio "+rtp.socket().getLocalPort()+
            " RTP/AVP 121\r\na=rtpmap:121 opus/48000/2\r\na=ptime:20\r\na=sendrecv\r\n";
        long start=SystemClock.elapsedRealtime(),retry=0;
        while(audio.enabled()&&SystemClock.elapsedRealtime()-start<3500){
            long now=SystemClock.elapsedRealtime();
            if(now>=retry){request("INVITE",body);retry=now+700;}
            String s=receive();
            if(s.startsWith("SIP/2.0 200 ")&&field(s,"CSeq").equals("1 INVITE")
                &&field(s,"From").equals(from)&&field(s,"To").startsWith(to+";tag=")
                &&s.contains("\r\nc=IN IP4 "+host+"\r\n")&&s.contains("\r\nm=audio 15062 RTP/AVP 121\r\n")
                &&s.contains("\r\na=rtpmap:121 opus/48000/2\r\n")){
                to=field(s,"To");
                request("ACK","");
                return;
            }
            // Still putting down the call that was just interrupted. Ask again shortly.
            if(s.startsWith("SIP/2.0 486 ")){retry=now+150;continue;}
            if(s.matches("(?s)SIP/2.0 [3-6].*"))throw new IOException("Home Assistant declined");
            SystemClock.sleep(10);
        }
        throw new IOException("No answer from Home Assistant");
    }
    private boolean hangup() throws IOException {
        String msg=receive();
        if(msg.startsWith("SIP/2.0 200 ")&&field(msg,"CSeq").equals("1 INVITE"))request("ACK","");
        boolean words=msg.startsWith("MESSAGE ");
        if(!words&&!msg.startsWith("BYE ")||!from.equals(field(msg,"To"))||!to.equals(field(msg,"From")))return false;
        StringBuilder answer=new StringBuilder("SIP/2.0 200 OK\r\n");
        for(String name:new String[]{"Via","From","To","Call-ID","CSeq"})
            answer.append(name).append(": ").append(field(msg,name)).append("\r\n");
        send(answer+"Content-Length: 0\r\n\r\n");
        if(words){
            String kind=field(msg,"X-Trio-Text"),text=msg.substring(msg.indexOf("\r\n\r\n")+4).trim();
            if("heard".equals(kind))audio.heard(text);else if("reply".equals(kind))audio.reply(text);
            return false;
        }
        question="1".equals(field(msg,"X-Trio-Continue"));
        return true;
    }
    void run() throws IOException {
        long codec=Native.create();
        if(codec==0)throw new IOException("Voice codec unavailable");
        boolean accepted=false,remoteEnd=false;
        try{
            sip=open(15060);rtp=open(15062);
            connect();accepted=true;
            if(!audio.enabled())return;
            audio.begin();
            Random random=new Random();
            int seq=random.nextInt(),timestamp=random.nextInt(),ssrc=random.nextInt();
            ByteBuffer out=ByteBuffer.allocate(1287),in=ByteBuffer.allocate(1500);
            short[] mic=new short[320],reply=new short[1920];
            boolean done=false,talking=true,playing=false,first=true,heard=!answering;
            long start=SystemClock.elapsedRealtime(),last=start;
            while(audio.enabled()&&SystemClock.elapsedRealtime()-start<60000){
                if(hangup()){remoteEnd=true;return;}
                if(audio.interrupted())return;
                in.clear();
                int n=rtp.read(in);
                if(n>12&&in.get(0)==(byte)128&&(in.get(1)&127)==121){
                    int samples=Native.decode(codec,in.array(),12,n-12,reply);
                    if(samples>0){
                        if(talking){audio.listened();talking=false;}
                        playing=replied=true;last=SystemClock.elapsedRealtime();
                        audio.play(reply,samples);
                        continue;
                    }
                }
                long now=SystemClock.elapsedRealtime();
                if(playing){if(now-last>3000)return;SystemClock.sleep(4);continue;}
                if(talking&&(now-start>=10000||done)){
                    audio.listened();talking=false;java.util.Arrays.fill(mic,(short)0);
                    if(spoken>=10)audio.thinking();
                }
                if(talking){audio.read(mic);measure(mic);done=finished(mic);}else SystemClock.sleep(20);
                if(!audio.enabled())return;
                if(!heard){
                    for(short v:mic)if(v>1500||v<-1500){heard=true;break;}
                    if(!heard&&now-start>=6000)return;
                }
                int size=Native.encode(codec,mic,out.array());
                if(size<1)throw new IOException("Voice encoding failed");
                out.clear();out.put((byte)128).put((byte)(first?249:121)).putShort((short)seq++)
                    .putInt(timestamp).putInt(ssrc);
                timestamp+=960;first=false;
                out.position(0);out.limit(12+size);rtp.write(out);
            }
        } finally {
            Native.free(codec);
            if(accepted&&!remoteEnd)try{request("BYE","");}catch(IOException ignored){}
            if(sip!=null)sip.close();
            if(rtp!=null)rtp.close();
        }
    }
}
