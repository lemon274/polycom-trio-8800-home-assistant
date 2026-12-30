package local.trio;

import android.content.Context;
import android.graphics.*;
import android.os.Handler;
import android.view.*;
import java.io.IOException;

/** The options page: which sounds to play. Tapping one plays it and keeps it. */
final class Options extends View {
    private static final String[] TABS={"All","Wake","Thinking","Gave up"};
    private static final float TABS_Y=92,LIST=122,ROW=56;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box=new RectF();
    private final Runnable poly;
    private Sounds sounds;
    private float u=1;
    private int tab,pressed=-1;

    /** Poly's own settings screen opens with the runnable. */
    Options(Context c,Runnable poly){super(c);this.poly=poly;setVisibility(GONE);}
    boolean open(){return getVisibility()==VISIBLE;}
    void show(){
        try{if(sounds==null)sounds=new Sounds(getContext());}
        catch(IOException e){android.util.Log.i("TrioLocal","options: "+e);return;}
        tab=0;pressed=-1;setVisibility(VISIBLE);
    }
    void close(){quiet();setVisibility(GONE);}
    void show(int t){show();tab=t;invalidate();}

    /** "Off" is only offered for one sound at a time, so nobody silences everything by accident. */
    private int rows(){return Sounds.SETS.length+(tab==0?0:1);}
    private static String set(int row){return row<Sounds.SETS.length?Sounds.SETS[row]:Sounds.OFF;}
    private boolean on(int row){
        String s=set(row);
        if(tab>0)return s.equals(Sounds.chosen(tab-1));
        for(int i=0;i<3;i++)if(!s.equals(Sounds.chosen(i)))return false;
        return true;
    }
    private void style(float size,int color,boolean light){
        pen.setStyle(Paint.Style.FILL);pen.setTypeface(light?Face.LIGHT:Typeface.DEFAULT);pen.setTextSize(size*u);pen.setColor(color);
    }
    private void centre(Canvas c,String s,float x,float y){c.drawText(s,x-pen.measureText(s)/2,y,pen);}
    @Override protected void onDraw(Canvas c){
        u=getWidth()/360f;
        c.drawColor(Face.BG);
        style(26,Face.WHITE,true);centre(c,"Sounds",getWidth()/2f,48*u);
        float wide=(getWidth()-32*u)/TABS.length;
        for(int i=0;i<TABS.length;i++){
            float x=16*u+wide*i;
            if(i==tab){box.set(x+2*u,(TABS_Y-24)*u,x+wide-2*u,(TABS_Y+12)*u);style(1,0xff1b3a46,false);c.drawRoundRect(box,18*u,18*u,pen);}
            style(15,i==tab?Face.WHITE:Face.SUB,false);centre(c,TABS[i],x+wide/2,(TABS_Y-1)*u);
        }
        for(int i=0;i<rows();i++){
            float y=(LIST+i*ROW)*u;boolean on=on(i);
            if(on||i==pressed){box.set(16*u,y+2*u,getWidth()-16*u,y+(ROW-2)*u);style(1,on?0xff17353f:0xff142a33,false);c.drawRoundRect(box,12*u,12*u,pen);}
            boolean off=i>=Sounds.SETS.length;String name=set(i);
            style(19,on?Face.MINT:Face.WHITE,false);c.drawText(Character.toUpperCase(name.charAt(0))+name.substring(1),32*u,y+25*u,pen);
            style(13,Face.SUB,false);c.drawText(off?"No sound":Sounds.ABOUT[i],32*u,y+43*u,pen);
            if(on){
                float x=getWidth()-42*u,m=y+ROW/2*u;
                pen.setColor(Face.MINT);pen.setStyle(Paint.Style.STROKE);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeWidth(3*u);
                c.drawLine(x-7*u,m,x-2*u,m+5*u,pen);c.drawLine(x-2*u,m+5*u,x+8*u,m-6*u,pen);
            }
        }
        float y=getHeight()-26*u;
        style(15,Face.SUB,false);c.drawText("Poly settings",32*u,y,pen);
        style(17,Face.MINT,false);c.drawText("Done",getWidth()-32*u-pen.measureText("Done"),y,pen);
    }
    private int rowAt(float y){int i=(int)Math.floor((y/u-LIST)/ROW);return i>=0&&i<rows()&&y<getHeight()-52*u?i:-1;}
    @Override public boolean onTouchEvent(MotionEvent e){
        float x=e.getX(),y=e.getY();
        if(e.getAction()==MotionEvent.ACTION_DOWN)pressed=rowAt(y);
        else if(e.getAction()==MotionEvent.ACTION_CANCEL)pressed=-1;
        else if(e.getAction()==MotionEvent.ACTION_UP){
            int row=pressed;pressed=-1;
            if(y>getHeight()-52*u){if(x>getWidth()/2f)close();else{close();poly.run();}}
            else if(y>(TABS_Y-32)*u&&y<(TABS_Y+20)*u)tab=Math.max(0,Math.min(TABS.length-1,(int)((x-16*u)/((getWidth()-32*u)/TABS.length))));
            else if(row>=0&&row==rowAt(y))pick(row);
        }
        invalidate();
        return true;
    }
    private void pick(int row){
        quiet();
        try{
            for(int i=0;i<3;i++)if(tab==0||tab-1==i)Sounds.choose(getContext(),i,set(row));
        }catch(IOException e){android.util.Log.i("TrioLocal","options: "+e);return;}
        long at=0;
        if(tab!=2)at=play(tab==0?Sounds.WAKE:tab-1,at,1);
        if(tab==0||tab==2)at=play(Sounds.THINK,at,tab==0?1:2);
        if(tab==0)play(Sounds.NONE,at,1);
    }
    private final Handler later=new Handler();
    /** Plays a sound after a delay in milliseconds. Returns the delay for the next one. */
    private long play(final int kind,long delay,final int times){
        later.postDelayed(new Runnable(){public void run(){sounds.play(kind,times-1);}},delay);
        return delay+Sounds.millis(kind)*times+350;
    }
    private void quiet(){later.removeCallbacksAndMessages(null);if(sounds!=null)sounds.stop();}
}
