package local.trio;

import android.content.*;

/** Starts listening after a restart or an update. */
public final class Boot extends BroadcastReceiver {
    public void onReceive(Context context,Intent intent){
        String action=intent==null?null:intent.getAction();
        if(!Intent.ACTION_BOOT_COMPLETED.equals(action)&&!Intent.ACTION_MY_PACKAGE_REPLACED.equals(action))return;
        context.startService(new Intent(context,Listener.class).putExtra("restarted",true));
    }
}
