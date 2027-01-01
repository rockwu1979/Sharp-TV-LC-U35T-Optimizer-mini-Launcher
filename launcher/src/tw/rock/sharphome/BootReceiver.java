package tw.rock.sharphome;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "SharpHome";
    private static final String GUARD_COMPONENT = "tw.rock.sharphome/tw.rock.sharphome.HomeGuardService";

    @Override
    public void onReceive(final Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            // Respect restore (-KeepApp): if HomeGuardService is no longer enabled, stay completely inert on reboot
            String enabledServices = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (!SharpHomeLogic.isServiceEnabledInColonList(enabledServices, GUARD_COMPONENT)) {
                Log.i(TAG, "BootReceiver skipped: HomeGuardService is not enabled");
                return;
            }

            Log.i(TAG, "BootReceiver triggered: " + action);
            // Arm HomeGuardService window for 25s so Sharp's SmartCentralActivity cannot steal focus
            HomeGuardService.armAutoHomeWindow(25000L);
            launchHome(context);

            // Delayed retries in case Sharp TV launches HDMI/TV screen a few seconds after BOOT_COMPLETED
            final PendingResult pr = goAsync();
            final Handler h = new Handler(Looper.getMainLooper());
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    launchHome(context);
                }
            }, 5000L);
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    launchHome(context);
                    pr.finish();
                }
            }, 9000L);
        }
    }

    private void launchHome(Context context) {
        try {
            Intent i = new Intent(context, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            context.startActivity(i);
        } catch (Exception e) {
            Log.e(TAG, "BootReceiver launchHome failed", e);
        }
    }
}
