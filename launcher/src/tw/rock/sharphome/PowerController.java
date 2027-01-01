package tw.rock.sharphome;

import android.app.Activity;
import android.content.Intent;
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
    private static final String DEFAULT_SPOTIFY_PLAYLIST = "spotify:playlist:37i9dQZF1DX4WYpdgoIcn6:play";

    private final Activity activity;
    private final Handler uiHandler;
    private final MediaSessionMonitor mediaMonitor;

    private volatile boolean inPhotoFrameMode = false;
    private volatile boolean returningToPhotoFrame = false;
    private volatile int lastFrameBrightnessPct = 20;

    public PowerController(Activity activity, Handler uiHandler, MediaSessionMonitor mediaMonitor) {
        this.activity = activity;
        this.uiHandler = uiHandler;
        this.mediaMonitor = mediaMonitor;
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
     * Called from MainActivity.onResume(). Restores sleep timeouts and returns true
     * if Sharp Home just returned from auto-launching Spotify for Photo Frame mode.
     */
    public boolean onActivityResume() {
        restoreSystemScreenTimeout();
        if (returningToPhotoFrame) {
            returningToPhotoFrame = false;
            applyPhotoFrameWindowFlags(true, lastFrameBrightnessPct);
            return true;
        }
        return false;
    }

    public void enterPhotoFrameMode(final int brightnessPct, final boolean autoPlaySpotify) {
        inPhotoFrameMode = true;
        lastFrameBrightnessPct = brightnessPct;
        applyPhotoFrameWindowFlags(true, brightnessPct);
        Log.i(TAG, "Entering Photo Frame mode (brightness=" + brightnessPct + "%, autoSpotify=" + autoPlaySpotify + ")");

        if (!autoPlaySpotify) {
            return;
        }

        boolean musicPlayingNow = mediaMonitor.isAudioHardwareActive() || mediaMonitor.isPlayingNow();
        if (musicPlayingNow) {
            Log.i(TAG, "Photo Frame: music already playing, keeping current audio.");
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
        restoreSystemScreenTimeout();
    }

    private void applyPhotoFrameWindowFlags(final boolean enabled, final int brightnessPct) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
                    if (enabled) {
                        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        lp.screenBrightness = SharpHomeLogic.clampBrightnessFraction(brightnessPct);
                    } else {
                        activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                    }
                    activity.getWindow().setAttributes(lp);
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
}
