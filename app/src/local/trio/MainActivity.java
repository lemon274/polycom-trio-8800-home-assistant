package local.trio;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

public final class MainActivity extends Activity {
    private static final int BG=0xff0c1c24,WHITE=0xfff0faf9,MINT=0xff72ebc5,SUB=0xffadbfca;
    /** On screen right now. */
    static volatile boolean shown;
    private LinearLayout root;
    private TextView status,hint,detail;
    private Button toggle,check;
    private View wave;
    private int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    private TextView label(String text,int size,int color){
        TextView view=new TextView(this);
        view.setText(text);view.setTextSize(size);view.setTextColor(color);
        view.setGravity(Gravity.CENTER);view.setIncludeFontPadding(false);
        root.addView(view,-1,-2);return view;
    }
    private void gap(int n){root.addView(new View(this),1,dp(n));}
    private Button button(LinearLayout row,String title,int background,int text){
        Button b=new Button(this);
        b.setText(title);b.setTextColor(text);b.setTextSize(17);b.setAllCaps(false);
        GradientDrawable g=new GradientDrawable();g.setColor(background);g.setCornerRadius(dp(12));
        b.setBackground(g);row.addView(b,dp(203),dp(56));return b;
    }
    public void onCreate(Bundle state){
        super.onCreate(state);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);root.setGravity(Gravity.CENTER);
        setContentView(root);
        label("TRIO   /   LOCAL",14,MINT).setTypeface(Typeface.DEFAULT_BOLD);
        gap(6);
        wave=new View(this){
            final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
            final int[] bars={7,13,25,39,23,53,34,19,29,13,7};
            protected void onDraw(Canvas canvas){
                pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeWidth(dp(5));
                pen.setColor(Listener.active?MINT:0xff577581);
                float cy=getHeight()/2f;
                for(int i=0;i<bars.length;i++){
                    float x=getWidth()/2f+dp(10)*(i-5);
                    float distance=dp(bars[i])*(.34f+Math.min(1,Listener.level/5500f)*.19f);
                    canvas.drawLine(x,cy-distance,x,cy+distance,pen);
                }
            }
        };
        root.addView(wave,-1,dp(58));gap(14);
        status=label("",29,WHITE);gap(14);
        hint=label("",16,SUB);gap(10);detail=label("",14,MINT);gap(26);
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER);
        root.addView(row,-1,-2);
        toggle=button(row,"Start listening",MINT,BG);
        row.addView(new View(this),dp(14),1);
        check=button(row,"Test microphone",0xff223b47,WHITE);
        gap(26);
        TextView phone=label("Open Poly phone",15,MINT);
        phone.setPadding(dp(30),dp(9),dp(30),dp(9));
        phone.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            try{
                Intent launch=getPackageManager().getLaunchIntentForPackage("polycom.home.spipgui");
                if(launch==null){
                    Toast.makeText(MainActivity.this,"Phone screen unavailable",Toast.LENGTH_SHORT).show();
                    return;
                }
                Listener.keepOpen(MainActivity.this,false);
                startActivity(launch);
            }catch(RuntimeException e){
                Toast.makeText(MainActivity.this,"Phone screen unavailable",Toast.LENGTH_SHORT).show();
            }
        }});
        label("Wake detection stays here. Commands go to Home Assistant over the LAN.",13,SUB);
        toggle.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            command(Listener.active?Listener.STOP:Listener.START);
        }});
        check.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            command(Listener.CHECK);
        }});
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused&&!Listener.active&&getSharedPreferences("setup",MODE_PRIVATE).getBoolean("initialMicCheck",true)){
            getSharedPreferences("setup",MODE_PRIVATE).edit().putBoolean("initialMicCheck",false).commit();
            command(Listener.CHECK);
        }
    }
    private void command(String action){startService(new Intent(this,Listener.class).setAction(action));}
    private final Runnable update=new Runnable(){public void run(){
        boolean on=Listener.active;
        status.setText(Listener.status);
        hint.setText(!on?"Start listening to enable “Okay Nabu”.":Listener.status.startsWith("Checking")?
            "Speak for two seconds. No audio is sent or saved.":"Say “Okay Nabu” or “Hey Nabu” and your request in one go.");
        if(on&&Listener.status.startsWith("Listening")){
            detail.setText(Listener.input+"    "+(Listener.gettingSignal?"Signal":"Quiet")+"    Peak "+Listener.peakScore+"%    Wakes "+Listener.wakes);
        }else detail.setText(Listener.wakes>0?"Wake detections this session: "+Listener.wakes:"");
        toggle.setText(on?"Stop":"Start listening");
        check.setEnabled(!on);check.setAlpha(on?.45f:1f);
        wave.invalidate();root.postDelayed(this,150);
    }};
    protected void onResume(){super.onResume();shown=true;Listener.keepOpen(this,true);update.run();}
    protected void onPause(){shown=false;root.removeCallbacks(update);super.onPause();}
}
