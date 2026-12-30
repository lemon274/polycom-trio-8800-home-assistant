package local.trio;

import android.content.Context;
import android.graphics.*;
import android.text.*;
import android.view.*;

/** The lights page: one button for every light and scene that Assist may use. */
final class Home extends View {
    private static final float TOP=68,TALL=92,GAP=10,SIDE=16,FOOT=56;
    private final TextPaint pen=new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box=new RectF();
    private float u=1,scroll,downY,downScroll;
    private boolean dragging;
    private String pressed="",flashed="",drawn="";
    private long flash;
    Home(Context c){super(c);setVisibility(GONE);}
    boolean open(){return getVisibility()==VISIBLE;}
    void show(){scroll=0;pressed="";setVisibility(VISIBLE);invalidate();}
    void close(){setVisibility(GONE);}
    /** Redraws when a light changed elsewhere. */
    void refresh(){
        StringBuilder b=new StringBuilder().append(Screen.linked).append(System.identityHashCode(Screen.buttons)).append(flash>android.os.SystemClock.elapsedRealtime());
        if(!b.toString().equals(drawn)){drawn=b.toString();invalidate();}
    }
    private void style(float size,int color,Typeface face){pen.setStyle(Paint.Style.FILL);pen.setTypeface(face);pen.setTextSize(size*u);pen.setColor(color);}
    private float wide(){return (getWidth()-(2*SIDE+GAP)*u)/2;}
    private void place(int i){
        float x=SIDE*u+(i%2)*(wide()+GAP*u),y=(TOP+i/2*(TALL+GAP))*u-scroll;
        box.set(x,y,x+wide(),y+TALL*u);
    }
    private float most(){return Math.max(0,((Screen.buttons.length+1)/2)*(TALL+GAP)*u-(getHeight()-(TOP+FOOT)*u));}
    @Override protected void onDraw(Canvas c){
        u=getWidth()/360f;
        c.drawColor(Face.BG);
        Screen.Button[] all=Screen.buttons;
        scroll=Math.max(0,Math.min(most(),scroll));
        c.save();c.clipRect(0,(TOP-6)*u,getWidth(),getHeight()-FOOT*u);
        boolean lit=flash>android.os.SystemClock.elapsedRealtime();
        for(int i=0;i<all.length;i++){
            place(i);
            if(box.bottom<0||box.top>getHeight())continue;
            Screen.Button b=all[i];boolean scene=b.id.startsWith("scene."),on=!b.off&&(scene?lit&&b.id.equals(flashed):b.on);
            style(1,on?Look.accent():b.id.equals(pressed)?0xff24505f:0xff17353f,Typeface.DEFAULT);
            c.drawRoundRect(box,14*u,14*u,pen);
            int main=on?Face.BG:b.off?0x80adbfca:Face.WHITE,small=on?0xb00c1c24:b.off?0x80adbfca:Face.SUB;
            float left=box.left+14*u,room=wide()-28*u;
            style(17,main,Typeface.DEFAULT);
            StaticLayout l=new StaticLayout(b.name,pen,(int)room,Layout.Alignment.ALIGN_NORMAL,1,0,false);
            // Two lines at most.
            String name=b.name;
            if(l.getLineCount()>2)name=b.name.substring(0,l.getLineStart(1))+TextUtils.ellipsize(b.name.substring(l.getLineStart(1)),pen,room,TextUtils.TruncateAt.END);
            l=new StaticLayout(name,pen,(int)room,Layout.Alignment.ALIGN_NORMAL,1,0,false);
            c.save();c.translate(left,box.top+11*u);l.draw(c);c.restore();
            style(13,small,Typeface.DEFAULT);
            String state=b.off?"Unavailable":scene?"Scene":b.on?"On":"Off";
            if(!b.room.isEmpty())state+=" · "+b.room;
            c.drawText(TextUtils.ellipsize(state,pen,room,TextUtils.TruncateAt.END).toString(),left,box.bottom-13*u,pen);
        }
        c.restore();
        style(26,Face.WHITE,Face.LIGHT);centre(c,"Lights",48*u);
        String none=!Screen.linked?"Not connected to Home Assistant":all.length==0?"No lights yet. In Home Assistant, expose them to Assist.":null;
        if(none!=null&&(all.length==0)){
            style(18,Face.SUB,Face.LIGHT);
            StaticLayout l=new StaticLayout(none,pen,(int)(getWidth()-64*u),Layout.Alignment.ALIGN_CENTER,1.15f,0,false);
            c.save();c.translate(32*u,getHeight()*.4f);l.draw(c);c.restore();
        }else if(none!=null){style(14,Face.AMBER,Typeface.DEFAULT);c.drawText("Not connected",32*u,getHeight()-26*u,pen);}
        if(most()>0&&all.length>0){
            float track=getHeight()-(TOP+FOOT)*u,part=track*track/(track+most()),y=TOP*u+(track-part)*scroll/most();
            style(1,0x40ffffff,Typeface.DEFAULT);box.set(getWidth()-7*u,y,getWidth()-4*u,y+part);c.drawRoundRect(box,2*u,2*u,pen);
        }
        style(17,Look.accent(),Typeface.DEFAULT);c.drawText("Done",getWidth()-32*u-pen.measureText("Done"),getHeight()-26*u,pen);
    }
    private void centre(Canvas c,String s,float y){c.drawText(s,(getWidth()-pen.measureText(s))/2,y,pen);}
    private Screen.Button at(float x,float y){
        if(y<TOP*u||y>getHeight()-FOOT*u)return null;
        Screen.Button[] all=Screen.buttons;
        for(int i=0;i<all.length;i++){place(i);if(box.contains(x,y))return all[i].off?null:all[i];}
        return null;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        float x=e.getX(),y=e.getY();
        switch(e.getAction()){
            case MotionEvent.ACTION_DOWN:
                downY=y;downScroll=scroll;dragging=false;Screen.Button b=at(x,y);pressed=b==null?"":b.id;break;
            case MotionEvent.ACTION_MOVE:
                if(Math.abs(y-downY)>12*u){dragging=true;pressed="";}
                if(dragging)scroll=downScroll+downY-y;
                break;
            case MotionEvent.ACTION_CANCEL:pressed="";break;
            case MotionEvent.ACTION_UP:
                String id=pressed;pressed="";
                if(dragging)break;
                if(y>getHeight()-FOOT*u){if(x>getWidth()/2f)close();break;}
                Screen.Button now=at(x,y);
                if(now==null||!now.id.equals(id)||!Screen.linked)break;
                // Shown at once. Home Assistant sends the real state right after.
                if(id.startsWith("scene.")){flashed=id;flash=android.os.SystemClock.elapsedRealtime()+600;}
                else now.on=!now.on;
                Link.tap(id);
        }
        invalidate();
        return true;
    }
}
