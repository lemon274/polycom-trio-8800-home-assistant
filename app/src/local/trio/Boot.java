package local.trio;

import android.content.*;

/** Resumes listening after a restart, only if the user left listening switched on. */
public final class Boot extends BroadcastReceiver {
    public void onReceive(Context context,Intent intent){
        String action=intent==null?null:intent.getAction();
        if(!Intent.ACTION_BOOT_COMPLETED.equals(action)&&!Intent.ACTION_MY_PACKAGE_REPLACED.equals(action))return;
        if(Listener.wanted(context))context.startService(new Intent(context,Listener.class).setAction(Listener.START).putExtra("restarted",true));
    }
}
