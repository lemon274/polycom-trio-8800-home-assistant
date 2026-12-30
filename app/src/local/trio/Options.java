package local.trio;

import android.content.Context;
import android.graphics.*;
import android.os.Handler;
import android.view.*;
import java.io.IOException;

/** The Settings page. First a list of simple choices, then the sounds. Tapping a sound plays it and keeps it. */
final class Options extends View {
    private static final String[] TABS={"All","Wake","Thinking","Gave up","Alarm"};
    private static final float TABS_Y=92,LIST=122,ROW=56,LINES=66,LINE=42;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box=new RectF();
    private final Runnable poly;
    private Sounds sounds;
    private float u=1;
    private int tab,page,pressed=-1;
    private boolean sound;

    /** Poly's own settings screen opens with the runnable. */
    Options(Context c,Runnable poly){super(c);this.poly=poly;setVisibility(GONE);}
    boolean open(){return getVisibility()==VISIBLE;}
    void show(){
        try{if(sounds==null)sounds=new Sounds(getContext());}
        catch(IOException e){android.util.Log.i("TrioLocal","options: "+e);return;}
        tab=0;page=0;pressed=-1;sound=false;setVisibility(VISIBLE);invalidate();
    }
    void close(){quiet();setVisibility(GONE);}
    void show(int t){show();sound=true;selectTab(t);invalidate();}

    /** "Off" is only offered for one sound at a time, so nobody silences everything by accident. */
    private Sounds.Choice[] choices(){return tab-1==Sounds.ALARM?Sounds.ALARMS:Sounds.SETS;}
    private int rows(){return choices().length+(tab==0||tab-1==Sounds.ALARM?0:1);}
    private int perPage(){return Math.max(1,(int)((getHeight()/u-52-LIST)/ROW));}
    private int pages(){return (rows()+perPage()-1)/perPage();}
    private void selectTab(int t){
        quiet();tab=t;page=0;
        for(int i=0;i<rows();i++)if(on(i)){page=i/perPage();break;}
    }
    private String set(int row){return row<choices().length?choices()[row].id:Sounds.OFF;}
    private boolean on(int row){
        String s=set(row);
        if(tab>0)return s.equals(Sounds.chosen(tab-1));
        for(int i=0;i<Sounds.COUNT;i++)if(!s.equals(Sounds.chosen(i)))return false;
        return true;
    }
    private void style(float size,int color,boolean light){
        pen.setStyle(Paint.Style.FILL);pen.setTypeface(light?Face.LIGHT:Typeface.DEFAULT);pen.setTextSize(size*u);pen.setColor(color);
    }
    private void centre(Canvas c,String s,float x,float y){c.drawText(s,x-pen.measureText(s)/2,y,pen);}
    @Override protected void onDraw(Canvas c){
        u=getWidth()/360f;
        c.drawColor(Face.BG);
        style(26,Face.WHITE,true);centre(c,sound?"Sounds":"Settings",getWidth()/2f,48*u);
        float y=getHeight()-26*u;
        style(15,Face.SUB,false);c.drawText(sound?"Back":"Poly settings",32*u,y,pen);
        style(17,Look.accent(),false);c.drawText("Done",getWidth()-32*u-pen.measureText("Done"),y,pen);
        if(sound)sounds(c);else choices(c);
    }
    /** Every row is one choice. A tap moves it to the next. */
    private void choices(Canvas c){
        for(int i=0;i<=Look.ALL.length;i++){
            float y=(LINES+i*LINE)*u;
            if(i==pressed){box.set(16*u,y,getWidth()-16*u,y+LINE*u);style(1,0xff142a33,false);c.drawRoundRect(box,12*u,12*u,pen);}
            else if(i>0){style(1,0x18ffffff,false);c.drawRect(32*u,y,getWidth()-32*u,y+Math.max(1,u*.6f),pen);}
            Look.Choice x=i==0?null:Look.ALL[i-1];
            style(17,Face.WHITE,false);c.drawText(x==null?"Sounds":x.label,32*u,y+27*u,pen);
            String value=x!=null?x.name():name();
            style(16,x==Look.DEBUG&&Look.debug()?Face.AMBER:Look.accent(),false);c.drawText(value,getWidth()-32*u-pen.measureText(value),y+27*u,pen);
        }
    }
    private String name(){
        String s=Sounds.chosen(0);
        for(int i=1;i<Sounds.COUNT;i++)if(!s.equals(Sounds.chosen(i)))return "Mixed";
        return Character.toUpperCase(s.charAt(0))+s.substring(1);
    }
    private void sounds(Canvas c){
        float wide=(getWidth()-32*u)/TABS.length;
        for(int i=0;i<TABS.length;i++){
            float x=16*u+wide*i;
            if(i==tab){box.set(x+2*u,(TABS_Y-24)*u,x+wide-2*u,(TABS_Y+12)*u);style(1,0xff1b3a46,false);c.drawRoundRect(box,18*u,18*u,pen);}
            style(14,i==tab?Face.WHITE:Face.SUB,false);centre(c,TABS[i],x+wide/2,(TABS_Y-1)*u);
        }
        page=Math.min(page,pages()-1);
        if(pages()>1){
            style(17,Look.accent(),false);
            centre(c,"‹",130*u,getHeight()-26*u);
            centre(c,"›",230*u,getHeight()-26*u);
            style(15,Face.WHITE,false);
            centre(c,(page+1)+" / "+pages(),180*u,getHeight()-26*u);
        }
        int first=page*perPage();
        for(int i=first;i<Math.min(rows(),first+perPage());i++){
            float y=(LIST+(i-first)*ROW)*u;boolean on=on(i);
            if(on||i==pressed){box.set(16*u,y+2*u,getWidth()-16*u,y+(ROW-2)*u);style(1,on?0xff17353f:0xff142a33,false);c.drawRoundRect(box,12*u,12*u,pen);}
            boolean off=i>=choices().length;String name=set(i);
            style(19,on?Look.accent():Face.WHITE,false);c.drawText(Character.toUpperCase(name.charAt(0))+name.substring(1),32*u,y+25*u,pen);
            style(13,Face.SUB,false);c.drawText(off?"No sound":choices()[i].about,32*u,y+43*u,pen);
            if(on){
                float x=getWidth()-42*u,m=y+ROW/2*u;
                pen.setColor(Look.accent());pen.setStyle(Paint.Style.STROKE);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeWidth(3*u);
                c.drawLine(x-7*u,m,x-2*u,m+5*u,pen);c.drawLine(x-2*u,m+5*u,x+8*u,m-6*u,pen);
            }
        }
    }
    private int rowAt(float y){
        if(!sound){int i=(int)Math.floor((y/u-LINES)/LINE);return i>=0&&i<=Look.ALL.length&&y<getHeight()-52*u?i:-1;}
        int i=(int)Math.floor((y/u-LIST)/ROW);
        int row=page*perPage()+i;
        return i>=0&&i<perPage()&&row<rows()?row:-1;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        float x=e.getX(),y=e.getY();
        if(e.getAction()==MotionEvent.ACTION_DOWN)pressed=rowAt(y);
        else if(e.getAction()==MotionEvent.ACTION_CANCEL)pressed=-1;
        else if(e.getAction()==MotionEvent.ACTION_UP){
            int row=pressed;pressed=-1;
            if(y>getHeight()-52*u){
                if(sound&&pages()>1&&x>=100*u&&x<260*u){
                    quiet();page=(page+(x<180*u?-1:1)+pages())%pages();
                }else if(x>getWidth()/2f)close();
                else if(sound){quiet();sound=false;}
                else{close();poly.run();}
            }
            else if(!sound){
                if(row<0||row!=rowAt(y))return true;
                if(row==0){sound=true;selectTab(0);}
                else change(Look.ALL[row-1]);
            }
            else if(y>(TABS_Y-32)*u&&y<(TABS_Y+20)*u)selectTab(Math.max(0,Math.min(TABS.length-1,(int)((x-16*u)/((getWidth()-32*u)/TABS.length)))));
            else if(row>=0&&row==rowAt(y))pick(row);
        }
        invalidate();
        return true;
    }
    /** Shows a brightness on the real screen for a moment, right after choosing it. */
    float preview=-1;long previewUntil;
    private void change(Look.Choice x){
        x.next(getContext());
        if(x==Look.DEBUG)Link.debug();
        if(x==Look.VOICE){quiet();loud(play(Sounds.WAKE,150,1));}
        if(x==Look.DAY||x==Look.NIGHT){preview=x==Look.DAY?Look.day():Look.night();previewUntil=android.os.SystemClock.elapsedRealtime()+1500;}
    }
    private void pick(int row){
        quiet();
        try{
            for(int i=0;i<Sounds.COUNT;i++)if(tab==0||tab-1==i)Sounds.choose(getContext(),i,set(row));
        }catch(IOException e){android.util.Log.i("TrioLocal","options: "+e);return;}
        long at=150;
        if(tab!=2&&tab!=4)at=play(tab==0?Sounds.WAKE:tab-1,at,1);
        if(tab==0||tab==2)at=play(Sounds.THINK,at,tab==0?1:2);
        if(tab==0)at=play(Sounds.NONE,at,1);
        if(tab==4)at=play(Sounds.ALARM,at,1);
        loud(at);
    }
    private final Handler later=new Handler();
    /** Plays a sound after a delay in milliseconds. Returns the delay for the next one. */
    private long play(final int kind,long delay,final int times){
        later.postDelayed(new Runnable(){public void run(){sounds.play(kind,times-1);}},delay);
        return delay+Sounds.millis(kind)*times+350;
    }
    /** Samples play at the assistant's volume. The music waits for them. */
    private void loud(long until){
        final Music m=Music.current;if(m==null)return;
        m.hold(Music.TRY,true);
        later.postDelayed(new Runnable(){public void run(){m.hold(Music.TRY,false);}},until);
    }
    private void quiet(){
        later.removeCallbacksAndMessages(null);if(sounds!=null)sounds.stop();
        Music m=Music.current;if(m!=null)m.hold(Music.TRY,false);
    }
}
