package local.trio;

import android.graphics.*;

/** Small weather drawings, because the Trio's font has none. About 32 units wide around the middle. */
final class Sky {
    private static final int SUN=0xffffd166,CLOUD=0xffc9d8df,DROP=0xff7cc4ff;
    private static final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Takes Home Assistant's names for the weather. */
    static void draw(Canvas c,String sky,float x,float y,float u){
        pen.setStrokeCap(Paint.Cap.ROUND);
        if(sky.equals("sunny")||sky.equals("clear")){sun(c,x,y,u,1);return;}
        if(sky.equals("clear-night")){moon(c,x,y,u);return;}
        if(sky.equals("fog")){for(int i=-1;i<=1;i++)line(c,x-(13-Math.abs(i)*3)*u,y+i*8*u,x+(13-Math.abs(i)*3)*u,y+i*8*u,3*u,CLOUD);return;}
        if(sky.startsWith("windy")){line(c,x-14*u,y-7*u,x+8*u,y-7*u,3*u,CLOUD);line(c,x-9*u,y,x+14*u,y,3*u,CLOUD);line(c,x-14*u,y+7*u,x+4*u,y+7*u,3*u,CLOUD);return;}
        if(sky.equals("exceptional")){line(c,x,y-11*u,x,y+3*u,4*u,SUN);line(c,x,y+11*u,x,y+11*u,5*u,SUN);return;}
        if(sky.equals("partlycloudy"))sun(c,x+6*u,y-6*u,u,.7f);
        boolean flash=sky.startsWith("lightning"),rain=sky.contains("rain")||sky.equals("pouring"),snow=sky.startsWith("snowy")||sky.equals("hail");
        float up=flash||rain||snow?5*u:-1*u;
        cloud(c,x,y-up,u);
        if(rain||snow)for(int i=-1;i<=1;i++){
            float a=x+i*8*u,b=y+7*u;
            if(flash&&i==0)continue;
            if(snow&&(i!=0||!rain))line(c,a,b+3*u,a,b+3*u,4*u,0xffffffff);
            else line(c,a+1.5f*u,b,a-1.5f*u,b+(sky.equals("pouring")?9:6)*u,2.5f*u,DROP);
        }
        if(flash){Path p=new Path();p.moveTo(x+2*u,y+2*u);p.lineTo(x-5*u,y+10*u);p.lineTo(x-1*u,y+10*u);p.lineTo(x-3*u,y+17*u);p.lineTo(x+5*u,y+7*u);p.lineTo(x+1*u,y+7*u);p.close();fill(SUN);c.drawPath(p,pen);}
    }
    private static void fill(int color){pen.setStyle(Paint.Style.FILL);pen.setColor(color);}
    private static void line(Canvas c,float a,float b,float x,float y,float w,int color){
        // An empty line draws nothing on some versions.
        if(a==x&&b==y){fill(color);c.drawCircle(a,b,w/2,pen);return;}
        pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(w);pen.setColor(color);c.drawLine(a,b,x,y,pen);
    }
    private static void sun(Canvas c,float x,float y,float u,float k){
        fill(SUN);c.drawCircle(x,y,7*u*k,pen);
        for(int i=0;i<8;i++){float a=(float)Math.cos(i*Math.PI/4),b=(float)Math.sin(i*Math.PI/4);line(c,x+a*11*u*k,y+b*11*u*k,x+a*14*u*k,y+b*14*u*k,2.5f*u*k,SUN);}
    }
    private static void moon(Canvas c,float x,float y,float u){
        Path p=new Path();
        p.addArc(new RectF(x-12*u,y-12*u,x+12*u,y+12*u),-60,-240);
        p.arcTo(new RectF(x-5*u,y-13.5f*u,x+16*u,y+7.5f*u),130,-180+10,false);
        p.close();fill(0xffe8e3c8);c.drawPath(p,pen);
    }
    private static void cloud(Canvas c,float x,float y,float u){
        fill(CLOUD);
        c.drawCircle(x-7*u,y+2*u,6*u,pen);c.drawCircle(x+1*u,y-3*u,8.5f*u,pen);c.drawCircle(x+9*u,y+2.5f*u,5.5f*u,pen);
        c.drawRect(x-7*u,y,x+9*u,y+8*u,pen);
    }
}
