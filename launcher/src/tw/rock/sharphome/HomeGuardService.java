package tw.rock.sharphome;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public class HomeGuardService extends AccessibilityService {
    private static final String TAG = "SharpHome";
    private static final String STOCK_LAUNCHER = "com.google.android.leanbacklauncher";
    private long lastRedirectMs = 0L;

    private void launchSharpHome(String reason) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastRedirectMs < 350L) {
            return;
        }
        lastRedirectMs = now;
        Log.i(TAG, "Redirecting to SharpHome via " + reason);
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_HOME) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                launchSharpHome("KEYCODE_HOME");
            }
            return true;
        }
        return super.onKeyEvent(event);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence pkg = event.getPackageName();
        if (pkg != null && STOCK_LAUNCHER.equals(pkg.toString())) {
            launchSharpHome("event=" + event.getEventType());
        }
    }

    @Override
    public void onInterrupt() {
    }
}
