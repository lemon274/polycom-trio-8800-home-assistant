package local.trio;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.text.*;
import android.view.View;
import java.text.SimpleDateFormat;
import java.util.*;

/** Draws the whole screen: a clock, or the song, or the conversation. */
final class Face extends View {
    private static final int BG=0xff0c1c24,WHITE=0xfff0faf9,MINT=0xff72ebc5,SUB=0xffadbfca,AMBER=0xffffc46b;
    private static final Typeface THIN=Typeface.create("sans-serif-thin",Typeface.NORMAL),LIGHT=Typeface.create("sans-serif-light",Typeface.NORMAL);
    private final TextPaint pen=new TextPaint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final RectF box=new RectF();
    private final SimpleDateFormat time,half,date;
    private float u; // one design unit: the screen is 360 wide
    private float smooth;
    private Bitmap art,glow;private BitmapShader shade;

    Face(Context c,TimeZone zone){
        super(c);
        boolean full=android.text.format.DateFormat.is24HourFormat(c);
        time=new SimpleDateFormat(full?"HH:mm":"h:mm",Locale.ENGLISH);
        half=new SimpleDateFormat(full?"":"a",Locale.ENGLISH);
        date=new SimpleDateFormat("EEEE d MMMM",Locale.ENGLISH);
        time.setTimeZone(zone);half.setTimeZone(zone);date.setTimeZone(zone);
    }
    static boolean talking(){return Screen.phase!=Screen.IDLE||SystemClock.elapsedRealtime()<Screen.until;}
    /** Changes whenever a redraw is needed. */
    String key(){
        if(Screen.phase!=Screen.IDLE)return "moving"+SystemClock.elapsedRealtime();
        String touch=pressed+"/"+(turned()?Screen.volume:-1);
        Screen.Track t=Screen.track;
        return touch+talking()+Screen.problem+Screen.heard.length()+"/"+Screen.reply.length()+time.format(new Date())
            +(t==null?"":System.identityHashCode(t)+"/"+place(t)/1000+t.playing);
    }
    private static long place(Screen.Track t){
        long ms=t.position+(t.playing?SystemClock.elapsedRealtime()-t.at:0);
        return t.seconds>0?Math.min(ms,t.seconds*1000L):ms;
    }
    private void style(Typeface face,float size,int color){pen.setShader(null);pen.setStyle(Paint.Style.FILL);pen.setTypeface(face);pen.setTextSize(size*u);pen.setColor(color);}
    private void centre(Canvas c,String s,float y){c.drawText(s,(getWidth()-pen.measureText(s))/2,y,pen);}
    private void line(Canvas c,String s,float y){centre(c,TextUtils.ellipsize(s,pen,getWidth()-48*u,TextUtils.TruncateAt.END).toString(),y);}
    /** Wrapped, centred text, shrunk until it fits. Returns its height. */
    private float block(Canvas c,String s,float top,float room,float big,float small,Typeface face,int color){
        StaticLayout l;float size=big;
        while(true){
            style(face,size,color);
            l=new StaticLayout(s,pen,(int)(getWidth()-56*u),Layout.Alignment.ALIGN_CENTER,1.12f,0,false);
            if(l.getHeight()<=room||size<=small)break;
            size-=2;
        }
        // Whole lines only.
        int last=l.getLineCount()-1;while(last>0&&l.getLineBottom(last)>room)last--;
        float tall=l.getLineBottom(last);
        c.save();c.clipRect(0,top,getWidth(),top+tall);c.translate(28*u,top);l.draw(c);c.restore();
        return tall;
    }
    @Override protected void onDraw(Canvas c){
        u=getWidth()/360f;
        Screen.Track t=Screen.track;
        backdrop(c,t);
        if(talking())conversation(c,t);
        else if(t!=null)song(c,t);
        else clock(c);
        foot(c);
    }
    private void backdrop(Canvas c,Screen.Track t){
        c.drawColor(BG);
        Bitmap now=t==null?null:t.art;
        if(now!=art){
            art=now;glow=null;shade=null;
            if(now!=null){
                // Shrinking to a few dots and stretching back is a cheap blur.
                glow=Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(now,48,48,true),4,6,true);
                for(int w=8;w<=64;w*=2)glow=Bitmap.createScaledBitmap(glow,w,w*3/2,true);
                shade=new BitmapShader(now,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            }
        }
        if(glow==null)return;
        pen.setShader(null);pen.setColor(0xffffffff);
        box.set(-getWidth()*.2f,-getHeight()*.1f,getWidth()*1.2f,getHeight()*1.1f);
        c.drawBitmap(glow,null,box,pen);
        c.drawColor(0xb80a151b);
    }
    private void clock(Canvas c){
        Date now=new Date();float middle=getHeight()*.44f;
        if(turned())small(c);
        style(THIN,118,WHITE);centre(c,time.format(now),middle);
        style(LIGHT,22,SUB);centre(c,date.format(now),middle+48*u);
    }
    private static boolean turned(){return SystemClock.elapsedRealtime()-Screen.volumeAt<2500;}
    /** The top line: the time, or the volume just after it changes. */
    private void small(Canvas c){
        if(turned()){
            style(LIGHT,20,WHITE);centre(c,"Volume "+Screen.volume,40*u);
            float left=110*u,right=getWidth()-110*u,y=54*u;
            pen.setStyle(Paint.Style.STROKE);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeWidth(4*u);
            pen.setColor(0x40ffffff);c.drawLine(left,y,right,y,pen);
            pen.setColor(MINT);c.drawLine(left,y,left+(right-left)*Screen.volume/100f,y,pen);
            return;
        }
        style(LIGHT,20,SUB);centre(c,time.format(new Date())+" "+half.format(new Date()).toLowerCase(Locale.ENGLISH),46*u);
    }
    private void song(Canvas c,Screen.Track t){
        small(c);
        float side=230*u,x=(getWidth()-side)/2,y=68*u;
        box.set(x,y,x+side,y+side);
        if(shade!=null){
            Matrix m=new Matrix();float k=side/Math.min(art.getWidth(),art.getHeight());
            m.setScale(k,k);m.postTranslate(x-(art.getWidth()*k-side)/2,y-(art.getHeight()*k-side)/2);
            shade.setLocalMatrix(m);
            pen.setStyle(Paint.Style.FILL);pen.setColor(0xffffffff);pen.setShader(shade);
            c.drawRoundRect(box,14*u,14*u,pen);pen.setShader(null);
        }else{
            pen.setShader(null);pen.setStyle(Paint.Style.FILL);pen.setColor(0xff16303b);c.drawRoundRect(box,14*u,14*u,pen);
            note(c,getWidth()/2f,y+side/2);
        }
        y+=side+14*u;
        y+=block(c,t.title,y,62*u,25,17,Typeface.DEFAULT,WHITE)+23*u;
        style(LIGHT,19,SUB);line(c,t.artist,y);
        y=getHeight()-172*u;
        float left=36*u,right=getWidth()-36*u;
        long at=place(t);
        pen.setStyle(Paint.Style.STROKE);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeWidth(4*u);
        if(t.seconds>0){
            pen.setColor(0x40ffffff);c.drawLine(left,y,right,y,pen);
            pen.setColor(MINT);c.drawLine(left,y,left+(right-left)*Math.min(1,at/(t.seconds*1000f)),y,pen);
        }
        style(Typeface.DEFAULT,13,SUB);
        c.drawText(minutes(at/1000),left,y+22*u,pen);
        if(t.seconds>0){String all=minutes(t.seconds);c.drawText(all,right-pen.measureText(all),y+22*u,pen);}
        if(!t.playing){style(Typeface.DEFAULT,13,MINT);centre(c,"Paused",y+22*u);}
        for(int i=0;i<ROW.length;i++)button(c,ROW[i],middle(i),getHeight()-ROW_UP*u,t.playing);
    }
    // Left to right, with the volume on the outside.
    private static final int[] ROW={Screen.SOFTER,Screen.BACK,Screen.PAUSE,Screen.NEXT,Screen.LOUDER};
    private static final float ROW_UP=102;
    private float middle(int i){return getWidth()/2f+(i-2)*66*u;}
    private int pressed=-1;
    void press(int button){pressed=button;invalidate();}
    /** The button under a finger, or -1. */
    int buttonAt(float x,float y){
        if(talking()||Screen.track==null||Screen.remote==null||Math.abs(y-(getHeight()-ROW_UP*u))>42*u)return -1;
        for(int i=0;i<ROW.length;i++)if(Math.abs(x-middle(i))<=33*u)return ROW[i];
        return -1;
    }
    private void button(Canvas c,int what,float x,float y,boolean playing){
        boolean big=what==Screen.PAUSE,down=what==pressed;
        pen.setShader(null);pen.setStyle(Paint.Style.FILL);
        if(big||down){pen.setColor(big?down?WHITE:MINT:0x40ffffff);c.drawCircle(x,y,(big?34:30)*u,pen);}
        pen.setColor(big?BG:WHITE);
        if(big&&playing){c.drawRect(x-11*u,y-13*u,x-4*u,y+13*u,pen);c.drawRect(x+4*u,y-13*u,x+11*u,y+13*u,pen);}
        else if(big)arrow(c,x-9*u,x+15*u,y,15*u);
        else if(what==Screen.NEXT){arrow(c,x-11*u,x+7*u,y,12*u);c.drawRect(x+8*u,y-12*u,x+12*u,y+12*u,pen);}
        else if(what==Screen.BACK){arrow(c,x+11*u,x-7*u,y,12*u);c.drawRect(x-12*u,y-12*u,x-8*u,y+12*u,pen);}
        else{
            c.drawRect(x-11*u,y-1.6f*u,x+11*u,y+1.6f*u,pen);
            if(what==Screen.LOUDER)c.drawRect(x-1.6f*u,y-11*u,x+1.6f*u,y+11*u,pen);
        }
    }
    private void arrow(Canvas c,float from,float to,float y,float half){
        Path p=new Path();p.moveTo(from,y-half);p.lineTo(to,y);p.lineTo(from,y+half);p.close();c.drawPath(p,pen);
    }
    /** The phone's font has no music symbol. */
    private void note(Canvas c,float x,float y){
        pen.setColor(0xff3d6470);
        for(int side=-1;side<=1;side+=2){box.set(x+(side*26-14)*u,y+22*u,x+(side*26+14)*u,y+44*u);c.drawOval(box,pen);c.drawRect(x+(side*26+8)*u,y-42*u,x+(side*26+14)*u,y+33*u,pen);}
        c.drawRect(x-18*u,y-46*u,x+40*u,y-30*u,pen);
    }
    private static String minutes(long s){return s/60+(s%60<10?":0":":")+s%60;}
    private void conversation(Canvas c,Screen.Track t){
        small(c);
        String heard=Screen.heard,reply=Screen.reply;int phase=Screen.phase;
        float top=86*u,bottom=getHeight()-(phase==Screen.IDLE?70:170)*u;
        // A question from the assistant stays up while it waits for the answer.
        if(!heard.isEmpty())top+=block(c,"\u201c"+heard+"\u201d",top,(bottom-top)*(reply.isEmpty()?1:.4f),reply.isEmpty()?32:22,16,LIGHT,reply.isEmpty()?WHITE:SUB)+26*u;
        if(!reply.isEmpty())block(c,reply,top,bottom-top,30,15,LIGHT,WHITE);
        else if(heard.isEmpty()&&phase!=Screen.IDLE){style(LIGHT,34,WHITE);centre(c,phase==Screen.LISTENING?"Listening":"Thinking",getHeight()*.4f);}
        if(phase!=Screen.IDLE)bars(c,phase,getHeight()-120*u);
    }
    private void bars(Canvas c,int phase,float y){
        long now=SystemClock.elapsedRealtime();
        smooth+=(Math.min(1,Screen.level/5500f)-smooth)*.35f;
        pen.setShader(null);pen.setStyle(Paint.Style.STROKE);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeWidth(6*u);
        for(int i=0;i<9;i++){
            float x=getWidth()/2f+(i-4)*15*u,wave=.5f+.5f*(float)Math.sin(now/(phase==Screen.THINKING?260.:150.)-i*.8);
            float tall=phase==Screen.LISTENING?3+30*smooth*(.35f+.65f*wave):phase==Screen.SPEAKING?5+15*wave:3+6*wave;
            pen.setColor(phase==Screen.THINKING?((int)(90+165*wave)<<24)|(MINT&0xffffff):MINT);
            c.drawLine(x,y-tall*u,x,y+tall*u,pen);
        }
    }
    private void foot(Canvas c){
        float y=getHeight()-26*u;
        String p=Screen.problem;
        if(!p.isEmpty()){style(Typeface.DEFAULT,15,AMBER);line(c,p,y-24*u);}
        else if(Screen.track==null&&!talking()){style(LIGHT,16,SUB);centre(c,"Say \u201cOkay Nabu\u201d",y-32*u);}
        if(!talking()){style(Typeface.DEFAULT,14,0x99adbfca);centre(c,"Phone",y);}
    }
    boolean phoneAt(float x,float y){return !talking()&&y>getHeight()-54*u&&Math.abs(x-getWidth()/2f)<70*u;}
}
