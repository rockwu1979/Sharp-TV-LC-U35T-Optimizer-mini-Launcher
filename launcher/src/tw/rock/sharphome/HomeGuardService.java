package tw.rock.sharphome;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public class HomeGuardService extends AccessibilityService {
    private static final String TAG = "SharpHome";
    private static final String STOCK_LAUNCHER = "com.google.android.leanbacklauncher";
    private static final String SHARP_TV_APP = "jp.co.sharp.av.android.smartcentral";

    // Window during which Sharp's auto-launched HDMI/TV screen will be redirected to SharpHome
    private static volatile long autoHomeUntilMs = 0L;
    private static volatile long userOpenedTvMs = 0L;
    private static volatile HomeGuardService instance = null;

    public static boolean bringSharpHomeToFront(String reason) {
        HomeGuardService svc = instance;
        if (svc != null) {
            svc.launchSharpHome(reason, true);
            return true;
        }
        return false;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private long lastRedirectMs = 0L;
    private BroadcastReceiver screenReceiver;

    public static void armAutoHomeWindow(long durationMs) {
        long target = SystemClock.elapsedRealtime() + durationMs;
        if (target > autoHomeUntilMs) {
            autoHomeUntilMs = target;
        }
    }

    public static void markUserOpenedTv() {
        userOpenedTvMs = SystemClock.elapsedRealtime();
        autoHomeUntilMs = 0L;
    }

    private void launchSharpHome(String reason, boolean bypassThrottle) {
        long now = SystemClock.elapsedRealtime();
        if (!bypassThrottle && now - lastRedirectMs < 400L) {
            return;
        }
        lastRedirectMs = now;
        Log.i(TAG, "Redirecting to SharpHome via " + reason);
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        } catch (Exception e) {
            Log.e(TAG, "launchSharpHome failed", e);
        }
    }

    private void scheduleAutoHomeBurst(final String tag, long[] delaysMs, long windowMs) {
        armAutoHomeWindow(windowMs);
        for (final long d : delaysMs) {
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    long now = SystemClock.elapsedRealtime();
                    if (now <= autoHomeUntilMs && (now - userOpenedTvMs > 10000L)) {
                        launchSharpHome(tag + "+" + d + "ms", true);
                    }
                }
            }, d);
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.i(TAG, "HomeGuardService connected (uptime=" + SystemClock.elapsedRealtime() + "ms)");

        // If service connected shortly after cold TV boot, arm boot window to override Sharp HDMI/TV
        if (SystemClock.elapsedRealtime() < 120000L) {
            scheduleAutoHomeBurst("cold_boot", new long[] { 1500L, 6000L, 12000L }, 25000L);
        }

        // Listen for TV standby wake-up (remote power ON) so it lands on SharpHome instead of HDMI
        if (screenReceiver == null) {
            screenReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null) return;
                    String act = intent.getAction();
                    if (Intent.ACTION_SCREEN_ON.equals(act)) {
                        Log.i(TAG, "ACTION_SCREEN_ON received -> restoring timeout & arming auto-home");
                        try {
                            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, Integer.MAX_VALUE);
                        } catch (Exception ignored) {}
                        scheduleAutoHomeBurst("screen_on", new long[] { 1200L, 3800L }, 12000L);
                    } else if (Intent.ACTION_SCREEN_OFF.equals(act)) {
                        // Reset user TV override on standby so next power-on goes to SharpHome
                        userOpenedTvMs = 0L;
                    }
                }
            };
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            registerReceiver(screenReceiver, filter);
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_HOME) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                launchSharpHome("KEYCODE_HOME", false);
            }
            return true;
        }
        return super.onKeyEvent(event);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) return;
        String pkg = pkgCs.toString();

        if (STOCK_LAUNCHER.equals(pkg)) {
            launchSharpHome("stock_launcher_evt=" + event.getEventType(), false);
        } else if (SHARP_TV_APP.equals(pkg)) {
            long now = SystemClock.elapsedRealtime();
            // Only override HDMI/TV screen during boot or standby power-on window
            if (now <= autoHomeUntilMs && (now - userOpenedTvMs > 10000L)) {
                launchSharpHome("boot_or_wake_override_tv", false);
            }
        }
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        handler.removeCallbacksAndMessages(null);
        if (screenReceiver != null) {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Exception ignored) {}
            screenReceiver = null;
        }
        super.onDestroy();
    }
}
