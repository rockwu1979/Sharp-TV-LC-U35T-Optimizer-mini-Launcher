package tw.rock.sharphome;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

/**
 * Monitors active Android TV MediaSessions (Spotify, SmartTube ExoPlayer, etc.),
 * caches track artwork, detects Spotify TV silent ghost-playing states,
 * and exposes transport controls and cross-app playback cleanup.
 */
public class MediaSessionMonitor {
    private static final String TAG = "SharpHome";

    public interface StateListener {
        void onNowPlayingJsonChanged(String json);
    }

    private final Context context;
    private final SslHelper sslHelper;
    private final Handler uiHandler;
    private final StateListener stateListener;

    private AudioManager audioManager;
    private MediaSessionManager mediaSessionManager;
    private MediaSessionManager.OnActiveSessionsChangedListener sessionsListener;
    private MediaController activeMediaController;
    private MediaController.Callback mediaCallback;

    private volatile String activeMediaPkg = "";
    private volatile boolean activeMediaPlaying = false;
    private volatile String lastMediaArtKey = "";
    private volatile long mediaArtVersion = 0L;
    private volatile String cachedNowPlayingJson = "{\"active\":false}";
    private volatile long lastAutoResumeTryMs = 0L;

    private boolean mediaPushScheduled = false;
    private final Runnable mediaPushRunnable = new Runnable() {
        @Override
        public void run() {
            mediaPushScheduled = false;
            pushMediaStateNow();
        }
    };

    public MediaSessionMonitor(Context context, SslHelper sslHelper, Handler uiHandler, StateListener stateListener) {
        this.context = context.getApplicationContext();
        this.sslHelper = sslHelper;
        this.uiHandler = uiHandler;
        this.stateListener = stateListener;
    }

    public void start() {
        try {
            audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            mediaSessionManager = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (mediaSessionManager == null) return;
            ComponentName listenerComp = new ComponentName(context, MediaBridgeService.class);
            sessionsListener = new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> controllers) {
                    updateBestMediaController(controllers);
                }
            };
            mediaSessionManager.addOnActiveSessionsChangedListener(sessionsListener, listenerComp);
            refreshActiveSessions();
        } catch (SecurityException se) {
            Log.w(TAG, "MediaSession monitor not authorized yet (NotificationListener missing)");
        } catch (Exception e) {
            Log.e(TAG, "MediaSessionMonitor start failed", e);
        }
    }

    public void refreshActiveSessions() {
        try {
            if (mediaSessionManager == null) return;
            ComponentName listenerComp = new ComponentName(context, MediaBridgeService.class);
            List<MediaController> list = mediaSessionManager.getActiveSessions(listenerComp);
            updateBestMediaController(list);
        } catch (Exception ignored) {}
    }

    public void release() {
        uiHandler.removeCallbacks(mediaPushRunnable);
        mediaPushScheduled = false;
        if (activeMediaController != null && mediaCallback != null) {
            try { activeMediaController.unregisterCallback(mediaCallback); } catch (Exception ignored) {}
            activeMediaController = null;
        }
        if (mediaSessionManager != null && sessionsListener != null) {
            try { mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener); } catch (Exception ignored) {}
            sessionsListener = null;
        }
    }

    public boolean isPlayingNow() {
        return activeMediaPlaying;
    }

    public boolean isAudioHardwareActive() {
        return audioManager != null && audioManager.isMusicActive();
    }

    public String getActivePackage() {
        return activeMediaPkg;
    }

    public String getCachedNowPlayingJson() {
        return cachedNowPlayingJson;
    }

    public boolean hasSpotifySession() {
        MediaController mc = activeMediaController;
        return mc != null && mc.getPackageName() != null && mc.getPackageName().contains("spotify");
    }

    public boolean hasSmartTubeSession() {
        MediaController mc = activeMediaController;
        return mc != null && mc.getPackageName() != null && mc.getPackageName().contains("smarttube");
    }

    public void resumeExistingSession() {
        MediaController mc = activeMediaController;
        if (mc != null) {
            try { mc.getTransportControls().play(); } catch (Exception ignored) {}
        }
    }

    public void togglePlayPause() {
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (activeMediaController == null) return;
                    PlaybackState ps = activeMediaController.getPlaybackState();
                    boolean statePlaying = ps != null && (ps.getState() == PlaybackState.STATE_PLAYING
                            || ps.getState() == PlaybackState.STATE_BUFFERING);
                    boolean audioActive = (audioManager == null) || audioManager.isMusicActive();
                    // If Spotify is stuck in silent ghost-playing (state=PLAYING but audio silent), send play() to wake it up
                    if (statePlaying && audioActive) {
                        activeMediaController.getTransportControls().pause();
                    } else {
                        activeMediaController.getTransportControls().play();
                    }
                    uiHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            pushMediaStateNow();
                        }
                    }, 800L);
                } catch (Exception ignored) {}
            }
        });
    }

    public void skipNext() {
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (activeMediaController != null) {
                        activeMediaController.getTransportControls().skipToNext();
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    public void skipPrevious() {
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (activeMediaController != null) {
                        activeMediaController.getTransportControls().skipToPrevious();
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    public void stopAndClearActiveMedia() {
        try {
            MediaController mc = activeMediaController;
            if (mc != null) {
                try { mc.getTransportControls().pause(); } catch (Exception ignored) {}
                try { mc.getTransportControls().stop(); } catch (Exception ignored) {}
            }
            if (activeMediaController != null && mediaCallback != null) {
                try { activeMediaController.unregisterCallback(mediaCallback); } catch (Exception ignored) {}
            }
            activeMediaController = null;
            activeMediaPkg = "";
            activeMediaPlaying = false;
            lastMediaArtKey = "";
            mediaArtVersion = 0L;
            cachedNowPlayingJson = "{\"active\":false}";
            new File(context.getCacheDir(), "media_art.jpg").delete();
            emitNowPlaying();
        } catch (Exception ignored) {}
    }

    public void stopOtherActiveMedia(final String targetPkg) {
        try {
            MediaController mc = activeMediaController;
            String prevPkg = activeMediaPkg;
            if (prevPkg == null || prevPkg.isEmpty() || prevPkg.equals(targetPkg)) {
                return;
            }
            Log.i(TAG, "Switching from media app " + prevPkg + " to " + targetPkg + " -> stopping background playback");
            if (mc != null) {
                try { mc.getTransportControls().pause(); } catch (Exception ignored) {}
                try { mc.getTransportControls().stop(); } catch (Exception ignored) {}
            }
            activeMediaPlaying = false;
            activeMediaPkg = "";
            cachedNowPlayingJson = "{\"active\":false}";
            emitNowPlaying();
            final String pkgToStop = prevPkg;
            uiHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                        if (am != null && !pkgToStop.equals(targetPkg)) {
                            am.killBackgroundProcesses(pkgToStop);
                        }
                    } catch (Exception ignored) {}
                }
            }, 400L);
        } catch (Exception e) {
            Log.w(TAG, "stopOtherActiveMedia error", e);
        }
    }

    private void updateBestMediaController(List<MediaController> controllers) {
        MediaController chosen = null;
        if (controllers != null) {
            for (MediaController mc : controllers) {
                if (mc == null || context.getPackageName().equals(mc.getPackageName())) continue;
                PlaybackState ps = mc.getPlaybackState();
                if (ps != null && (ps.getState() == PlaybackState.STATE_PLAYING
                        || ps.getState() == PlaybackState.STATE_BUFFERING)) {
                    chosen = mc;
                    break;
                }
            }
            if (chosen == null) {
                for (MediaController mc : controllers) {
                    if (mc == null || context.getPackageName().equals(mc.getPackageName())) continue;
                    PlaybackState ps = mc.getPlaybackState();
                    MediaMetadata mm = mc.getMetadata();
                    if (ps != null && ps.getState() == PlaybackState.STATE_PAUSED
                            && extractMediaTitle(mm) != null) {
                        chosen = mc;
                        break;
                    }
                }
            }
        }

        if (activeMediaController != null && mediaCallback != null) {
            try { activeMediaController.unregisterCallback(mediaCallback); } catch (Exception ignored) {}
        }
        activeMediaController = chosen;
        if (activeMediaController != null) {
            mediaCallback = new MediaController.Callback() {
                @Override
                public void onPlaybackStateChanged(PlaybackState state) {
                    schedulePushMediaState();
                }

                @Override
                public void onMetadataChanged(MediaMetadata metadata) {
                    schedulePushMediaState();
                }

                @Override
                public void onSessionDestroyed() {
                    refreshActiveSessions();
                }
            };
            try {
                activeMediaController.registerCallback(mediaCallback);
            } catch (Exception ignored) {}
        }
        schedulePushMediaState();
    }

    private void schedulePushMediaState() {
        if (mediaPushScheduled) return;
        mediaPushScheduled = true;
        uiHandler.postDelayed(mediaPushRunnable, 220L);
    }

    private String friendlyMediaAppName(String pkg) {
        if (pkg == null) return "媒體播放";
        if (pkg.contains("spotify")) return "Spotify";
        if (pkg.contains("smarttube")) return "SmartTube";
        if (pkg.contains("youtube")) return "YouTube";
        if (pkg.contains("netflix")) return "Netflix";
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence l = pm.getApplicationLabel(ai);
            if (l != null && l.length() > 0) return l.toString();
        } catch (Exception ignored) {}
        return "媒體播放";
    }

    private static String extractMediaTitle(MediaMetadata mm) {
        if (mm == null) return null;
        String t = mm.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (t == null || t.trim().isEmpty()) t = mm.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        if ((t == null || t.trim().isEmpty()) && mm.getDescription() != null && mm.getDescription().getTitle() != null) {
            t = mm.getDescription().getTitle().toString();
        }
        return (t != null && !t.trim().isEmpty()) ? t.trim() : null;
    }

    private static String extractMediaArtist(MediaMetadata mm) {
        if (mm == null) return "";
        String a = mm.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (a == null || a.trim().isEmpty()) a = mm.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        if (a == null || a.trim().isEmpty()) a = mm.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        if ((a == null || a.trim().isEmpty()) && mm.getDescription() != null && mm.getDescription().getSubtitle() != null) {
            a = mm.getDescription().getSubtitle().toString();
        }
        return a != null ? a.trim() : "";
    }

    private void pushMediaStateNow() {
        try {
            MediaController mc = activeMediaController;
            if (mc == null) {
                activeMediaPkg = "";
                activeMediaPlaying = false;
                cachedNowPlayingJson = "{\"active\":false}";
                emitNowPlaying();
                return;
            }
            PlaybackState ps = mc.getPlaybackState();
            MediaMetadata mm = mc.getMetadata();
            int st = (ps != null) ? ps.getState() : PlaybackState.STATE_NONE;
            boolean isBuffering = (st == PlaybackState.STATE_BUFFERING);
            boolean isPlaying = (st == PlaybackState.STATE_PLAYING || isBuffering);
            boolean isPaused = (st == PlaybackState.STATE_PAUSED);

            String title = extractMediaTitle(mm);
            if (title == null || (!isPlaying && !isPaused)) {
                activeMediaPkg = "";
                activeMediaPlaying = false;
                cachedNowPlayingJson = "{\"active\":false}";
                emitNowPlaying();
                return;
            }

            String artist = extractMediaArtist(mm);
            String album = (mm != null) ? mm.getString(MediaMetadata.METADATA_KEY_ALBUM) : "";
            long duration = (mm != null) ? mm.getLong(MediaMetadata.METADATA_KEY_DURATION) : 0L;
            long basePos = (ps != null) ? ps.getPosition() : 0L;
            long lastPosUpdate = (ps != null) ? ps.getLastPositionUpdateTime() : 0L;
            float speed = (ps != null && isPlaying) ? ps.getPlaybackSpeed() : 0f;
            long pos = SharpHomeLogic.computeInterpolatedPositionMs(
                    basePos, lastPosUpdate, SystemClock.elapsedRealtime(), speed, duration, isPlaying);

            String pkg = mc.getPackageName();
            activeMediaPkg = pkg != null ? pkg : "";

            boolean audioActive = (audioManager == null) || audioManager.isMusicActive();
            boolean ghostPlaying = SharpHomeLogic.isGhostPlaying(
                    st == PlaybackState.STATE_PLAYING, isBuffering, audioActive, pos);
            boolean actuallyPlaying = isPlaying && !ghostPlaying;
            if (ghostPlaying) {
                long nowMs = SystemClock.elapsedRealtime();
                if (nowMs - lastAutoResumeTryMs > 4000L) {
                    lastAutoResumeTryMs = nowMs;
                    Log.i(TAG, "Detected silent ghost-playing state for " + activeMediaPkg + " -> auto-sending play()");
                    try {
                        mc.getTransportControls().play();
                    } catch (Exception ignored) {}
                    uiHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            pushMediaStateNow();
                        }
                    }, 1500L);
                }
            }
            activeMediaPlaying = actuallyPlaying;

            String artUri = null;
            Bitmap artBmp = null;
            if (mm != null) {
                artBmp = mm.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (artBmp == null) artBmp = mm.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (artBmp == null) artBmp = mm.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                if (artBmp == null && mm.getDescription() != null) artBmp = mm.getDescription().getIconBitmap();

                artUri = mm.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
                if (artUri == null) artUri = mm.getString(MediaMetadata.METADATA_KEY_ART_URI);
                if (artUri == null) artUri = mm.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
                if (artUri == null && mm.getDescription() != null && mm.getDescription().getIconUri() != null) {
                    artUri = mm.getDescription().getIconUri().toString();
                }
            }
            String trackKey = pkg + "|" + title + "|" + (artist != null ? artist : "") + "|" + (artUri != null ? artUri : "");
            if (!trackKey.equals(lastMediaArtKey)) {
                lastMediaArtKey = trackKey;
                saveMediaArtAsync(artBmp, artUri, trackKey);
            }

            JSONObject o = new JSONObject();
            o.put("active", true);
            o.put("pkg", activeMediaPkg);
            o.put("appName", friendlyMediaAppName(activeMediaPkg));
            o.put("playing", actuallyPlaying);
            o.put("title", title);
            o.put("artist", artist != null ? artist : "");
            o.put("album", album != null ? album : "");
            o.put("durationMs", Math.max(0L, duration));
            o.put("positionMs", pos);
            o.put("ts", System.currentTimeMillis());
            File artFile = new File(context.getCacheDir(), "media_art.jpg");
            if (mediaArtVersion > 0 && artFile.exists() && artFile.length() > 512) {
                o.put("artUrl", "https://" + WallpaperRepository.LOCAL_BG_HOST + "/media_art.jpg?v=" + mediaArtVersion);
            } else {
                o.put("artUrl", "");
            }
            cachedNowPlayingJson = o.toString();
            emitNowPlaying();
        } catch (Exception e) {
            Log.e(TAG, "pushMediaStateNow error", e);
        }
    }

    private void saveMediaArtAsync(final Bitmap bmp, final String artUri, final String trackKey) {
        final File target = new File(context.getCacheDir(), "media_art.jpg");
        new Thread(new Runnable() {
            @Override
            public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                boolean saved = false;
                try {
                    Bitmap src = bmp;
                    if (src == null && SharpHomeLogic.isHttpsUrl(artUri)) {
                        src = downloadSmallBitmap(artUri);
                    }
                    if (src != null) {
                        int sz = 180;
                        Bitmap scaled = Bitmap.createScaledBitmap(src, sz, sz, true);
                        File tmp = new File(context.getCacheDir(), "media_art.jpg.tmp");
                        try (FileOutputStream fos = new FileOutputStream(tmp)) {
                            scaled.compress(Bitmap.CompressFormat.JPEG, 86, fos);
                            fos.flush();
                        }
                        if (scaled != src) scaled.recycle();
                        if (bmp == null && src != null) src.recycle();
                        if (tmp.length() > 512) {
                            if (target.exists()) target.delete();
                            saved = tmp.renameTo(target);
                        } else {
                            tmp.delete();
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "saveMediaArtAsync failed: " + t.getMessage());
                }
                if (saved && trackKey.equals(lastMediaArtKey)) {
                    mediaArtVersion = System.currentTimeMillis();
                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            schedulePushMediaState();
                        }
                    });
                }
            }
        }).start();
    }

    private static final int MAX_ART_BYTES = 3 * 1024 * 1024; // 3 MB safety cap for album/video art

    private Bitmap downloadSmallBitmap(String imgUrl) {
        if (!SharpHomeLogic.isHttpsUrl(imgUrl)) return null;
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(imgUrl);
                conn = sslHelper.openConnection(url, attempt == 0);
                if (conn.getResponseCode() == 200) {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    int total = 0;
                    try (InputStream is = conn.getInputStream()) {
                        while ((n = is.read(buf)) != -1) {
                            total += n;
                            if (total > MAX_ART_BYTES) {
                                Log.w(TAG, "Aborted media art exceeding 3 MB limit");
                                return null;
                            }
                            baos.write(buf, 0, n);
                        }
                    }
                    byte[] data = baos.toByteArray();
                    if (data.length < 128) return null;
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = SharpHomeLogic.computeInSampleSize(bounds.outWidth, bounds.outHeight, 360, 360);
                    opts.inPreferredConfig = Bitmap.Config.RGB_565;
                    return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    private void emitNowPlaying() {
        final String snapshot = cachedNowPlayingJson;
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                stateListener.onNowPlayingJsonChanged(snapshot);
            }
        });
    }
}
