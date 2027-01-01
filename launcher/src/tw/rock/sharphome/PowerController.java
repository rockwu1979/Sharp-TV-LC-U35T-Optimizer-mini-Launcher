package tw.rock.sharphome;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.WindowManager;

/**
 * Manages Photo Frame brightness / keep-screen-on window flags,
 * automatic Spotify start-and-return polling, and true hardware standby power-off
 * (disabling Android TV Backdrop screensaver and setting 10s sleep timeout).
 */
public class PowerController {
    private static final String TAG = "SharpHome";
    private static final String PREFS_NAME = "sharp_home_power";
    private static final String KEY_ORIG_SCREEN_TIMEOUT = "orig_screen_off_timeout_ms";
    private static final String KEY_ORIG_SLEEP_TIMEOUT = "orig_sleep_timeout_ms";
    // Spotify Top 50 Global (most-played tracks playlist)
    private static final String DEFAULT_SPOTIFY_PLAYLIST = "spotify:playlist:37i9dQZEVXbMDoHDwVN2tF:play";

    private final Activity activity;
    private final Handler uiHandler;
    private final MediaSessionMonitor mediaMonitor;
    private final LocalAudioPlayer localAudioPlayer;
    private final int backgroundScreenTimeoutMs;
    private final int backgroundSleepTimeoutMs;

    private volatile boolean inPhotoFrameMode = false;
    private volatile boolean returningToPhotoFrame = false;
    private volatile boolean sleepingByAutoPowerOff = false;
    private volatile int lastFrameBrightnessPct = 20;

    public PowerController(Activity activity, Handler uiHandler, MediaSessionMonitor mediaMonitor, LocalAudioPlayer localAudioPlayer) {
        this.activity = activity;
        this.uiHandler = uiHandler;
        this.mediaMonitor = mediaMonitor;
        this.localAudioPlayer = localAudioPlayer;

        SharedPreferences prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int savedScreen = prefs.getInt(KEY_ORIG_SCREEN_TIMEOUT, -1);
        if (savedScreen <= 0) {
            int currentSys = -1;
            try {
                currentSys = Settings.System.getInt(activity.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, -1);
            } catch (Exception ignored) {}
            savedScreen = SharpHomeLogic.sanitizeBackgroundScreenTimeoutMs(currentSys);
            prefs.edit().putInt(KEY_ORIG_SCREEN_TIMEOUT, savedScreen).apply();
        }
        int savedSleep = prefs.getInt(KEY_ORIG_SLEEP_TIMEOUT, -1);
        if (savedSleep <= 0) {
            int currentSleep = -1;
            try {
                currentSleep = Settings.Secure.getInt(activity.getContentResolver(), "sleep_timeout", -1);
            } catch (Exception ignored) {}
            savedSleep = SharpHomeLogic.resolveBackgroundSleepTimeoutMs(currentSleep, savedScreen);
            prefs.edit().putInt(KEY_ORIG_SLEEP_TIMEOUT, savedSleep).apply();
        }
        this.backgroundScreenTimeoutMs = savedScreen;
        this.backgroundSleepTimeoutMs = savedSleep;
    }

    public void restoreSystemScreenTimeout() {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(activity)) {
                Settings.System.putInt(activity.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, Integer.MAX_VALUE);
            }
        } catch (Exception ignored) {}
        try {
            Settings.Secure.putInt(activity.getContentResolver(), "sleep_timeout", -1);
        } catch (Exception ignored) {}
    }

    /**
     * Called from MainActivity.onPause(). Restores a finite sleep timeout when the user leaves
     * Sharp Home for another app (e.g. SmartTube or HDMI), so idling in other apps still sleeps
     * instead of staying awake indefinitely. Skipped during transient Photo Frame audio handoffs
     * and active Auto Power-Off countdowns.
     */
    public void onActivityPause() {
        if (returningToPhotoFrame || sleepingByAutoPowerOff) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(activity)) {
                Settings.System.putInt(activity.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, backgroundScreenTimeoutMs);
            }
        } catch (Exception e) {
            Log.w(TAG, "onActivityPause SCREEN_OFF_TIMEOUT restore failed", e);
        }
        try {
            Settings.Secure.putInt(activity.getContentResolver(), "sleep_timeout", backgroundSleepTimeoutMs);
        } catch (Exception e) {
            Log.w(TAG, "onActivityPause sleep_timeout restore failed", e);
        }
        Log.i(TAG, "Leaving Sharp Home -> restored finite sleep timeouts (screen="
                + backgroundScreenTimeoutMs + "ms, sleep=" + backgroundSleepTimeoutMs + "ms)");
    }

    /**
     * Called from MainActivity.onResume(). Restores keep-awake timeouts for Sharp Home's own
     * Photo Frame / Auto Power-Off timers and returns true if returning from Photo Frame music launch.
     */
    public boolean onActivityResume() {
        sleepingByAutoPowerOff = false;
        restoreSystemScreenTimeout();
        if (returningToPhotoFrame) {
            returningToPhotoFrame = false;
            applyPhotoFrameWindowFlags(true, lastFrameBrightnessPct);
            return true;
        }
        return false;
    }

    public void enterPhotoFrameMode(final int brightnessPct, final boolean autoPlaySpotify) {
        enterPhotoFrameModeWithSource(brightnessPct, autoPlaySpotify ? "online" : "off");
    }

    /**
     * Enters Photo Frame mode with configurable music source:
     * - "mixed" (default): prefer offline local MP3 on SD/TV, fallback to Spotify Global Top 50
     * - "local": offline local MP3 only
     * - "spotify" (or legacy "online"): Spotify Global Top 50 (most-streamed online chart)
     * - "smarttube": SmartTube Music topic -> highest public YouTube view-count track
     * - "off": silent
     */
    public void enterPhotoFrameModeWithSource(final int brightnessPct, final String musicSourceMode) {
        inPhotoFrameMode = true;
        lastFrameBrightnessPct = brightnessPct;
        applyPhotoFrameWindowFlags(true, brightnessPct);
        String mode = (musicSourceMode != null) ? musicSourceMode : "mixed";
        Log.i(TAG, "Entering Photo Frame mode (brightness=" + brightnessPct + "%, musicMode=" + mode + ")");

        if ("off".equals(mode)) {
            return;
        }

        boolean musicPlayingNow = (localAudioPlayer != null && localAudioPlayer.isPlaying())
                || mediaMonitor.isAudioHardwareActive()
                || mediaMonitor.isPlayingNow();
        if (musicPlayingNow) {
            Log.i(TAG, "Photo Frame: music already playing, keeping current audio.");
            return;
        }

        if (("mixed".equals(mode) || "local".equals(mode)) && localAudioPlayer != null) {
            if (localAudioPlayer.startIfAvailable()) {
                Log.i(TAG, "Photo Frame: started local MP3 playback (offline, no app switch)");
                return;
            }
            if ("local".equals(mode)) {
                Log.i(TAG, "Photo Frame: musicMode=local and no local MP3 found; staying silent.");
                return;
            }
        }

        if ("smarttube".equals(mode)) {
            if (localAudioPlayer != null) {
                localAudioPlayer.stopAndRelease();
            }
            if (mediaMonitor.hasSmartTubeSession()) {
                Log.i(TAG, "Photo Frame: trying seamless resume on existing SmartTube session");
                mediaMonitor.resumeExistingSession();
                uiHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!inPhotoFrameMode) return;
                        if (!mediaMonitor.isAudioHardwareActive()) {
                            launchSmartTubeMusicAndReturn();
                        }
                    }
                }, 2500L);
            } else {
                launchSmartTubeMusicAndReturn();
            }
            return;
        }

        if (mediaMonitor.hasSpotifySession()) {
            Log.i(TAG, "Photo Frame: trying seamless resume on existing Spotify session");
            mediaMonitor.resumeExistingSession();
            uiHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!inPhotoFrameMode) return;
                    if (!mediaMonitor.isAudioHardwareActive()) {
                        launchSpotifyAutoPlayAndReturn();
                    }
                }
            }, 2500L);
        } else {
            launchSpotifyAutoPlayAndReturn();
        }
    }

    public void exitPhotoFrameMode() {
        restoreSystemScreenTimeout();
        HomeGuardService.disarmSmartTubeMusicWindow();
        if (!inPhotoFrameMode && !returningToPhotoFrame) return;
        inPhotoFrameMode = false;
        returningToPhotoFrame = false;
        applyPhotoFrameWindowFlags(false, 100);
        Log.i(TAG, "Exited Photo Frame mode (brightness restored 100%)");
    }

    public void triggerAutoPowerOff(Runnable onStopMediaAndApps) {
        Log.i(TAG, "Auto Power-Off triggered -> stopping media & putting TV to sleep");
        inPhotoFrameMode = false;
        returningToPhotoFrame = false;
        sleepingByAutoPowerOff = true;
        if (onStopMediaAndApps != null) {
            onStopMediaAndApps.run();
        }
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
                    lp.screenBrightness = 0.0f;
                    activity.getWindow().setAttributes(lp);
                } catch (Exception ignored) {}
                try {
                    // Disable Android TV Backdrop screensaver and set sleep_timeout=10s so TV truly sleeps (Asleep) instead of Dreaming
                    Settings.Secure.putInt(activity.getContentResolver(), "screensaver_enabled", 0);
                    Settings.Secure.putInt(activity.getContentResolver(), "sleep_timeout", 10000);
                    Log.i(TAG, "screensaver_enabled=0 & sleep_timeout=10000ms set for true hardware standby");
                } catch (Exception e) {
                    Log.w(TAG, "WRITE_SECURE_SETTINGS write error", e);
                }
                try {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(activity)) {
                        Settings.System.putInt(activity.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 10000);
                        Log.i(TAG, "SCREEN_OFF_TIMEOUT set to 10000ms for hardware standby");
                    } else {
                        Log.w(TAG, "WRITE_SETTINGS not granted; using black-screen sleep fallback");
                    }
                } catch (Exception e) {
                    Log.w(TAG, "triggerAutoPowerOff timeout write error", e);
                }
            }
        });
    }

    public void cancelAutoPowerOff() {
        sleepingByAutoPowerOff = false;
        restoreSystemScreenTimeout();
    }

    /**
     * Keeps the display awake during Photo Frame mode without touching WindowManager.screenBrightness.
     * Visual dimming is handled solely by the WebView .frame-dimmer overlay to prevent double-dimming
     * on devices that honor both hardware backlight and overlay dimming.
     */
    private void applyPhotoFrameWindowFlags(final boolean enabled, final int brightnessPct) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (enabled) {
                        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    } else {
                        activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    private void bringBackToPhotoFrame() {
        if (!returningToPhotoFrame) return;
        Log.i(TAG, "Photo Frame: bringing Sharp Home back to foreground");
        if (!HomeGuardService.bringSharpHomeToFront("photo_frame_return")) {
            try {
                Intent back = new Intent(activity, MainActivity.class);
                back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                activity.startActivity(back);
            } catch (Exception e) {
                Log.e(TAG, "Return to Sharp Home failed", e);
            }
        }
    }

    private void launchSpotifyAutoPlayAndReturn() {
        if (!inPhotoFrameMode) return;
        Log.i(TAG, "Photo Frame: no audio playing -> auto-starting Spotify & waiting for playback before returning");
        returningToPhotoFrame = true;
        try {
            Intent playIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(DEFAULT_SPOTIFY_PLAYLIST));
            playIntent.setPackage("com.spotify.tv.android");
            playIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(playIntent);

            final long startMs = SystemClock.elapsedRealtime();
            final Runnable pollReturn = new Runnable() {
                @Override
                public void run() {
                    if (!returningToPhotoFrame) return;
                    long elapsed = SystemClock.elapsedRealtime() - startMs;
                    boolean playing = mediaMonitor.isAudioHardwareActive();
                    if ((playing && elapsed >= 3000L) || elapsed >= 18000L) {
                        Log.i(TAG, "Photo Frame return check: playing=" + playing + " elapsed=" + elapsed + "ms");
                        uiHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                bringBackToPhotoFrame();
                            }
                        }, 1500L);
                        uiHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (returningToPhotoFrame) bringBackToPhotoFrame();
                            }
                        }, 3200L);
                    } else {
                        uiHandler.postDelayed(this, 1200L);
                    }
                }
            };
            uiHandler.postDelayed(pollReturn, 2500L);
        } catch (Exception e) {
            returningToPhotoFrame = false;
            Log.w(TAG, "Auto-start Spotify failed", e);
        }
    }

    private void launchSmartTubeMusicAndReturn() {
        if (!inPhotoFrameMode) return;
        Log.i(TAG, "Photo Frame: launching SmartTube (last logged-in account -> Music topic) & waiting for audio");
        returningToPhotoFrame = true;
        try {
            HomeGuardService.armSmartTubeMusicWindow(28000L);
            Intent launch = activity.getPackageManager().getLeanbackLaunchIntentForPackage("org.smarttube.stable");
            if (launch == null) {
                launch = activity.getPackageManager().getLaunchIntentForPackage("org.smarttube.stable");
            }
            if (launch == null) {
                HomeGuardService.disarmSmartTubeMusicWindow();
                returningToPhotoFrame = false;
                Log.w(TAG, "SmartTube package not found");
                return;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(launch);

            final long startMs = SystemClock.elapsedRealtime();
            final Runnable pollReturn = new Runnable() {
                @Override
                public void run() {
                    if (!returningToPhotoFrame) return;
                    long elapsed = SystemClock.elapsedRealtime() - startMs;
                    boolean playing = mediaMonitor.isAudioHardwareActive();
                    if ((playing && elapsed >= 3500L) || elapsed >= 24000L) {
                        HomeGuardService.disarmSmartTubeMusicWindow();
                        Log.i(TAG, "Photo Frame SmartTube return check: playing=" + playing + " elapsed=" + elapsed + "ms");
                        uiHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                bringBackToPhotoFrame();
                            }
                        }, 1500L);
                        uiHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (returningToPhotoFrame) bringBackToPhotoFrame();
                            }
                        }, 3200L);
                    } else {
                        uiHandler.postDelayed(this, 1200L);
                    }
                }
            };
            uiHandler.postDelayed(pollReturn, 3000L);
        } catch (Exception e) {
            HomeGuardService.disarmSmartTubeMusicWindow();
            returningToPhotoFrame = false;
            Log.w(TAG, "Auto-start SmartTube Music failed", e);
        }
    }
}
