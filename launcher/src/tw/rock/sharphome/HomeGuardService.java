package tw.rock.sharphome;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

public class HomeGuardService extends AccessibilityService {
    private static final String TAG = "SharpHome";
    private static final String STOCK_LAUNCHER = "com.google.android.leanbacklauncher";
    private static final String SHARP_TV_APP = "jp.co.sharp.av.android.smartcentral";
    private static final String SMARTTUBE_PKG = "org.smarttube.stable";

    // Window during which Sharp's auto-launched HDMI/TV screen will be redirected to SharpHome
    private static volatile long autoHomeUntilMs = 0L;
    private static volatile long userOpenedTvMs = 0L;
    private static volatile HomeGuardService instance = null;

    // Short-lived window ONLY active when Photo Frame requests SmartTube Music auto-play
    private static volatile long smartTubeMusicStartMs = 0L;
    private static volatile long smartTubeMusicUntilMs = 0L;
    private static volatile long smartTubeLastActionMs = 0L;
    private static volatile long smartTubeMusicTabClickedMs = 0L;
    private static volatile boolean smartTubeVideoClicked = false;
    private static volatile int smartTubeBackTries = 0;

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

    /**
     * Arms a short-lived window for Photo Frame SmartTube Music auto-play:
     * 1) Confirm last-selected account if account picker appears (never hardcodes any credentials/emails)
     * 2) Select the "音樂" / "Music" topic tab in SmartTube sidebar
     * 3) Click the first music item card to start playback
     */
    public static void armSmartTubeMusicWindow(long durationMs) {
        long now = SystemClock.elapsedRealtime();
        smartTubeMusicStartMs = now;
        smartTubeMusicUntilMs = now + durationMs;
        smartTubeLastActionMs = 0L;
        smartTubeMusicTabClickedMs = 0L;
        smartTubeVideoClicked = false;
        smartTubeBackTries = 0;
        HomeGuardService svc = instance;
        if (svc != null) {
            svc.scheduleSmartTubePoll();
        }
    }

    public static void disarmSmartTubeMusicWindow() {
        smartTubeMusicUntilMs = 0L;
        smartTubeMusicTabClickedMs = 0L;
        smartTubeVideoClicked = false;
    }

    private final Runnable smartTubePollRunnable = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            if (now > smartTubeMusicUntilMs || smartTubeVideoClicked) {
                return;
            }
            stepSmartTubeMusicAutomation();
            if (SystemClock.elapsedRealtime() <= smartTubeMusicUntilMs && !smartTubeVideoClicked) {
                handler.postDelayed(this, 900L);
            }
        }
    };

    private void scheduleSmartTubePoll() {
        handler.removeCallbacks(smartTubePollRunnable);
        handler.postDelayed(smartTubePollRunnable, 1200L);
    }

    private void stepSmartTubeMusicAutomation() {
        long now = SystemClock.elapsedRealtime();
        if (now > smartTubeMusicUntilMs || smartTubeVideoClicked) return;
        if (now - smartTubeLastActionMs < 1100L) return;

        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root == null) return;
            CharSequence rootPkg = root.getPackageName();
            if (rootPkg == null || !SMARTTUBE_PKG.equals(rootPkg.toString())) return;

            // Step 1: If account picker drawer ("選擇帳戶" / "Select account") is open,
            // confirm whichever account is already checked (last logged-in account)
            List<AccessibilityNodeInfo> titles = root.findAccessibilityNodeInfosByViewId(SMARTTUBE_PKG + ":id/decor_title");
            if (titles != null && !titles.isEmpty()) {
                AccessibilityNodeInfo targetRow = findCheckedAccountRow(root);
                if (targetRow != null) {
                    Log.i(TAG, "SmartTube Music: confirming last-selected account");
                    targetRow.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    smartTubeLastActionMs = now;
                    return;
                }
                Log.i(TAG, "SmartTube Music: dismissing account picker with BACK");
                performGlobalAction(GLOBAL_ACTION_BACK);
                smartTubeLastActionMs = now;
                return;
            }

            // Step 2: Find "音樂" / "Music" tab in SmartTube sidebar
            AccessibilityNodeInfo musicLabel = findMusicHeaderLabel(root);
            if (musicLabel != null) {
                boolean alreadySelected = musicLabel.isSelected();
                if (!alreadySelected && smartTubeMusicTabClickedMs == 0L) {
                    AccessibilityNodeInfo clickRow = findClickableAncestor(musicLabel);
                    if (clickRow != null) {
                        Log.i(TAG, "SmartTube Music: selecting Music topic tab");
                        clickRow.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                        smartTubeMusicTabClickedMs = now;
                        smartTubeLastActionMs = now;
                        return;
                    }
                }
                if (alreadySelected && smartTubeMusicTabClickedMs == 0L) {
                    smartTubeMusicTabClickedMs = now - 1600L;
                }
                // Step 3: Wait briefly for Music cards to load, then click the highest-viewed Music card
                if (smartTubeMusicTabClickedMs > 0L && (now - smartTubeMusicTabClickedMs >= 1800L)) {
                    AccessibilityNodeInfo bestCard = findHighestViewedContentCard(root);
                    if (bestCard != null) {
                        Log.i(TAG, "SmartTube Music: clicking highest-viewed Music card to start playback");
                        bestCard.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                        smartTubeVideoClicked = true;
                        smartTubeLastActionMs = now;
                        return;
                    }
                }
                return;
            }

            // Wait at least 1.5s after SmartTube launch before pressing BACK so dialogs/sidebar can appear first
            if (now - smartTubeMusicStartMs < 1500L) {
                return;
            }
            // If sidebar isn't visible yet (e.g., collapsed on Home or on a subpage), press BACK up to 3 times to reveal sidebar
            if (smartTubeBackTries < 3 && (now - smartTubeLastActionMs >= 1500L)) {
                smartTubeBackTries++;
                Log.i(TAG, "SmartTube Music: Music tab not visible yet -> pressing BACK (" + smartTubeBackTries + "/3) to reveal sidebar");
                performGlobalAction(GLOBAL_ACTION_BACK);
                smartTubeLastActionMs = now;
            }
        } catch (Exception e) {
            Log.w(TAG, "stepSmartTubeMusicAutomation error: " + e.getMessage());
        } finally {
            if (root != null) {
                try { root.recycle(); } catch (Exception ignored) {}
            }
        }
    }

    private AccessibilityNodeInfo findCheckedAccountRow(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> radios = root.findAccessibilityNodeInfosByViewId(SMARTTUBE_PKG + ":id/button");
        if (radios != null) {
            for (AccessibilityNodeInfo rb : radios) {
                if (rb != null && rb.isChecked()) {
                    AccessibilityNodeInfo row = findClickableAncestor(rb);
                    if (row != null) return row;
                }
            }
        }
        return null;
    }

    private AccessibilityNodeInfo findMusicHeaderLabel(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> labels = root.findAccessibilityNodeInfosByViewId(SMARTTUBE_PKG + ":id/header_label");
        if (labels != null) {
            for (AccessibilityNodeInfo node : labels) {
                if (node == null || node.getText() == null) continue;
                String t = node.getText().toString().trim();
                if ("音樂".equals(t) || "音乐".equals(t) || "Music".equalsIgnoreCase(t)) {
                    return node;
                }
            }
        }
        return null;
    }

    private AccessibilityNodeInfo findClickableAncestor(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cur = node;
        int depth = 0;
        while (cur != null && depth < 5) {
            if (cur.isClickable()) return cur;
            cur = cur.getParent();
            depth++;
        }
        return null;
    }

    /**
     * Scans visible content cards on the SmartTube Music tab and picks the card with the highest
     * parsed view count (most played). Falls back to the top-left first card if no view counts appear.
     */
    private AccessibilityNodeInfo findHighestViewedContentCard(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(root);
        Rect r = new Rect();
        AccessibilityNodeInfo bestByViews = null;
        long maxViews = -1L;
        AccessibilityNodeInfo firstByPos = null;
        int bestPosScore = Integer.MAX_VALUE;

        while (!stack.isEmpty()) {
            AccessibilityNodeInfo cur = stack.remove(stack.size() - 1);
            if (cur == null) continue;
            if (cur.isClickable() && cur.isLongClickable() && cur.isVisibleToUser()) {
                cur.getBoundsInScreen(r);
                if (r.left >= 480 && r.top >= 150 && r.width() >= 240 && r.height() >= 180) {
                    long views = extractMaxViewCountInSubtree(cur);
                    if (views > maxViews) {
                        maxViews = views;
                        bestByViews = cur;
                    }
                    int posScore = r.top * 4 + r.left;
                    if (posScore < bestPosScore) {
                        bestPosScore = posScore;
                        firstByPos = cur;
                    }
                }
            }
            int count = cur.getChildCount();
            for (int i = count - 1; i >= 0; i--) {
                stack.add(cur.getChild(i));
            }
        }
        if (bestByViews != null && maxViews > 0L) {
            Log.i(TAG, "SmartTube Music: selected top-viewed card (views=" + maxViews + ")");
            return bestByViews;
        }
        return firstByPos;
    }

    private long extractMaxViewCountInSubtree(AccessibilityNodeInfo node) {
        long best = -1L;
        List<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(node);
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo cur = stack.remove(stack.size() - 1);
            if (cur == null) continue;
            CharSequence cs = cur.getText();
            if (cs != null && cs.length() > 0) {
                long v = SharpHomeLogic.parseViewCountFromText(cs.toString());
                if (v > best) best = v;
            }
            int cnt = cur.getChildCount();
            for (int i = 0; i < cnt; i++) {
                stack.add(cur.getChild(i));
            }
        }
        return best;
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
                        try {
                            Settings.Secure.putInt(getContentResolver(), "sleep_timeout", -1);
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
        } else if (SMARTTUBE_PKG.equals(pkg)) {
            if (SystemClock.elapsedRealtime() <= smartTubeMusicUntilMs && !smartTubeVideoClicked) {
                stepSmartTubeMusicAutomation();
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
