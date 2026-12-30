package local.trio;

import android.content.Context;
import android.view.*;

/** A page over the normal screen that fades in and out. */
abstract class Page extends View {
    static final int FADE_MS=200;
    private boolean open;
    Page(Context c){super(c);setVisibility(GONE);}
    final boolean open(){return open;}
    final void appear(){
        if(!open){if(getVisibility()!=VISIBLE)setAlpha(0);open=true;setVisibility(VISIBLE);animate().alpha(1).setDuration(FADE_MS);}
        invalidate();
    }
    void close(){
        if(!open)return;
        open=false;
        animate().alpha(0).setDuration(FADE_MS).withEndAction(new Runnable(){public void run(){if(!open)setVisibility(GONE);}});
    }
    /** While it fades out, touches already belong to what is behind it. */
    @Override public boolean dispatchTouchEvent(MotionEvent e){return open&&super.dispatchTouchEvent(e);}
}
