package tw.rock.sharphome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Process;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pure Android MediaExtractor + MediaCodec (preferring OMX.google.* software decoders) + AudioTrack
 * local audio engine.
 *
 * Why not MediaPlayer (NuPlayer)?
 * On Sharp LC-U35T (MediaTek MT5890 Android TV 6.0.1), NuPlayer selects the vendor
 * OMX.MTK.AUDIO.DECODER.DSPMP3 codec by default, which expects MediaTek's proprietary CMPB
 * hardware pipeline and outputs zero PCM frames (silent + freezes NuPlayer.stop()).
 * Decoding via OMX.google.mp3.decoder / OMX.google.aac.decoder directly into AudioTrack
 * guarantees real audio output, instant pause/skip/stop, and zero UI/JavaBridge blocking.
 */
public class LocalAudioPlayer {
    public static final String LOCAL_AUDIO_PKG = "local.audio";
    private static final String TAG = "SharpHome";

    private final Context context;
    private final LocalMediaRepository mediaRepo;
    private final Handler uiHandler;
    private final MediaSessionMonitor.StateListener stateListener;
    private final AudioManager audioManager;
    private final Random random = new Random();

    private final Object stateLock = new Object();
    private final Object pauseLock = new Object();
    private final List<File> playlist = new ArrayList<>();
    private int currentIdx = -1;
    private int consecutiveErrors = 0;
    private final AtomicInteger playSessionSeq = new AtomicInteger(0);
    private Thread decodeThread;

    private volatile boolean active = false;
    private volatile boolean playing = false;
    private volatile boolean paused = false;
    private volatile String currentTitle = "";
    private volatile String currentArtist = "";
    private volatile String currentAlbum = "";
    private volatile long currentDurationMs = 0L;
    private volatile long lastKnownPosMs = 0L;
    private volatile long lastPosUpdatedAt = 0L;
    private volatile long mediaArtVersion = 0L;

    private final AudioManager.OnAudioFocusChangeListener focusListener = new AudioManager.OnAudioFocusChangeListener() {
        @Override
        public void onAudioFocusChange(int focusChange) {
            if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
                Log.i(TAG, "LocalAudioPlayer lost audio focus -> stopping");
                stopAndRelease();
            } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                setPausedInternal(true);
            } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
                if (active && paused) {
                    setPausedInternal(false);
                }
            }
        }
    };

    public LocalAudioPlayer(
            Context context,
            LocalMediaRepository mediaRepo,
            Handler uiHandler,
            MediaSessionMonitor.StateListener stateListener) {
        this.context = context.getApplicationContext();
        this.mediaRepo = mediaRepo;
        this.uiHandler = uiHandler;
        this.stateListener = stateListener;
        this.audioManager = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
    }

    public boolean isActive() {
        return active;
    }

    public boolean isPlaying() {
        return active && playing && !paused;
    }

    public boolean startIfAvailable() {
        if (active) {
            if (paused) {
                setPausedInternal(false);
            }
            return true;
        }
        final List<File> tracks = mediaRepo.scanLocalAudio();
        if (tracks.isEmpty()) {
            Log.i(TAG, "LocalAudioPlayer: no local MP3/audio files found");
            return false;
        }
        Collections.shuffle(tracks, random);
        synchronized (stateLock) {
            playlist.clear();
            playlist.addAll(tracks);
            currentIdx = 0;
            consecutiveErrors = 0;
            active = true;
            paused = false;
            playing = true;
        }
        Log.i(TAG, "LocalAudioPlayer: found " + tracks.size() + " local tracks, starting PCM playback");
        startCurrentTrackAsync();
        return true;
    }

    public void togglePlayPause() {
        if (!active) return;
        setPausedInternal(!paused);
    }

    public void skipNext() {
        synchronized (stateLock) {
            if (!active || playlist.isEmpty()) return;
            currentIdx = (currentIdx + 1) % playlist.size();
            consecutiveErrors = 0;
            paused = false;
            playing = true;
        }
        startCurrentTrackAsync();
    }

    public void skipPrevious() {
        synchronized (stateLock) {
            if (!active || playlist.isEmpty()) return;
            currentIdx = (currentIdx - 1 + playlist.size()) % playlist.size();
            consecutiveErrors = 0;
            paused = false;
            playing = true;
        }
        startCurrentTrackAsync();
    }

    public void stopAndRelease() {
        playSessionSeq.incrementAndGet();
        boolean wasActive;
        synchronized (stateLock) {
            wasActive = active;
            active = false;
            playing = false;
            paused = false;
            currentTitle = "";
            currentArtist = "";
            currentAlbum = "";
            currentDurationMs = 0L;
            lastKnownPosMs = 0L;
            lastPosUpdatedAt = 0L;
        }
        synchronized (pauseLock) {
            pauseLock.notifyAll();
        }
        abandonFocus();
        if (wasActive) {
            Log.i(TAG, "LocalAudioPlayer stopped");
            emitState();
        }
    }

    public void shutdown() {
        stopAndRelease();
    }

    public String getNowPlayingJson() {
        try {
            if (!active) return "{\"active\":false}";
            long pos = lastKnownPosMs;
            if (playing && !paused && lastPosUpdatedAt > 0L) {
                pos += Math.max(0L, System.currentTimeMillis() - lastPosUpdatedAt);
            }
            if (currentDurationMs > 0L && pos > currentDurationMs) {
                pos = currentDurationMs;
            }
            JSONObject o = new JSONObject();
            o.put("active", true);
            o.put("pkg", LOCAL_AUDIO_PKG);
            o.put("appName", "Local MP3");
            o.put("playing", playing && !paused);
            o.put("title", currentTitle);
            o.put("artist", currentArtist);
            o.put("album", currentAlbum);
            o.put("durationMs", Math.max(0L, currentDurationMs));
            o.put("positionMs", Math.max(0L, pos));
            o.put("ts", System.currentTimeMillis());
            File artFile = new File(context.getCacheDir(), "media_art.jpg");
            if (mediaArtVersion > 0 && artFile.exists() && artFile.length() > 512) {
                o.put("artUrl", "https://" + WallpaperRepository.LOCAL_BG_HOST + "/media_art.jpg?v=" + mediaArtVersion);
            } else {
                o.put("artUrl", "");
            }
            return o.toString();
        } catch (Exception e) {
            return "{\"active\":false}";
        }
    }

    private void setPausedInternal(boolean shouldPause) {
        synchronized (stateLock) {
            if (!active) return;
            if (shouldPause && !paused) {
                if (lastPosUpdatedAt > 0L) {
                    lastKnownPosMs += Math.max(0L, System.currentTimeMillis() - lastPosUpdatedAt);
                }
                paused = true;
                playing = false;
                lastPosUpdatedAt = System.currentTimeMillis();
            } else if (!shouldPause && paused) {
                requestFocus();
                paused = false;
                playing = true;
                lastPosUpdatedAt = System.currentTimeMillis();
            } else {
                return;
            }
        }
        synchronized (pauseLock) {
            pauseLock.notifyAll();
        }
        emitState();
    }

    private void startCurrentTrackAsync() {
        final int seq = playSessionSeq.incrementAndGet();
        final File track;
        synchronized (stateLock) {
            if (!active || playlist.isEmpty() || currentIdx < 0 || currentIdx >= playlist.size()) {
                return;
            }
            track = playlist.get(currentIdx);
            currentTitle = SharpHomeLogic.stripFileExtension(track.getName());
            currentArtist = track.getParentFile() != null ? track.getParentFile().getName() : "SD / TV";
            currentAlbum = "";
            currentDurationMs = 0L;
            lastKnownPosMs = 0L;
            lastPosUpdatedAt = System.currentTimeMillis();
            mediaArtVersion = 0L;
            paused = false;
            playing = true;
        }
        synchronized (pauseLock) {
            pauseLock.notifyAll();
        }
        requestFocus();
        emitState();

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                decodeAndPlayLoop(track, seq);
            }
        }, "SharpHomePcmDecode-" + seq);
        t.setDaemon(true);
        decodeThread = t;
        t.start();
        extractMetadataAsync(track, seq);
    }

    private void decodeAndPlayLoop(final File track, final int seq) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        MediaExtractor extractor = null;
        MediaCodec codec = null;
        AudioTrack audioTrack = null;
        boolean completedNaturally = false;

        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(track.getAbsolutePath());

            int audioTrackIndex = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrackIndex = i;
                    format = f;
                    break;
                }
            }
            if (audioTrackIndex < 0 || format == null) {
                throw new IllegalStateException("No audio track found in " + track.getName());
            }

            extractor.selectTrack(audioTrackIndex);
            String mime = format.getString(MediaFormat.KEY_MIME);
            int sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            long durationUs = format.containsKey(MediaFormat.KEY_DURATION)
                    ? format.getLong(MediaFormat.KEY_DURATION) : 0L;

            if (durationUs > 0L) {
                synchronized (stateLock) {
                    if (seq == playSessionSeq.get() && active) {
                        currentDurationMs = durationUs / 1000L;
                    }
                }
                emitState();
            }

            codec = createSoftwarePreferredDecoder(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            audioTrack = createAudioTrack(sampleRate, channels);
            audioTrack.play();

            Log.i(TAG, "LocalAudioPlayer playing: " + track.getName()
                    + " [codec=" + codec.getName() + ", " + sampleRate + "Hz, " + channels + "ch]");

            synchronized (stateLock) {
                consecutiveErrors = 0;
            }

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            byte[] pcmScratch = new byte[16384];
            boolean inputDone = false;
            boolean outputDone = false;
            boolean trackWasPaused = false;
            long lastStateSyncAt = System.currentTimeMillis();

            while (!outputDone && seq == playSessionSeq.get() && active) {
                // Handle pause cleanly with zero busy-wait
                if (paused) {
                    if (!trackWasPaused && audioTrack != null) {
                        try { audioTrack.pause(); } catch (Exception ignored) {}
                        trackWasPaused = true;
                    }
                    synchronized (pauseLock) {
                        if (paused && seq == playSessionSeq.get() && active) {
                            try { pauseLock.wait(200); } catch (InterruptedException ignored) {}
                        }
                    }
                    continue;
                } else if (trackWasPaused && audioTrack != null) {
                    try { audioTrack.play(); } catch (Exception ignored) {}
                    trackWasPaused = false;
                }

                // Feed compressed frame into decoder
                if (!inputDone) {
                    int inIndex = codec.dequeueInputBuffer(10000);
                    if (inIndex >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIndex);
                        if (inBuf != null) {
                            inBuf.clear();
                            int sampleSize = extractor.readSampleData(inBuf, 0);
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone = true;
                            } else {
                                long ptsUs = extractor.getSampleTime();
                                codec.queueInputBuffer(inIndex, 0, sampleSize, Math.max(0L, ptsUs), 0);
                                extractor.advance();
                            }
                        }
                    }
                }

                // Drain decoded 16-bit PCM into AudioTrack
                int outIndex = codec.dequeueOutputBuffer(info, 10000);
                if (outIndex >= 0) {
                    if (info.size > 0 && seq == playSessionSeq.get() && active) {
                        ByteBuffer outBuf = codec.getOutputBuffer(outIndex);
                        if (outBuf != null) {
                            outBuf.position(info.offset);
                            outBuf.limit(info.offset + info.size);
                            if (pcmScratch.length < info.size) {
                                pcmScratch = new byte[info.size];
                            }
                            outBuf.get(pcmScratch, 0, info.size);
                            if (audioTrack != null) {
                                int offset = 0;
                                while (offset < info.size && seq == playSessionSeq.get() && active && !paused) {
                                    int written = audioTrack.write(pcmScratch, offset, info.size - offset);
                                    if (written <= 0) break;
                                    offset += written;
                                }
                            }
                        }
                        if (info.presentationTimeUs >= 0L) {
                            lastKnownPosMs = info.presentationTimeUs / 1000L;
                            lastPosUpdatedAt = System.currentTimeMillis();
                            if (lastPosUpdatedAt - lastStateSyncAt >= 5000L) {
                                lastStateSyncAt = lastPosUpdatedAt;
                                emitState();
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                        completedNaturally = true;
                    }
                } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat outFmt = codec.getOutputFormat();
                    int newRate = outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                            ? outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : sampleRate;
                    int newCh = outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                            ? outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : channels;
                    if (newRate != sampleRate || newCh != channels) {
                        sampleRate = newRate;
                        channels = newCh;
                        Log.i(TAG, "LocalAudioPlayer output format changed -> " + sampleRate + "Hz, " + channels + "ch");
                        releaseAudioTrackQuietly(audioTrack);
                        audioTrack = createAudioTrack(sampleRate, channels);
                        if (!paused) audioTrack.play();
                    }
                }
            }
        } catch (Throwable t) {
            if (seq == playSessionSeq.get() && active) {
                Log.e(TAG, "LocalAudioPlayer decode error on " + track.getName(), t);
                handleTrackError(seq);
                return;
            }
        } finally {
            releaseAudioTrackQuietly(audioTrack);
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) {}
                try { codec.release(); } catch (Exception ignored) {}
            }
            if (extractor != null) {
                try { extractor.release(); } catch (Exception ignored) {}
            }
        }

        if (completedNaturally && seq == playSessionSeq.get() && active) {
            uiHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (seq == playSessionSeq.get() && active) {
                        skipNext();
                    }
                }
            });
        }
    }

    private MediaCodec createSoftwarePreferredDecoder(String mime) throws Exception {
        String googleMatch = null;
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.ALL_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) continue;
                String name = info.getName();
                String low = name.toLowerCase(Locale.US);
                boolean isSoftware = low.startsWith("omx.google.") || low.startsWith("c2.android.");
                if (!isSoftware) continue;
                for (String type : info.getSupportedTypes()) {
                    if (type.equalsIgnoreCase(mime)) {
                        googleMatch = name;
                        break;
                    }
                }
                if (googleMatch != null) break;
            }
        } catch (Exception e) {
            Log.w(TAG, "MediaCodecList lookup warning", e);
        }
        if (googleMatch != null) {
            return MediaCodec.createByCodecName(googleMatch);
        }
        return MediaCodec.createDecoderByType(mime);
    }

    private AudioTrack createAudioTrack(int sampleRate, int channels) {
        int chConfig = (channels == 1) ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int minBuf = AudioTrack.getMinBufferSize(sampleRate, chConfig, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) minBuf = 8192;
        int bufBytes = Math.max(minBuf * 2, 16384);
        AudioTrack at = new AudioTrack(
                AudioManager.STREAM_MUSIC,
                sampleRate,
                chConfig,
                AudioFormat.ENCODING_PCM_16BIT,
                bufBytes,
                AudioTrack.MODE_STREAM);
        at.setStereoVolume(1.0f, 1.0f);
        return at;
    }

    private void releaseAudioTrackQuietly(AudioTrack at) {
        if (at == null) return;
        try { at.pause(); } catch (Exception ignored) {}
        try { at.flush(); } catch (Exception ignored) {}
        try { at.stop(); } catch (Exception ignored) {}
        try { at.release(); } catch (Exception ignored) {}
    }

    private void handleTrackError(final int seq) {
        if (seq != playSessionSeq.get() || !active) return;
        boolean shouldStop;
        synchronized (stateLock) {
            consecutiveErrors++;
            shouldStop = consecutiveErrors >= Math.min(5, Math.max(1, playlist.size()));
            if (!shouldStop && !playlist.isEmpty()) {
                currentIdx = (currentIdx + 1) % playlist.size();
            }
        }
        if (shouldStop) {
            stopAndRelease();
        } else {
            uiHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (seq == playSessionSeq.get() && active) {
                        startCurrentTrackAsync();
                    }
                }
            });
        }
    }

    private void extractMetadataAsync(final File track, final int seq) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                try {
                    mmr.setDataSource(track.getAbsolutePath());
                    if (seq != playSessionSeq.get() || !active) return;

                    String t = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                    String a = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
                    String al = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
                    synchronized (stateLock) {
                        if (seq != playSessionSeq.get() || !active) return;
                        if (t != null && !t.trim().isEmpty()) currentTitle = t.trim();
                        if (a != null && !a.trim().isEmpty()) currentArtist = a.trim();
                        if (al != null && !al.trim().isEmpty()) currentAlbum = al.trim();
                    }

                    byte[] artBytes = mmr.getEmbeddedPicture();
                    File target = new File(context.getCacheDir(), "media_art.jpg");
                    if (artBytes != null && artBytes.length > 256 && artBytes.length <= 3 * 1024 * 1024) {
                        BitmapFactory.Options b = new BitmapFactory.Options();
                        b.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(artBytes, 0, artBytes.length, b);
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inSampleSize = SharpHomeLogic.computeInSampleSize(b.outWidth, b.outHeight, 360, 360);
                        o.inPreferredConfig = Bitmap.Config.RGB_565;
                        Bitmap src = BitmapFactory.decodeByteArray(artBytes, 0, artBytes.length, o);
                        if (src != null) {
                            Bitmap scaled = Bitmap.createScaledBitmap(src, 180, 180, true);
                            File tmp = new File(context.getCacheDir(), "media_art.jpg.tmp");
                            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                                scaled.compress(Bitmap.CompressFormat.JPEG, 86, fos);
                                fos.flush();
                            }
                            if (scaled != src) scaled.recycle();
                            src.recycle();
                            if (tmp.length() > 512) {
                                if (target.exists()) target.delete();
                                if (tmp.renameTo(target)) {
                                    mediaArtVersion = System.currentTimeMillis();
                                }
                            } else {
                                tmp.delete();
                            }
                        }
                    } else if (target.exists()) {
                        target.delete();
                    }
                    if (seq == playSessionSeq.get() && active) emitState();
                } catch (Throwable ignored) {
                } finally {
                    try { mmr.release(); } catch (Exception ignored) {}
                }
            }
        }).start();
    }

    private void requestFocus() {
        if (audioManager != null) {
            try {
                audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            } catch (Exception ignored) {}
        }
    }

    private void abandonFocus() {
        if (audioManager != null) {
            try {
                audioManager.abandonAudioFocus(focusListener);
            } catch (Exception ignored) {}
        }
    }

    private void emitState() {
        final String snapshot = getNowPlayingJson();
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                stateListener.onNowPlayingJsonChanged(snapshot);
            }
        });
    }
}
