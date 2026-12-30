package local.trio;

import android.content.*;

/** Everything on the Settings page that is a simple choice. Kept on the Trio. */
final class Look {
    static class Choice {
        final String key,label;final String[] names;final int first;volatile int at;
        Choice(String key,String label,int first,String... names){this.key=key;this.label=label;this.names=names;this.first=first;at=first;}
        String name(){return names[at];}
        void next(Context c){at=(at+1)%names.length;saved(c).edit().putInt("look-"+key,at).apply();}
    }
    static final Choice
        WAKES=new Choice("wakes","Wakes up",1,"Less easily","Normal","More easily"),
        COLOUR=new Choice("colour","Colour",0,"Mint","Blue","Amber","Pink","White"),
        HOURS=new Choice("hours","Clock",0,"12 hour","24 hour"),
        DIGITS=new Choice("digits","Clock style",0,"Thin","Light","Bold"),
        DAY=new Choice("day","Idle brightness",1,"15%","35%","60%","100%"),
        NIGHT=new Choice("night","Night brightness",0,"2%","5%","15%","35%"),
        FROM=new Choice("from","Night starts",2,"8 pm","9 pm","10 pm","11 pm","Midnight"),
        TO=new Choice("to","Night ends",2,"5 am","6 am","7 am","8 am","9 am"),
        /** Not a list: the volume keys can set any number while the assistant talks. */
        VOICE=new Choice("voice","Voice volume",40,new String[101]){
            String name(){return at+"%";}
            void next(Context c){voice(saved(c),at>=100?10:at/10*10+10);}
        },
        /** Off: Home Assistant forgets the words of a request at once. */
        DEBUG=new Choice("debug","Debug mode",0,"Off","On");
    static final Choice[] ALL={VOICE,WAKES,COLOUR,HOURS,DIGITS,DAY,NIGHT,FROM,TO,DEBUG};
    private static final int[] COLOURS={0xff72ebc5,0xff7cc4ff,0xffffc46b,0xffff9ec4,0xfff0faf9};
    private static final float[] DAYS={.15f,.35f,.6f,1},NIGHTS={.02f,.05f,.15f,.35f};

    static void load(Context c){for(Choice x:ALL)x.at=Math.max(0,Math.min(x.names.length-1,saved(c).getInt("look-"+x.key,x.first)));}
    private static SharedPreferences saved(Context c){return c.getSharedPreferences("setup",Context.MODE_PRIVATE);}
    static int voice(){return Math.max(5,VOICE.at);}
    static void voice(SharedPreferences p,int v){VOICE.at=v;p.edit().putInt("look-voice",v).apply();}
    static int accent(){return COLOURS[COLOUR.at];}
    static boolean debug(){return DEBUG.at==1;}
    /** Screen light when nothing happens. */
    static float idle(int hour){
        int from=20+FROM.at,to=5+TO.at;
        return hour>=from||hour<to?night():day();
    }
    static float day(){return DAYS[DAY.at];}
    static float night(){return NIGHTS[NIGHT.at];}
}
