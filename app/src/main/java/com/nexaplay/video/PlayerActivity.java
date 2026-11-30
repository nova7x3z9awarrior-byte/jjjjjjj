package com.nexaplay.video;

import android.app.Dialog;
import android.app.PictureInPictureParams;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.Rational;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.ScaleGestureDetector;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.interfaces.IVLCVout;
import org.videolan.libvlc.util.VLCVideoLayout;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PlayerActivity extends AppCompatActivity implements PlayerDialogsHelper.Host {
    private LibVLC mLibVLC;
    private MediaPlayer mMediaPlayer;
    private IMedia mCurrentMedia;
    private VLCVideoLayout mVideoLayout;
    private PrefsManager prefs;
    private VaultManager vaultManager;

    private RelativeLayout controlsOverlay, lockOverlay;
    private LinearLayout topArea, topHudPill, seekHudContainer, audioStageOverlay;
    private View nightOverlay;
    private TextView tvTitle, tvCurrentTime, tvRemainingTime, tvGestureHud, tvFastBadge, tvAbBadge;
    private TextView tvTopHudPercent, tvSeekTarget, tvSeekDelta, tvLeftSeekHud, tvRightSeekHud;
    private TextView tvAudioStageTitle, tvAudioStageMeta;
    private ImageView btnPlayPause, btnLockScreen, btnUnlock, ivTopHudIcon, btnBgPlay, btnMute, ivAudioStageIcon;
    private SeekBar seekBar;

    private boolean isLocked = false, kidsLock = false, isBgPlay = false, isNightMode = false, isMirrored = false;
    private boolean isMuted = false, isDraggingSeek = false, isLongPressing = false, pendingResumeApplied = false;
    private boolean sleepAtEnd = false, sleepAtQueueEnd = false;
    private boolean isModalOpen = false, hasStartedPlayback = false, volumeRampDone = false, surfacesCreated = false;
    private boolean audioTrackWarmedUp = false, voutReceived = false, fallbackAttempted = false, autoLangApplied = false;
    private int modalToken = 0;
    private long pendingResumeMs = 0, abPointA = -1, abPointB = -1, audioDelayMs = 0, subDelayMs = 0, totalLen = 0;
    private long lastSwitchAtMs = 0, dblTapAccumMs = 0, dblTapExpireAt = 0;
    private int dblTapDir = 0, playbackSeq = 0, audioSessionId = 0;
    private int decoderMode = 0, activeDecoder = 0, repeatMode = 0, ratioMode = 0, volumeBoost = 100, eqPresetIndex = 0, videoRotationDeg = 0;
    private float zoomScale = 1.0f, currentSpeed = 1.0f;
    private File tempVaultFile = null, tempSubFile = null, tempIntentVideoFile = null;
    private VideoItem activeVaultItem = null;
    private MediaProbeHelper.ProbeInfo currentProbe = null;

    private AudioManager.OnAudioFocusChangeListener focusListener;
    private MediaSession mediaSession;
    private boolean noisyReceiverRegistered = false;
    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent != null ? intent.getAction() : null)) {
                if (prefs != null && prefs.isPauseOnNoisy() && mMediaPlayer != null && mMediaPlayer.isPlaying()) {
                    mMediaPlayer.pause();
                    if (btnPlayPause != null) btnPlayPause.setImageResource(R.drawable.ic_play);
                    updateMediaSessionState(PlaybackState.STATE_PAUSED);
                    showHud("Headphones disconnected — Paused");
                }
            }
        }
    };

    private final ExecutorService playerBgExec = Executors.newSingleThreadExecutor();
    private final Handler volumeRampHandler = new Handler(Looper.getMainLooper());
    private final SeekCoordinator seekCoordinator = new SeekCoordinator();
    private Runnable pendingPlayStartRun = null;
    private final Runnable seekFlushRun = this::flushPendingSeek;
    private final Runnable hwFallbackWatchdogRun = this::checkHwFallbackWatchdog;

    private final IVLCVout.Callback vlcVoutCallback = new IVLCVout.Callback() {
        @Override public void onSurfacesCreated(IVLCVout vlcVout) {
            surfacesCreated = true;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed() && pendingPlayStartRun != null) {
                    pendingPlayStartRun.run();
                }
            });
        }

        @Override public void onSurfacesDestroyed(IVLCVout vlcVout) {
            surfacesCreated = false;
        }
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideUnlockRun = () -> {
        if (!isFinishing() && !isDestroyed() && btnUnlock != null && isLocked) {
            btnUnlock.setVisibility(View.GONE);
        }
    };
    private final Runnable hideRun = () -> {
        if (!isFinishing() && !isDestroyed() && !isModalOpen && controlsOverlay != null && mMediaPlayer != null && mMediaPlayer.isPlaying()) {
            controlsOverlay.setVisibility(View.GONE);
            hideSystemUI();
        }
    };
    private final Runnable hideHudRun = () -> {
        if (!isDestroyed()) {
            topHudPill.setVisibility(View.GONE);
            seekHudContainer.setVisibility(View.GONE);
            tvGestureHud.setVisibility(View.GONE);
            tvLeftSeekHud.setVisibility(View.GONE);
            tvRightSeekHud.setVisibility(View.GONE);
        }
    };
    private final Runnable sleepStopRun = () -> {
        if (mMediaPlayer != null && mMediaPlayer.isPlaying()) {
            mMediaPlayer.pause();
        }
        updateMediaSessionState(PlaybackState.STATE_PAUSED);
        if (btnPlayPause != null) btnPlayPause.setImageResource(R.drawable.ic_play);
        if (prefs != null && prefs.getSleepTimerAction() == 1) {
            finish();
        } else {
            showHud("Sleep Timer Paused Playback");
            showControls();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        setContentView(R.layout.activity_player);

        prefs = new PrefsManager(this);
        vaultManager = new VaultManager(this);
        decoderMode = prefs.getDecoderMode();
        volumeBoost = prefs.getDefaultVolumeBoost();
        eqPresetIndex = prefs.getEqPresetIndex();
        isBgPlay = prefs.isBgAudioDefault() || PlaylistHolder.startInBg;
        currentSpeed = prefs.getDefaultSpeed();
        if (prefs.isKidLockDefault()) {
            isLocked = true;
            kidsLock = true;
        }

        mVideoLayout = findViewById(R.id.vlcVideoLayout);
        audioStageOverlay = findViewById(R.id.audioStageOverlay);
        ivAudioStageIcon = findViewById(R.id.ivAudioStageIcon);
        tvAudioStageTitle = findViewById(R.id.tvAudioStageTitle);
        tvAudioStageMeta = findViewById(R.id.tvAudioStageMeta);
        nightOverlay = findViewById(R.id.nightOverlay);
        controlsOverlay = findViewById(R.id.controlsOverlay);
        lockOverlay = findViewById(R.id.lockOverlay);
        topArea = findViewById(R.id.topArea);
        topHudPill = findViewById(R.id.topHudPill);
        tvTopHudPercent = findViewById(R.id.tvTopHudPercent);
        ivTopHudIcon = findViewById(R.id.ivTopHudIcon);
        seekHudContainer = findViewById(R.id.seekHudContainer);
        tvSeekTarget = findViewById(R.id.tvSeekTarget);
        tvSeekDelta = findViewById(R.id.tvSeekDelta);
        tvLeftSeekHud = findViewById(R.id.tvLeftSeekHud);
        tvRightSeekHud = findViewById(R.id.tvRightSeekHud);
        tvTitle = findViewById(R.id.tvPlayerTitle);
        tvCurrentTime = findViewById(R.id.tvCurrentTime);
        tvRemainingTime = findViewById(R.id.tvRemainingTime);
        tvGestureHud = findViewById(R.id.tvGestureHud);
        tvFastBadge = findViewById(R.id.tvFastBadge);
        tvAbBadge = findViewById(R.id.tvAbBadge);
        btnPlayPause = findViewById(R.id.btnPlayPause);
        btnLockScreen = findViewById(R.id.btnLockScreen);
        btnUnlock = findViewById(R.id.btnUnlock);
        btnBgPlay = findViewById(R.id.btnBgPlay);
        btnMute = findViewById(R.id.btnMute);
        seekBar = findViewById(R.id.seekBar);

        int ac = prefs.getAccentColor();
        tvFastBadge.setTextColor(ac);
        tvAbBadge.setTextColor(ac);
        if (ivAudioStageIcon != null) ivAudioStageIcon.setImageTintList(ColorStateList.valueOf(ac));
        seekBar.setProgressTintList(ColorStateList.valueOf(ac));
        seekBar.setThumbTintList(ColorStateList.valueOf(ac));

        WindowInsetsControllerCompat ic = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (ic != null) {
            ic.setAppearanceLightStatusBars(false);
            ic.setAppearanceLightNavigationBars(false);
        }
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);

        ViewCompat.setOnApplyWindowInsetsListener(controlsOverlay, (v, insets) -> {
            Insets sys = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(sys.left, 0, sys.right, sys.bottom);
            if (lockOverlay != null) {
                lockOverlay.setPadding(sys.left, 0, sys.right, sys.bottom);
            }
            if (topArea != null) {
                topArea.setPadding(0, Math.max(UiHelper.dp(this, 6), sys.top), 0, 0);
            }
            if (topHudPill != null) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) topHudPill.getLayoutParams();
                int desiredTop = Math.max(UiHelper.dp(this, 16), sys.top + UiHelper.dp(this, 4));
                if (lp.topMargin != desiredTop) {
                    lp.topMargin = desiredTop;
                    topHudPill.setLayoutParams(lp);
                }
            }
            return insets;
        });
        showSystemBars();

        initAudioSessionAndWarmup();
        handleLaunchIntent(getIntent());

        if (!createVlcEngine()) {
            finish();
            return;
        }

        setupMediaSession();
        registerNoisyReceiver();
        updateBgPlayTint();
        setupButtons();
        setupGestures();

        if (prefs.isAudioFocus()) {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) {
                focusListener = fc -> {
                    if (fc == AudioManager.AUDIOFOCUS_LOSS && mMediaPlayer != null && mMediaPlayer.isPlaying()) {
                        mMediaPlayer.pause();
                        updateMediaSessionState(PlaybackState.STATE_PAUSED);
                    }
                };
                am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            }
        }

        if (isLocked) {
            controlsOverlay.setVisibility(View.GONE);
            hideSystemUI();
            showUnlockBtnTemporarily();
        }

        playCurrentIndex();
    }

    private void initAudioSessionAndWarmup() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null && audioSessionId <= 0) {
            try {
                audioSessionId = am.generateAudioSessionId();
            } catch (Exception ignored) {
                audioSessionId = 0;
            }
        }
        if (prefs.getAudioOutputMode() != 1 && !audioTrackWarmedUp) {
            audioTrackWarmedUp = true;
            final int sid = audioSessionId;
            playerBgExec.execute(() -> warmUpAudioTrackSilent(sid));
        }
    }

    /**
     * Eliminates the hardware DSP / AudioTrack initialization click ("thak") on Android devices
     * by pre-warming the audio session with 140ms of zero PCM before LibVLC renders real audio.
     */
    private static void warmUpAudioTrackSilent(int sessionId) {
        AudioTrack track = null;
        try {
            int sampleRate = 48000;
            int minBuf = AudioTrack.getMinBufferSize(
                    sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            int bufSize = Math.max(minBuf, sampleRate * 4 / 10);
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build();
            AudioFormat fmt = new AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build();
            AudioTrack.Builder tb = new AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufSize);
            if (sessionId > 0) tb.setSessionId(sessionId);
            track = tb.build();
            if (track.getState() == AudioTrack.STATE_INITIALIZED) {
                byte[] silence = new byte[Math.min(bufSize, 26880)];
                track.setVolume(0f);
                track.play();
                track.write(silence, 0, silence.length);
                track.stop();
            }
        } catch (Throwable ignored) {
        } finally {
            if (track != null) {
                try { track.release(); } catch (Exception ignored) {}
            }
        }
    }

    private ArrayList<String> buildLibVlcOptions() {
        ArrayList<String> opts = new ArrayList<>();
        int aout = prefs.getAudioOutputMode();
        if (aout == 1) {
            opts.add("--aout=opensles");
        } else {
            opts.add("--aout=android_audiotrack");
            if (audioSessionId > 0) {
                opts.add("--audiotrack-session-id=" + audioSessionId);
            }
        }
        opts.add("--file-caching=450");
        opts.add("--network-caching=800");
        opts.add("--input-fast-seek");
        opts.add("--no-stats");
        opts.add("--no-video-title-show");
        opts.add("--subsdec-encoding=" + prefs.getSubEncoding());
        if (prefs.isStereoMono()) opts.add("--stereo-mode=4");

        // Subtitle Styling
        opts.add("--freetype-fontsize=" + prefs.getSubSize());
        opts.add("--freetype-color=" + prefs.getSubColor());
        opts.add("--freetype-background-color=0");
        opts.add("--freetype-background-opacity=" + prefs.getSubBgOpacity());
        opts.add("--freetype-outline-thickness=" + prefs.getSubOutlineThickness());
        opts.add("--freetype-shadow-opacity=" + (prefs.isSubShadowEnabled() ? 160 : 0));
        if (prefs.isSubBold()) opts.add("--freetype-bold");
        opts.add("--sub-margin=" + prefs.getSubBottomMargin());

        // Preferred Languages
        String alang = prefs.getPreferredAudioLang().trim();
        if (!alang.isEmpty()) opts.add("--audio-language=" + alang);
        String slang = prefs.getPreferredSubLang().trim();
        if (!slang.isEmpty()) opts.add("--sub-language=" + slang);

        // Video Filters (only attached when user requests non-default adjustments / deinterlace)
        boolean hasColor = Math.abs(prefs.getVideoBrightness() - 1.0f) > 0.02f
                || Math.abs(prefs.getVideoContrast() - 1.0f) > 0.02f
                || Math.abs(prefs.getVideoSaturation() - 1.0f) > 0.02f
                || Math.abs(prefs.getVideoHue()) > 1.0f
                || Math.abs(prefs.getVideoGamma() - 1.0f) > 0.02f;
        if (hasColor) {
            opts.add("--video-filter=adjust");
            opts.add("--brightness=" + String.format(Locale.US, "%.2f", prefs.getVideoBrightness()));
            opts.add("--contrast=" + String.format(Locale.US, "%.2f", prefs.getVideoContrast()));
            opts.add("--saturation=" + String.format(Locale.US, "%.2f", prefs.getVideoSaturation()));
            opts.add("--hue=" + String.format(Locale.US, "%.0f", prefs.getVideoHue()));
            opts.add("--gamma=" + String.format(Locale.US, "%.2f", prefs.getVideoGamma()));
        }
        int deint = prefs.getDeinterlaceMode();
        if (deint == 1) opts.add("--deinterlace=-1");
        else if (deint == 2) opts.add("--deinterlace=1");
        return opts;
    }

    private boolean createVlcEngine() {
        try {
            mLibVLC = new LibVLC(this, buildLibVlcOptions());
            mMediaPlayer = new MediaPlayer(mLibVLC);
            mMediaPlayer.getVLCVout().addCallback(vlcVoutCallback);
            mMediaPlayer.attachViews(mVideoLayout, null, true, false);
            mVideoLayout.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                int newW = r - l, newH = b - t;
                if (newW != (or - ol) || newH != (ob - ot)) {
                    if (mMediaPlayer != null && surfacesCreated) {
                        if (newW > 0 && newH > 0) {
                            mMediaPlayer.getVLCVout().setWindowSize(newW, newH);
                        }
                        mMediaPlayer.updateVideoSurfaces();
                        if (ratioMode == 7 && newW > 0 && newH > 0) {
                            mMediaPlayer.setAspectRatio(newW + ":" + newH);
                        }
                        applyVideoTransform();
                    }
                    if (pendingPlayStartRun != null) {
                        pendingPlayStartRun.run();
                    }
                }
            });
            return true;
        } catch (Throwable t) {
            Toast.makeText(this, "Player error: " + t.getMessage(), Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void rebuildLibVlcAndResume(String hudNotice) {
        if (PlaylistHolder.currentList == null || PlaylistHolder.currentList.isEmpty()) return;
        long savedPos = mMediaPlayer != null
                ? seekCoordinator.getAnchorTime(mMediaPlayer.getTime(), SystemClock.elapsedRealtime())
                : 0L;
        playbackSeq++;
        pendingPlayStartRun = null;
        surfacesCreated = false;
        handler.removeCallbacks(hwFallbackWatchdogRun);
        volumeRampHandler.removeCallbacksAndMessages(null);

        try {
            if (mMediaPlayer != null) {
                mMediaPlayer.setVolume(0);
                mMediaPlayer.stop();
                mMediaPlayer.getVLCVout().removeCallback(vlcVoutCallback);
                if (mMediaPlayer.getVLCVout().areViewsAttached()) {
                    mMediaPlayer.detachViews();
                }
                mMediaPlayer.release();
                mMediaPlayer = null;
            }
            if (mCurrentMedia != null) {
                mCurrentMedia.release();
                mCurrentMedia = null;
            }
            if (mLibVLC != null) {
                mLibVLC.release();
                mLibVLC = null;
            }
        } catch (Exception ignored) {}
        hasStartedPlayback = false;
        if (!createVlcEngine()) {
            finish();
            return;
        }
        VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
        if (savedPos > 1000L && !cur.isVaultItem && cur.path != null) {
            prefs.savePosition(cur.path, savedPos);
        }
        playCurrentIndex();
        if (savedPos > 1000L) {
            pendingResumeMs = savedPos;
            pendingResumeApplied = false;
        }
        if (hudNotice != null && !hudNotice.isEmpty()) showHud(hudNotice);
    }

    private void setupMediaSession() {
        try {
            mediaSession = new MediaSession(this, "SuiiPlayerSession");
            mediaSession.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() {
                    if (mMediaPlayer != null && !mMediaPlayer.isPlaying()) {
                        mMediaPlayer.play();
                        btnPlayPause.setImageResource(R.drawable.ic_pause);
                        updateMediaSessionState(PlaybackState.STATE_PLAYING);
                    }
                }
                @Override public void onPause() {
                    if (mMediaPlayer != null && mMediaPlayer.isPlaying()) {
                        mMediaPlayer.pause();
                        btnPlayPause.setImageResource(R.drawable.ic_play);
                        updateMediaSessionState(PlaybackState.STATE_PAUSED);
                    }
                }
                @Override public void onSkipToNext() { switchNextVideo(); }
                @Override public void onSkipToPrevious() { switchPrevVideo(); }
                @Override public void onFastForward() { stepSeekBy(prefs.getSeekSec() * 1000L); }
                @Override public void onRewind() { stepSeekBy(-prefs.getSeekSec() * 1000L); }
                @Override public void onSeekTo(long pos) { seekToPosition(pos); }
            });
            mediaSession.setActive(true);
        } catch (Exception ignored) {}
    }

    private void updateMediaSessionState(int state) {
        if (mediaSession == null) return;
        try {
            long pos = mMediaPlayer != null ? Math.max(0L, mMediaPlayer.getTime()) : 0L;
            PlaybackState ps = new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                            | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                            | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_SEEK_TO)
                    .setState(state, pos, currentSpeed)
                    .build();
            mediaSession.setPlaybackState(ps);
        } catch (Exception ignored) {}
    }

    private void updateMediaSessionMetadata(VideoItem item) {
        if (mediaSession == null || item == null) return;
        try {
            MediaMetadata md = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, item.title != null ? item.title : "Media")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, item.folderName != null ? item.folderName : "Suii Player")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, Math.max(totalLen, item.duration))
                    .build();
            mediaSession.setMetadata(md);
        } catch (Exception ignored) {}
    }

    private void registerNoisyReceiver() {
        if (noisyReceiverRegistered) return;
        try {
            IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(noisyReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(noisyReceiver, f);
            }
            noisyReceiverRegistered = true;
        } catch (Exception ignored) {}
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunchIntent(intent);
        playCurrentIndex();
    }

    private void handleLaunchIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && data != null) {
            VideoItem ext = new VideoItem();
            ext.title = resolveDisplayName(data);
            String type = intent.getType();
            if (type != null && type.startsWith("audio/")) ext.isAudioOnly = true;
            if ("content".equalsIgnoreCase(data.getScheme())) {
                File copied = copyUriToCache(data, "ext_media_" + System.currentTimeMillis() + "_" + ext.title);
                if (copied != null) {
                    if (tempIntentVideoFile != null && tempIntentVideoFile.exists()) tempIntentVideoFile.delete();
                    tempIntentVideoFile = copied;
                    ext.path = copied.getAbsolutePath();
                } else {
                    ext.path = data.toString();
                }
            } else if ("file".equalsIgnoreCase(data.getScheme()) && data.getPath() != null) {
                ext.path = data.getPath();
            } else {
                ext.path = data.toString();
            }
            PlaylistHolder.currentList = new ArrayList<>();
            PlaylistHolder.currentList.add(ext);
            PlaylistHolder.currentIndex = 0;
        } else if (PlaylistHolder.currentList.isEmpty() && intent.hasExtra("fallback_path")) {
            VideoItem fb = new VideoItem();
            fb.path = intent.getStringExtra("fallback_path");
            fb.title = intent.getStringExtra("fallback_title");
            PlaylistHolder.currentList.add(fb);
            PlaylistHolder.currentIndex = 0;
        }
    }

    private String resolveDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Exception ignored) {}
        String last = uri.getLastPathSegment();
        return last != null && !last.isEmpty() ? last : "Media";
    }

    private File copyUriToCache(Uri uri, String fileName) {
        File out = new File(getCacheDir(), fileName.replaceAll("[^a-zA-Z0-9._-]", "_"));
        try (InputStream in = getContentResolver().openInputStream(uri); FileOutputStream fos = new FileOutputStream(out)) {
            if (in == null) return null;
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) fos.write(buf, 0, n);
            return out;
        } catch (Exception e) {
            out.delete();
            return null;
        }
    }

    private void updateBgPlayTint() {
        if (btnBgPlay != null) {
            btnBgPlay.setImageTintList(isBgPlay ? ColorStateList.valueOf(prefs.getAccentColor()) : null);
            btnBgPlay.setAlpha(1.0f);
        }
    }

    private void updateAbBadge() {
        if (tvAbBadge == null) return;
        if (abPointA >= 0 && abPointB > abPointA) {
            tvAbBadge.setText("A-B Loop: " + fmt(abPointA) + " → " + fmt(abPointB));
            tvAbBadge.setVisibility(View.VISIBLE);
        } else if (abPointA >= 0) {
            tvAbBadge.setText("Point A: " + fmt(abPointA) + " (Set B)");
            tvAbBadge.setVisibility(View.VISIBLE);
        } else {
            tvAbBadge.setVisibility(View.GONE);
        }
    }

    private void syncMuteUiOnly() {
        if (btnMute != null) {
            btnMute.setImageResource(isMuted ? R.drawable.ic_mute : R.drawable.ic_volume);
            btnMute.setImageTintList(isMuted ? ColorStateList.valueOf(prefs.getAccentColor()) : null);
            btnMute.setAlpha(1.0f);
        }
    }

    private void rampVolumeIn(final int seq) {
        volumeRampHandler.removeCallbacksAndMessages(null);
        if (mMediaPlayer == null || isMuted) {
            if (mMediaPlayer != null) mMediaPlayer.setVolume(0);
            return;
        }
        final int target = volumeBoost;
        if (!prefs.isStartupFadeEnabled()) {
            volumeRampHandler.postDelayed(() -> {
                if (!isFinishing() && !isDestroyed() && mMediaPlayer != null && seq == playbackSeq && !isMuted) {
                    mMediaPlayer.setVolume(target);
                }
            }, 75L);
            return;
        }
        // Hold silent past initial audio frame decode (75ms), then cubic ramp up to target (155ms total)
        final float[] curve = {0.03f, 0.08f, 0.16f, 0.27f, 0.42f, 0.58f, 0.74f, 0.88f, 0.96f, 1.0f};
        final int[] delays = {75, 90, 106, 122, 139, 156, 174, 192, 210, 230};
        for (int i = 0; i < curve.length; i++) {
            final int v = Math.round(target * curve[i]);
            volumeRampHandler.postDelayed(() -> {
                if (!isFinishing() && !isDestroyed() && mMediaPlayer != null && seq == playbackSeq && !isMuted) {
                    mMediaPlayer.setVolume(v);
                }
            }, delays[i]);
        }
    }

    private void applyMuteState() {
        volumeRampHandler.removeCallbacksAndMessages(null);
        if (mMediaPlayer != null) {
            mMediaPlayer.setVolume(isMuted ? 0 : volumeBoost);
        }
        syncMuteUiOnly();
    }

    private String resolveFolderName(VideoItem item) {
        if (item == null) return null;
        if (item.folderName != null && !item.folderName.isEmpty()) return item.folderName;
        if (item.path == null || item.path.startsWith("content://")) return null;
        File parent = new File(item.path).getParentFile();
        return parent != null ? parent.getName() : null;
    }

    private Boolean applyResolvedOrientation(VideoItem item) {
        if (item != null && item.isAudioOnly) {
            if (getRequestedOrientation() != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            }
            return null;
        }
        int om = prefs.getOrientationMode();
        if (om == 1) {
            if (getRequestedOrientation() != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            }
            return Boolean.FALSE;
        }
        if (om == 2) {
            if (getRequestedOrientation() != ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
            }
            return Boolean.TRUE;
        }
        if (om == 3) {
            if (getRequestedOrientation() != ActivityInfo.SCREEN_ORIENTATION_SENSOR) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
            }
            return null;
        }
        if (item != null && item.width > 0 && item.height > 0) {
            boolean portrait = item.height > item.width;
            int targetOrient = portrait
                    ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
            if (getRequestedOrientation() != targetOrient) {
                setRequestedOrientation(targetOrient);
            }
            return portrait;
        }
        return null;
    }

    private void updateAudioStageUi(VideoItem item, MediaProbeHelper.ProbeInfo probe) {
        boolean audioOnly = (item != null && item.isAudioOnly) || (probe != null && probe.isAudioOnly());
        if (audioStageOverlay == null) return;
        if (!audioOnly) {
            audioStageOverlay.setVisibility(View.GONE);
            return;
        }
        audioStageOverlay.setVisibility(View.VISIBLE);
        tvAudioStageTitle.setText(item != null && item.title != null ? item.title : "Audio Track");
        StringBuilder meta = new StringBuilder();
        String ac = probe != null && !probe.audioCodec.isEmpty() ? probe.audioCodec
                : (item != null && item.audioCodec != null && !item.audioCodec.isEmpty() ? item.audioCodec : "Audio");
        meta.append(ac);
        int sr = probe != null && probe.audioSampleRate > 0 ? probe.audioSampleRate : (item != null ? item.audioSampleRate : 0);
        int ch = probe != null && probe.audioChannels > 0 ? probe.audioChannels : (item != null ? item.audioChannels : 0);
        int br = probe != null && probe.bitrate > 0 ? probe.bitrate : (item != null ? item.bitrate : 0);
        if (sr > 0) meta.append(" • ").append(String.format(Locale.US, "%.1f kHz", sr / 1000f));
        if (ch > 0) meta.append(" • ").append(ch == 2 ? "Stereo" : ch == 1 ? "Mono" : (ch + "ch"));
        if (br > 0) meta.append(" • ").append(br / 1000).append(" kbps");
        tvAudioStageMeta.setText(meta.toString());
    }

    private void hideSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    private void showSystemBars() {
        boolean showClock = prefs == null || prefs.isShowPlayerClock();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                if (showClock) c.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                else {
                    c.hide(WindowInsets.Type.statusBars());
                    c.show(WindowInsets.Type.navigationBars());
                }
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
            if (!showClock) flags |= View.SYSTEM_UI_FLAG_FULLSCREEN;
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }

    @Override
    public int beginModal() {
        handler.removeCallbacks(hideRun);
        handler.removeCallbacks(hideHudRun);
        isModalOpen = true;
        if (controlsOverlay != null) controlsOverlay.setVisibility(View.GONE);
        if (topHudPill != null) topHudPill.setVisibility(View.GONE);
        if (seekHudContainer != null) seekHudContainer.setVisibility(View.GONE);
        if (tvGestureHud != null) tvGestureHud.setVisibility(View.GONE);
        if (tvLeftSeekHud != null) tvLeftSeekHud.setVisibility(View.GONE);
        if (tvRightSeekHud != null) tvRightSeekHud.setVisibility(View.GONE);
        hideSystemUI();
        return ++modalToken;
    }

    @Override
    public void endModal(int token) {
        if (token != modalToken) return;
        isModalOpen = false;
        if (isFinishing() || isDestroyed()) return;
        if (mMediaPlayer != null && !mMediaPlayer.isPlaying() && !isLocked) {
            showControls();
        } else {
            if (controlsOverlay != null) controlsOverlay.setVisibility(View.GONE);
            hideSystemUI();
        }
    }

    private void playCurrentIndex() {
        if (PlaylistHolder.currentList == null || PlaylistHolder.currentList.isEmpty()) { finish(); return; }
        if (PlaylistHolder.currentIndex < 0) PlaylistHolder.currentIndex = 0;
        if (PlaylistHolder.currentIndex >= PlaylistHolder.currentList.size()) PlaylistHolder.currentIndex = 0;

        final int seq = ++playbackSeq;
        pendingPlayStartRun = null;
        handler.removeCallbacks(seekFlushRun);
        handler.removeCallbacks(hwFallbackWatchdogRun);
        seekCoordinator.reset();

        voutReceived = false;
        fallbackAttempted = false;
        autoLangApplied = false;
        currentProbe = null;
        videoRotationDeg = 0;
        isMirrored = false;
        zoomScale = 1.0f;
        applyVideoTransform();

        VideoItem item = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
        PlaylistHolder.lastPlayedPath = item.path;
        tvTitle.setText(item.title != null ? item.title : "Media");
        abPointA = -1;
        abPointB = -1;
        dblTapExpireAt = 0;
        seekHudContainer.setVisibility(View.GONE);
        seekBar.setProgress(0);
        seekBar.setMax((int) Math.max(1000L, item.duration));
        totalLen = Math.max(0L, item.duration);
        tvCurrentTime.setText("00:00");
        tvRemainingTime.setText(formatEndTime(0, totalLen));
        updateAbBadge();
        cleanupVaultPlay();
        updateAudioStageUi(item, null);

        if (!item.isVaultItem && item.path != null) {
            prefs.addHistory(item.path, item.title);
            String folderKey = resolveFolderName(item);
            if (folderKey != null) prefs.setFolderLastVideo(folderKey, item.path);
            prefs.markWatched(item.path);
        }

        if (item.isVaultItem) {
            LinearLayout waitBox = new LinearLayout(this);
            waitBox.setOrientation(LinearLayout.HORIZONTAL);
            waitBox.setGravity(Gravity.CENTER_VERTICAL);
            int pad = UiHelper.dp(this, 20);
            waitBox.setPadding(pad, pad, pad, pad);
            ProgressBar pb = new ProgressBar(this);
            waitBox.addView(pb, new LinearLayout.LayoutParams(UiHelper.dp(this, 28), UiHelper.dp(this, 28)));
            TextView msg = new TextView(this);
            msg.setText("Preparing private media...");
            msg.setTextColor(0xFFF3F4F6);
            msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            msg.setPadding(UiHelper.dp(this, 16), 0, 0, 0);
            waitBox.addView(msg);
            AlertDialog waitDlg = UiHelper.showDialog(
                    UiHelper.dialogBuilder(this).setTitle("Opening Vault Item").setView(waitBox).setCancelable(false));
            playerBgExec.execute(() -> {
                File f = vaultManager.getPlayableFile(item);
                MediaProbeHelper.ProbeInfo probe = (f != null && f.exists())
                        ? MediaProbeHelper.probeMedia(this, f.getAbsolutePath()) : null;
                applyProbeToItem(item, probe);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || seq != playbackSeq) {
                        if (waitDlg.isShowing()) waitDlg.dismiss();
                        return;
                    }
                    if (waitDlg.isShowing()) waitDlg.dismiss();
                    if (f != null && f.exists()) {
                        activeVaultItem = item;
                        if (f.getAbsolutePath().contains("/cache/")) tempVaultFile = f;
                        currentProbe = probe;
                        updateAudioStageUi(item, probe);
                        Boolean desiredPortrait = applyResolvedOrientation(item);
                        startMedia(f.getAbsolutePath(), item.path, item, probe, seq, desiredPortrait, null);
                    } else {
                        Toast.makeText(this, "Decryption failed", Toast.LENGTH_SHORT).show();
                        finish();
                    }
                });
            });
        } else if (item.path != null) {
            playerBgExec.execute(() -> {
                MediaProbeHelper.ProbeInfo probe = MediaProbeHelper.probeMedia(this, item.path);
                applyProbeToItem(item, probe);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || seq != playbackSeq) return;
                    currentProbe = probe;
                    if (item.duration > 0L) {
                        totalLen = item.duration;
                        seekBar.setMax((int) Math.max(1000L, item.duration));
                        tvRemainingTime.setText(formatEndTime(0, totalLen));
                    }
                    updateAudioStageUi(item, probe);
                    updateMediaSessionMetadata(item);
                    Boolean desiredPortrait = applyResolvedOrientation(item);
                    startMedia(item.path, item.path, item, probe, seq, desiredPortrait, null);
                });
            });
        } else {
            finish();
        }
    }

    private static void applyProbeToItem(VideoItem item, @Nullable MediaProbeHelper.ProbeInfo probe) {
        if (item == null || probe == null) return;
        if (probe.width > 0 && probe.height > 0) {
            item.width = probe.width;
            item.height = probe.height;
        }
        if (probe.durationMs > 0L && item.duration <= 0L) item.duration = probe.durationMs;
        if (!probe.videoCodec.isEmpty()) item.videoCodec = probe.videoCodec;
        if (!probe.audioCodec.isEmpty()) item.audioCodec = probe.audioCodec;
        if (probe.frameRate > 0f) item.frameRate = probe.frameRate;
        if (probe.bitrate > 0) item.bitrate = probe.bitrate;
        if (probe.audioChannels > 0) item.audioChannels = probe.audioChannels;
        if (probe.audioSampleRate > 0) item.audioSampleRate = probe.audioSampleRate;
        if (probe.isAudioOnly()) item.isAudioOnly = true;
        item.orientationVerified = true;
    }

    private void schedulePlayWhenSurfaceReady(final int seq, final Boolean desiredPortrait, final boolean isAudioOnly) {
        final long startedWaitingAt = SystemClock.elapsedRealtime();
        final boolean[] started = {false};
        pendingPlayStartRun = new Runnable() {
            @Override public void run() {
                if (started[0] || isFinishing() || isDestroyed() || mMediaPlayer == null || seq != playbackSeq) {
                    return;
                }
                if (isAudioOnly) {
                    started[0] = true;
                    if (pendingPlayStartRun == this) pendingPlayStartRun = null;
                    mMediaPlayer.play();
                    return;
                }
                boolean attached = mMediaPlayer.getVLCVout().areViewsAttached();
                int lw = mVideoLayout != null ? mVideoLayout.getWidth() : 0;
                int lh = mVideoLayout != null ? mVideoLayout.getHeight() : 0;
                boolean hasSurface = surfacesCreated;
                long waited = SystemClock.elapsedRealtime() - startedWaitingAt;
                boolean orientationMatches = desiredPortrait == null
                        || (desiredPortrait ? lh >= lw : lw >= lh)
                        || waited >= 260L;
                if ((attached && hasSurface && lw > 0 && lh > 0 && orientationMatches) || waited >= 450L) {
                    started[0] = true;
                    if (pendingPlayStartRun == this) pendingPlayStartRun = null;
                    if (!attached && mVideoLayout != null) {
                        mMediaPlayer.attachViews(mVideoLayout, null, true, false);
                    }
                    if (lw > 0 && lh > 0) {
                        mMediaPlayer.getVLCVout().setWindowSize(lw, lh);
                    }
                    mMediaPlayer.updateVideoSurfaces();
                    mMediaPlayer.play();
                    if (activeDecoder != MediaProbeHelper.DECODER_SW && !fallbackAttempted && prefs.isAutoHwToSwFallback()) {
                        handler.removeCallbacks(hwFallbackWatchdogRun);
                        handler.postDelayed(hwFallbackWatchdogRun, 1350L);
                    }
                } else {
                    handler.postDelayed(this, 16L);
                }
            }
        };
        if (mVideoLayout != null) {
            mVideoLayout.post(pendingPlayStartRun);
        } else {
            pendingPlayStartRun.run();
        }
    }

    private void checkHwFallbackWatchdog() {
        if (isFinishing() || isDestroyed() || mMediaPlayer == null) return;
        if (voutReceived || fallbackAttempted || activeDecoder == MediaProbeHelper.DECODER_SW) return;
        if (PlaylistHolder.currentList == null || PlaylistHolder.currentIndex < 0 || PlaylistHolder.currentIndex >= PlaylistHolder.currentList.size()) return;
        VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
        if (cur.isAudioOnly || (currentProbe != null && currentProbe.isAudioOnly())) return;
        triggerHwToSwFallback(cur);
    }

    private void triggerHwToSwFallback(VideoItem item) {
        if (fallbackAttempted || mMediaPlayer == null) return;
        fallbackAttempted = true;
        long pos = seekCoordinator.getAnchorTime(mMediaPlayer.getTime(), SystemClock.elapsedRealtime());
        String playPath = (item.isVaultItem && tempVaultFile != null) ? tempVaultFile.getAbsolutePath() : item.path;
        Boolean desiredPortrait = applyResolvedOrientation(item);
        startMedia(playPath, item.path, item, currentProbe, ++playbackSeq, desiredPortrait, MediaProbeHelper.DECODER_SW);
        if (pos > 1500L) {
            pendingResumeMs = pos;
            pendingResumeApplied = false;
        }
        showHud("Switched to Software Decoder");
    }

    private void startMedia(
            String playPath,
            String keyPath,
            VideoItem item,
            @Nullable MediaProbeHelper.ProbeInfo probe,
            int seq,
            Boolean desiredPortrait,
            @Nullable Integer forcedDecoderOverride) {
        if (mLibVLC == null || mMediaPlayer == null) return;
        try {
            volumeRampHandler.removeCallbacksAndMessages(null);
            handler.removeCallbacks(seekFlushRun);
            handler.removeCallbacks(hwFallbackWatchdogRun);
            seekCoordinator.reset();
            volumeRampDone = false;
            voutReceived = false;
            autoLangApplied = false;

            if (hasStartedPlayback) {
                mMediaPlayer.setVolume(0);
                mMediaPlayer.stop();
            }
            hasStartedPlayback = true;

            if (mCurrentMedia != null) {
                try { mCurrentMedia.release(); } catch (Exception ignored) {}
                mCurrentMedia = null;
            }

            boolean isAudioOnly = (item != null && item.isAudioOnly) || (probe != null && probe.isAudioOnly());
            if (!isAudioOnly && !mMediaPlayer.getVLCVout().areViewsAttached() && mVideoLayout != null) {
                mMediaPlayer.attachViews(mVideoLayout, null, true, false);
            }

            Media media = playPath.startsWith("content://")
                    ? new Media(mLibVLC, Uri.parse(playPath))
                    : new Media(mLibVLC, playPath);
            media.addOption(":file-caching=450");
            media.addOption(":network-caching=800");
            media.addOption(":input-fast-seek");

            if (prefs.isPitchPreserveSpeed() && Math.abs(currentSpeed - 1.0f) >= 0.01f) {
                media.addOption(":audio-time-stretch");
            } else {
                media.addOption(":no-audio-time-stretch");
            }

            long itemDuration = item != null ? item.duration : (probe != null ? probe.durationMs : 0L);
            int fileOverride = keyPath != null ? prefs.getFileDecoderMode(keyPath) : -1;
            int userMode = fileOverride >= 0 ? fileOverride : decoderMode;
            activeDecoder = forcedDecoderOverride != null
                    ? forcedDecoderOverride
                    : MediaProbeHelper.resolveAutoDecoderDecision(userMode, probe, itemDuration, prefs.hasActiveVideoFilters());

            boolean isShortClip = itemDuration > 0L && itemDuration <= 20_000L;
            if (activeDecoder == MediaProbeHelper.DECODER_SW) {
                media.setHWDecoderEnabled(false, false);
                media.addOption(":avcodec-threads=4");
                if (isShortClip) {
                    media.addOption(":no-drop-late-frames");
                    media.addOption(":no-skip-frames");
                } else {
                    media.addOption(":drop-late-frames");
                    media.addOption(":skip-frames");
                }
            } else if (activeDecoder == MediaProbeHelper.DECODER_HW_PLUS) {
                media.setHWDecoderEnabled(true, true);
                media.addOption(":drop-late-frames");
                media.addOption(":skip-frames");
            } else {
                // DECODER_HW: ideal for 1080p x264, 1080p x265 10-bit HEVC, VP9, AV1
                media.setHWDecoderEnabled(true, false);
                if (isShortClip) {
                    media.addOption(":no-drop-late-frames");
                    media.addOption(":no-skip-frames");
                    media.addOption(":no-mediacodec-dr");
                    media.addOption(":no-omxil-dr");
                } else {
                    media.addOption(":drop-late-frames");
                    media.addOption(":skip-frames");
                }
            }

            mCurrentMedia = media;
            mMediaPlayer.setMedia(media);

            pendingResumeApplied = false;
            pendingResumeMs = (prefs.isResumeEnabled() && keyPath != null) ? prefs.getPosition(keyPath) : 0;
            attachPlayerListener(seq);
            applyRatioMode();
            applySavedEqualizer();
            if (Math.abs(currentSpeed - 1.0f) >= 0.01f) {
                mMediaPlayer.setRate(currentSpeed);
            }
            mMediaPlayer.setVolume(0);
            syncMuteUiOnly();
            schedulePlayWhenSurfaceReady(seq, desiredPortrait, isAudioOnly);

            if (prefs.isSubAutoLoad() && !playPath.startsWith("content://")) {
                playerBgExec.execute(() -> {
                    ArrayList<File> subs = MediaProbeHelper.findMatchingSubtitles(playPath);
                    if (!subs.isEmpty()) {
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed() && mMediaPlayer != null && seq == playbackSeq) {
                                for (int i = 0; i < subs.size(); i++) {
                                    mMediaPlayer.addSlave(Media.Slave.Type.Subtitle, Uri.fromFile(subs.get(i)), i == 0);
                                }
                            }
                        });
                    }
                });
            }
            scheduleHide();
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open media", Toast.LENGTH_SHORT).show();
        }
    }

    private void applySavedEqualizer() {
        if (mMediaPlayer == null) return;
        int preset = prefs.getEqPresetIndex();
        eqPresetIndex = preset;
        if (preset == 0) {
            mMediaPlayer.setEqualizer(null);
        } else if (preset > 0 && preset <= MediaPlayer.Equalizer.getPresetCount()) {
            mMediaPlayer.setEqualizer(MediaPlayer.Equalizer.createFromPreset(preset - 1));
        } else {
            int bandCount = Math.max(10, MediaPlayer.Equalizer.getBandCount());
            float[] amps = prefs.getEqBandAmps(bandCount);
            MediaPlayer.Equalizer eq = MediaPlayer.Equalizer.create();
            eq.setPreAmp(prefs.getEqPreAmp());
            for (int i = 0; i < bandCount; i++) eq.setAmp(i, amps[i]);
            mMediaPlayer.setEqualizer(eq);
        }
    }

    private void applyPreferredLanguageTracks() {
        if (autoLangApplied || mMediaPlayer == null) return;
        autoLangApplied = true;
        String alang = prefs.getPreferredAudioLang().trim().toLowerCase(Locale.US);
        if (!alang.isEmpty()) {
            MediaPlayer.TrackDescription[] tracks = mMediaPlayer.getAudioTracks();
            if (tracks != null) {
                for (MediaPlayer.TrackDescription td : tracks) {
                    if (td.id >= 0 && td.name != null && td.name.toLowerCase(Locale.US).contains(alang)) {
                        mMediaPlayer.setAudioTrack(td.id);
                        break;
                    }
                }
            }
        }
        String slang = prefs.getPreferredSubLang().trim().toLowerCase(Locale.US);
        if (!slang.isEmpty()) {
            MediaPlayer.TrackDescription[] tracks = mMediaPlayer.getSpuTracks();
            if (tracks != null) {
                for (MediaPlayer.TrackDescription td : tracks) {
                    if (td.id >= 0 && td.name != null && td.name.toLowerCase(Locale.US).contains(slang)) {
                        mMediaPlayer.setSpuTrack(td.id);
                        break;
                    }
                }
            }
        }
    }

    private String formatEndTime(long posMs, long totalMs) {
        if (prefs != null && !prefs.isShowRemainingTime()) {
            return fmt(Math.max(0, totalMs));
        }
        return "-" + fmt(Math.max(0, totalMs - posMs));
    }

    private void updateSeekUi(long targetMs, long lengthMs) {
        if (!isDraggingSeek) seekBar.setProgress((int) targetMs);
        tvCurrentTime.setText(fmt(targetMs));
        tvRemainingTime.setText(formatEndTime(targetMs, lengthMs));
    }

    private void requestSeek(long positionMs, boolean updateUi, boolean fastSeek, boolean fromRelease) {
        if (mMediaPlayer == null) return;
        long length = Math.max(totalLen, mMediaPlayer.getLength());
        long now = SystemClock.elapsedRealtime();
        SeekCoordinator.SeekAction action = seekCoordinator.requestSeek(positionMs, length, now, fromRelease);
        if (updateUi) {
            updateSeekUi(action.targetMs, length);
        }
        if (action.dispatchNow) {
            handler.removeCallbacks(seekFlushRun);
            mMediaPlayer.setTime(action.targetMs, fastSeek);
        } else if (action.scheduleFlushDelayMs > 0L) {
            handler.removeCallbacks(seekFlushRun);
            handler.postDelayed(seekFlushRun, action.scheduleFlushDelayMs);
        }
    }

    private void flushPendingSeek() {
        if (isFinishing() || isDestroyed() || mMediaPlayer == null) return;
        SeekCoordinator.SeekAction action = seekCoordinator.popPendingFlush(SystemClock.elapsedRealtime());
        if (action.dispatchNow && action.targetMs >= 0L) {
            long length = Math.max(totalLen, mMediaPlayer.getLength());
            updateSeekUi(action.targetMs, length);
            mMediaPlayer.setTime(action.targetMs, true);
        }
    }

    private void seekToPosition(long positionMs) {
        requestSeek(positionMs, true, true, false);
    }

    private void stepSeekBy(long deltaMs) {
        if (mMediaPlayer == null) return;
        long max = Math.max(totalLen, mMediaPlayer.getLength());
        long cur = seekCoordinator.getAnchorTime(mMediaPlayer.getTime(), SystemClock.elapsedRealtime());
        long t = max > 0 ? Math.max(0L, Math.min(max, cur + deltaMs)) : Math.max(0L, cur + deltaMs);
        seekToPosition(t);
        showSeekHud(t, deltaMs);
    }

    private void attachPlayerListener(final int seq) {
        if (mMediaPlayer == null) return;
        mMediaPlayer.setEventListener(ev -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || mMediaPlayer == null || seq != playbackSeq) return;
            if (ev.type == MediaPlayer.Event.Opening) {
                volumeRampDone = false;
                mMediaPlayer.setVolume(0);
            } else if (ev.type == MediaPlayer.Event.LengthChanged) {
                long len = ev.getLengthChanged();
                if (len > 0) {
                    totalLen = len;
                    seekBar.setMax((int) len);
                    tvRemainingTime.setText(formatEndTime(0, len));
                }
            } else if (ev.type == MediaPlayer.Event.TimeChanged) {
                if (!volumeRampDone) {
                    volumeRampDone = true;
                    rampVolumeIn(playbackSeq);
                }
                long t = ev.getTimeChanged();
                if (abPointA >= 0 && abPointB > abPointA && t >= abPointB) {
                    requestSeek(abPointA, true, true, false);
                    return;
                }
                long now = SystemClock.elapsedRealtime();
                if (seekCoordinator.shouldIgnoreTimeChanged(t, now)) {
                    return;
                }
                if (!isDraggingSeek) {
                    seekBar.setProgress((int) t);
                    tvCurrentTime.setText(fmt(t));
                    tvRemainingTime.setText(formatEndTime(t, totalLen));
                }
            } else if (ev.type == MediaPlayer.Event.Playing) {
                btnPlayPause.setImageResource(R.drawable.ic_pause);
                updateMediaSessionState(PlaybackState.STATE_PLAYING);
                if (!volumeRampDone) {
                    volumeRampDone = true;
                    rampVolumeIn(playbackSeq);
                }
                applyPreferredLanguageTracks();
                long len = Math.max(totalLen, mMediaPlayer.getLength());
                if (len > 0 && len != totalLen) {
                    totalLen = len;
                    seekBar.setMax((int) len);
                }
                if (!pendingResumeApplied && pendingResumeMs > 3000 && (len <= 0 || pendingResumeMs < len - 3000)) {
                    pendingResumeApplied = true;
                    requestSeek(pendingResumeMs, true, true, false);
                }
            } else if (ev.type == MediaPlayer.Event.Paused) {
                btnPlayPause.setImageResource(R.drawable.ic_play);
                updateMediaSessionState(PlaybackState.STATE_PAUSED);
                handler.removeCallbacks(hideRun);
            } else if (ev.type == MediaPlayer.Event.EndReached) {
                btnPlayPause.setImageResource(R.drawable.ic_play);
                updateMediaSessionState(PlaybackState.STATE_STOPPED);
                if (PlaylistHolder.currentList != null && PlaylistHolder.currentIndex >= 0 && PlaylistHolder.currentIndex < PlaylistHolder.currentList.size()) {
                    VideoItem fin = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
                    if (!fin.isVaultItem && fin.path != null) {
                        prefs.savePosition(fin.path, 0L);
                        prefs.setCompleted(fin.path, true);
                    }
                }
                if (sleepAtEnd) {
                    sleepAtEnd = false;
                    sleepStopRun.run();
                    return;
                }
                boolean hasNext = PlaylistHolder.currentIndex + 1 < PlaylistHolder.currentList.size();
                if (repeatMode == 1) {
                    playCurrentIndex();
                } else if (hasNext && (prefs.isAutoNext() || repeatMode == 2)) {
                    PlaylistHolder.currentIndex++;
                    playCurrentIndex();
                } else if (repeatMode == 2) {
                    PlaylistHolder.currentIndex = 0;
                    playCurrentIndex();
                } else if (sleepAtQueueEnd) {
                    sleepAtQueueEnd = false;
                    sleepStopRun.run();
                }
            } else if (ev.type == MediaPlayer.Event.Vout && ev.getVoutCount() > 0) {
                voutReceived = true;
                handler.removeCallbacks(hwFallbackWatchdogRun);
                if (prefs.getOrientationMode() == 0 && PlaylistHolder.currentIndex >= 0 && PlaylistHolder.currentIndex < PlaylistHolder.currentList.size()) {
                    VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
                    if (!cur.isAudioOnly && (cur.width <= 0 || cur.height <= 0)) {
                        Media.VideoTrack vt = mMediaPlayer.getCurrentVideoTrack();
                        if (vt != null && vt.width > 0 && vt.height > 0) {
                            int vw = vt.width;
                            int vh = vt.height;
                            if (vt.orientation == Media.VideoTrack.Orientation.LeftTop
                                    || vt.orientation == Media.VideoTrack.Orientation.LeftBottom
                                    || vt.orientation == Media.VideoTrack.Orientation.RightTop
                                    || vt.orientation == Media.VideoTrack.Orientation.RightBottom) {
                                int tmp = vw;
                                vw = vh;
                                vh = tmp;
                            }
                            cur.width = vw;
                            cur.height = vh;
                            cur.orientationVerified = true;
                            int targetOrient = vh > vw
                                    ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                    : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
                            if (getRequestedOrientation() != targetOrient) {
                                setRequestedOrientation(targetOrient);
                            }
                        }
                    }
                }
            } else if (ev.type == MediaPlayer.Event.EncounteredError) {
                handler.removeCallbacks(hwFallbackWatchdogRun);
                if (!fallbackAttempted && activeDecoder != MediaProbeHelper.DECODER_SW
                        && prefs.isAutoHwToSwFallback()
                        && PlaylistHolder.currentIndex >= 0 && PlaylistHolder.currentIndex < PlaylistHolder.currentList.size()) {
                    triggerHwToSwFallback(PlaylistHolder.currentList.get(PlaylistHolder.currentIndex));
                } else {
                    Toast.makeText(this, "Playback error — try switching decoder in Tools", Toast.LENGTH_SHORT).show();
                }
            }
        }));
    }

    private void switchPrevVideo() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastSwitchAtMs < 160L) return;
        lastSwitchAtMs = now;
        if (PlaylistHolder.currentIndex > 0) {
            saveCurrentPos();
            PlaylistHolder.currentIndex--;
            playCurrentIndex();
        } else {
            showHud("First item in queue");
        }
    }

    private void switchNextVideo() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastSwitchAtMs < 160L) return;
        lastSwitchAtMs = now;
        if (PlaylistHolder.currentIndex + 1 < PlaylistHolder.currentList.size()) {
            saveCurrentPos();
            PlaylistHolder.currentIndex++;
            playCurrentIndex();
        } else {
            showHud("Last item in queue");
        }
    }

    private void setupButtons() {
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean u) {
                if (u) {
                    tvCurrentTime.setText(fmt(p));
                    tvRemainingTime.setText(formatEndTime(p, totalLen));
                    requestSeek(p, false, true, false);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {
                isDraggingSeek = true;
                handler.removeCallbacks(hideRun);
            }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                isDraggingSeek = false;
                requestSeek(sb.getProgress(), true, true, true);
                scheduleHide();
            }
        });
        findViewById(R.id.btnPlayerBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnPlaylistQueue).setOnClickListener(v -> showQueueDialog());
        View btnBm = findViewById(R.id.btnBookmarkQuick);
        if (btnBm != null) {
            btnBm.setOnClickListener(v -> {
                scheduleHide();
                PlayerDialogsHelper.showBookmarksAndChaptersSheet(this, this);
            });
        }
        findViewById(R.id.btnScreenshot).setOnClickListener(v -> { scheduleHide(); takeScreenshot(); });

        btnMute.setOnClickListener(v -> {
            isMuted = !isMuted;
            applyMuteState();
            showHud(isMuted ? "Muted" : "Unmuted");
            scheduleHide();
        });

        findViewById(R.id.btnRotate).setOnClickListener(v -> { toggleOrientation(); scheduleHide(); });

        btnPlayPause.setOnClickListener(v -> {
            if (mMediaPlayer != null) {
                if (mMediaPlayer.isPlaying()) {
                    mMediaPlayer.pause();
                    btnPlayPause.setImageResource(R.drawable.ic_play);
                    updateMediaSessionState(PlaybackState.STATE_PAUSED);
                    handler.removeCallbacks(hideRun);
                } else {
                    mMediaPlayer.play();
                    btnPlayPause.setImageResource(R.drawable.ic_pause);
                    updateMediaSessionState(PlaybackState.STATE_PLAYING);
                    scheduleHide();
                }
            }
        });

        findViewById(R.id.btnSeekBack10).setOnClickListener(v -> {
            stepSeekBy(-(prefs.getSeekSec() * 1000L));
            scheduleHide();
        });

        findViewById(R.id.btnSeekForward10).setOnClickListener(v -> {
            stepSeekBy(prefs.getSeekSec() * 1000L);
            scheduleHide();
        });

        findViewById(R.id.btnFullscreen).setOnClickListener(v -> {
            cycleAspectRatio();
            scheduleHide();
        });
        findViewById(R.id.btnFullscreen).setOnLongClickListener(v -> {
            toggleOrientation();
            scheduleHide();
            return true;
        });

        findViewById(R.id.btnPrevVideo).setOnClickListener(v -> { switchPrevVideo(); scheduleHide(); });
        findViewById(R.id.btnNextVideo).setOnClickListener(v -> { switchNextVideo(); scheduleHide(); });

        findViewById(R.id.btnAudioTrack).setOnClickListener(v -> showTrackDialog(true));
        findViewById(R.id.btnSubtitles).setOnClickListener(v -> showTrackDialog(false));

        btnBgPlay.setOnClickListener(v -> {
            isBgPlay = !isBgPlay;
            updateBgPlayTint();
            showHud(isBgPlay ? "Background Play: ON" : "Background Play: OFF");
            scheduleHide();
        });

        findViewById(R.id.btnSpeed).setOnClickListener(v -> showSpeedDialog());
        findViewById(R.id.btnPlaybackMore).setOnClickListener(v -> showPlaybackMenu());

        btnLockScreen.setOnClickListener(v -> {
            isLocked = true;
            kidsLock = false;
            handler.removeCallbacks(hideRun);
            controlsOverlay.setVisibility(View.GONE);
            hideSystemUI();
            showUnlockBtnTemporarily();
        });
        btnLockScreen.setOnLongClickListener(v -> {
            isLocked = true;
            kidsLock = true;
            handler.removeCallbacks(hideRun);
            controlsOverlay.setVisibility(View.GONE);
            hideSystemUI();
            showUnlockBtnTemporarily();
            showHud("Kids Lock Active (Long-press to unlock)");
            return true;
        });

        btnUnlock.setOnClickListener(v -> {
            if (!kidsLock) {
                isLocked = false;
                handler.removeCallbacks(hideUnlockRun);
                btnUnlock.setVisibility(View.GONE);
                showControls();
            } else {
                showHud("Long-press lock to exit");
                showUnlockBtnTemporarily();
            }
        });
        btnUnlock.setOnLongClickListener(v -> {
            isLocked = false;
            kidsLock = false;
            handler.removeCallbacks(hideUnlockRun);
            btnUnlock.setVisibility(View.GONE);
            showControls();
            return true;
        });

        findViewById(R.id.btnPip).setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                try {
                    controlsOverlay.setVisibility(View.GONE);
                    PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder();
                    int w = mVideoLayout.getWidth();
                    int h = mVideoLayout.getHeight();
                    if (w > 0 && h > 0) {
                        float r = (float) w / h;
                        if (r >= 0.4184f && r <= 2.39f) builder.setAspectRatio(new Rational(w, h));
                    }
                    enterPictureInPictureMode(builder.build());
                } catch (Exception e) {
                    showHud("PiP unavailable");
                }
            } else {
                showHud("PiP not supported");
            }
        });
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (ratioMode == 7 && mMediaPlayer != null && mVideoLayout != null) {
            mVideoLayout.post(() -> {
                if (mMediaPlayer != null && mVideoLayout.getWidth() > 0 && mVideoLayout.getHeight() > 0) {
                    mMediaPlayer.setAspectRatio(mVideoLayout.getWidth() + ":" + mVideoLayout.getHeight());
                }
            });
        }
        applyVideoTransform();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (isInPictureInPictureMode) {
            controlsOverlay.setVisibility(View.GONE);
            btnUnlock.setVisibility(View.GONE);
        } else if (!isLocked) {
            showControls();
        }
    }

    private void showQueueDialog() {
        if (PlaylistHolder.currentList.isEmpty()) return;
        final int token = beginModal();
        BottomSheetDialog bs = new BottomSheetDialog(this);
        View root = getLayoutInflater().inflate(R.layout.sheet_queue, null);
        bs.setContentView(root);
        UiHelper.setupBottomSheet(bs);
        MaxHeightScrollView queueScroll = root.findViewById(R.id.queueScroll);
        UiHelper.capScrollHeight(queueScroll, 0.52f);

        TextView tvQTitle = root.findViewById(R.id.tvQueueTitle);
        ImageView btnQShuffle = root.findViewById(R.id.btnQueueShuffle);
        ImageView btnQLoop = root.findViewById(R.id.btnQueueLoop);
        TextView btnQClear = root.findViewById(R.id.btnQueueClear);
        LinearLayout container = root.findViewById(R.id.queueListContainer);

        int accent = prefs.getAccentColor();
        GradientDrawable activeChipBg = new GradientDrawable();
        activeChipBg.setColor(accent);
        activeChipBg.setCornerRadius(UiHelper.dp(this, 14));

        tvQTitle.setText("Playing Queue (" + (PlaylistHolder.currentIndex + 1) + "/" + PlaylistHolder.currentList.size() + ")");
        btnQLoop.setImageTintList(repeatMode > 0 ? ColorStateList.valueOf(accent) : null);

        TypedValue tvSel = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tvSel, true);
        int rowPadH = UiHelper.dp(this, 8);
        int rowPadV = UiHelper.dp(this, 6);
        int numW = UiHelper.dp(this, 24);
        int rowGap = UiHelper.dp(this, 3);
        int thumbW = UiHelper.dp(this, 60);
        int thumbH = UiHelper.dp(this, 36);
        int thumbGap = UiHelper.dp(this, 10);
        final float thumbRadius = UiHelper.dp(this, 6);

        final View[] activeRowHolder = new View[1];
        final Runnable[] rebuildHolder = new Runnable[1];
        rebuildHolder[0] = () -> {
            container.removeAllViews();
            activeRowHolder[0] = null;
            tvQTitle.setText("Playing Queue (" + (PlaylistHolder.currentIndex + 1) + "/" + PlaylistHolder.currentList.size() + ")");
            for (int i = 0; i < PlaylistHolder.currentList.size(); i++) {
                final int idx = i;
                VideoItem vi = PlaylistHolder.currentList.get(i);
                boolean active = (i == PlaylistHolder.currentIndex);

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(UiHelper.dp(this, 52));
                row.setPadding(rowPadH, rowPadV, rowPadH, rowPadV);
                if (active) {
                    row.setBackground(activeChipBg.getConstantState().newDrawable());
                    activeRowHolder[0] = row;
                } else {
                    row.setBackgroundResource(tvSel.resourceId);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, rowGap, 0, rowGap);
                row.setLayoutParams(lp);

                TextView num = new TextView(this);
                num.setText(active ? "▶" : String.valueOf(i + 1));
                num.setTextColor(active ? Color.WHITE : 0xFF6B7280);
                num.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                num.setTypeface(Typeface.DEFAULT_BOLD);
                num.setGravity(Gravity.CENTER);
                row.addView(num, new LinearLayout.LayoutParams(numW, ViewGroup.LayoutParams.WRAP_CONTENT));

                FrameLayout thumbBox = new FrameLayout(this);
                thumbBox.setBackgroundColor(0xFF181C26);
                thumbBox.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), thumbRadius);
                    }
                });
                thumbBox.setClipToOutline(true);
                ImageView ivThumb = new ImageView(this);
                ivThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                ivThumb.setContentDescription(null);
                thumbBox.addView(ivThumb, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(thumbW, thumbH);
                tlp.setMargins(UiHelper.dp(this, 4), 0, thumbGap, 0);
                row.addView(thumbBox, tlp);
                VideoAdapter.loadThumbnail(this, vi, ivThumb);

                LinearLayout textCol = new LinearLayout(this);
                textCol.setOrientation(LinearLayout.VERTICAL);
                TextView title = new TextView(this);
                title.setText(vi.title != null ? vi.title : "Media");
                title.setTextColor(active ? Color.WHITE : 0xFFE5E7EB);
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                title.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                title.setMaxLines(1);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                textCol.addView(title);
                if (vi.duration > 0) {
                    TextView dur = new TextView(this);
                    dur.setText(fmt(vi.duration));
                    dur.setTextColor(active ? 0xFFE5E7EB : 0xFF9CA3AF);
                    dur.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                    textCol.addView(dur);
                }
                row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                if (PlaylistHolder.currentList.size() > 1) {
                    TextView btnUp = makeQueueMiniBtn("▲", active ? Color.WHITE : 0xFF9CA3AF);
                    btnUp.setEnabled(i > 0);
                    btnUp.setAlpha(i > 0 ? 1f : 0.3f);
                    btnUp.setOnClickListener(v -> {
                        if (PlaylistHolder.moveItem(idx, idx - 1)) rebuildHolder[0].run();
                    });
                    row.addView(btnUp);

                    TextView btnDown = makeQueueMiniBtn("▼", active ? Color.WHITE : 0xFF9CA3AF);
                    btnDown.setEnabled(i < PlaylistHolder.currentList.size() - 1);
                    btnDown.setAlpha(i < PlaylistHolder.currentList.size() - 1 ? 1f : 0.3f);
                    btnDown.setOnClickListener(v -> {
                        if (PlaylistHolder.moveItem(idx, idx + 1)) rebuildHolder[0].run();
                    });
                    row.addView(btnDown);

                    if (!active) {
                        TextView btnRem = makeQueueMiniBtn("✕", 0xFFF87171);
                        btnRem.setOnClickListener(v -> {
                            if (PlaylistHolder.removeItem(idx)) rebuildHolder[0].run();
                        });
                        row.addView(btnRem);
                    }
                }

                row.setOnClickListener(v -> {
                    bs.dismiss();
                    if (idx != PlaylistHolder.currentIndex) {
                        saveCurrentPos();
                        PlaylistHolder.currentIndex = idx;
                        playCurrentIndex();
                    }
                });
                container.addView(row);
            }
        };
        rebuildHolder[0].run();

        if (queueScroll != null) {
            queueScroll.post(() -> {
                if (activeRowHolder[0] != null) {
                    int y = Math.max(0, activeRowHolder[0].getTop() - UiHelper.dp(this, 48));
                    queueScroll.scrollTo(0, y);
                }
            });
        }

        btnQShuffle.setOnClickListener(v -> {
            if (PlaylistHolder.currentList.size() > 1) {
                VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
                Collections.shuffle(PlaylistHolder.currentList);
                PlaylistHolder.currentIndex = Math.max(0, PlaylistHolder.currentList.indexOf(cur));
                rebuildHolder[0].run();
                showHud("Queue Shuffled");
            }
        });
        btnQLoop.setOnClickListener(v -> {
            repeatMode = (repeatMode + 1) % 3;
            btnQLoop.setImageTintList(repeatMode > 0 ? ColorStateList.valueOf(accent) : null);
            showHud("Loop: " + new String[]{"Off", "One", "All"}[repeatMode]);
        });
        if (btnQClear != null) {
            btnQClear.setOnClickListener(v -> {
                if (PlaylistHolder.currentList.size() > 1) {
                    VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
                    PlaylistHolder.currentList.clear();
                    PlaylistHolder.currentList.add(cur);
                    PlaylistHolder.currentIndex = 0;
                    rebuildHolder[0].run();
                    showHud("Cleared Upcoming Queue");
                }
            });
        }

        bs.setOnDismissListener(d -> endModal(token));
        bs.show();
    }

    private TextView makeQueueMiniBtn(String txt, int color) {
        TextView tv = new TextView(this);
        tv.setText(txt);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setGravity(Gravity.CENTER);
        tv.setMinimumWidth(UiHelper.dp(this, 30));
        tv.setMinimumHeight(UiHelper.dp(this, 36));
        return tv;
    }

    private void showPlaybackMenu() {
        final int token = beginModal();
        BottomSheetDialog bs = new BottomSheetDialog(this);
        View root = getLayoutInflater().inflate(R.layout.sheet_playback_tools, null);
        bs.setContentView(root);
        UiHelper.setupBottomSheet(bs);
        UiHelper.capScrollHeight(root.findViewById(R.id.toolsScrollView), 0.66f);

        int accent = prefs.getAccentColor();
        GradientDrawable activeChipBg = new GradientDrawable();
        activeChipBg.setColor(accent);
        activeChipBg.setCornerRadius(UiHelper.dp(this, 18));

        VideoItem curItem = PlaylistHolder.currentIndex >= 0 && PlaylistHolder.currentIndex < PlaylistHolder.currentList.size()
                ? PlaylistHolder.currentList.get(PlaylistHolder.currentIndex) : null;
        int fileDec = curItem != null && curItem.path != null ? prefs.getFileDecoderMode(curItem.path) : -1;
        int shownDec = fileDec >= 0 ? fileDec : decoderMode;
        String[] decLabels = {"Auto", "HW", "HW+", "SW"};

        TextView tvSummary = root.findViewById(R.id.tvToolsSummary);
        tvSummary.setTextColor(accent);
        tvSummary.setText(String.format(Locale.US, "%.2fx • %s", currentSpeed, decLabels[activeDecoder]));

        TextView[] decChips = {
                root.findViewById(R.id.chipDecAuto),
                root.findViewById(R.id.chipDecHw),
                root.findViewById(R.id.chipDecHwPlus),
                root.findViewById(R.id.chipDecSw)
        };
        for (int i = 0; i < decChips.length; i++) {
            final int mode = i;
            if (shownDec == mode) decChips[i].setBackground(activeChipBg.getConstantState().newDrawable());
            else decChips[i].setBackgroundResource(R.drawable.bg_chip_pill);
            decChips[i].setTextColor(shownDec == mode ? Color.WHITE : 0xFFE5E7EB);
            decChips[i].setOnClickListener(v -> {
                bs.dismiss();
                applyDecoderMode(mode, false);
            });
            decChips[i].setOnLongClickListener(v -> {
                bs.dismiss();
                applyDecoderMode(mode, true);
                return true;
            });
        }

        TextView chipNight = root.findViewById(R.id.chipToolNight);
        TextView chipMirror = root.findViewById(R.id.chipToolMirror);
        TextView chipLoop = root.findViewById(R.id.chipToolLoop);
        TextView chipShuffle = root.findViewById(R.id.chipToolShuffle);

        if (isNightMode) chipNight.setBackground(activeChipBg.getConstantState().newDrawable());
        else chipNight.setBackgroundResource(R.drawable.bg_chip_pill);
        chipNight.setOnClickListener(v -> {
            isNightMode = !isNightMode;
            nightOverlay.setVisibility(isNightMode ? View.VISIBLE : View.GONE);
            if (isNightMode) chipNight.setBackground(activeChipBg.getConstantState().newDrawable());
            else chipNight.setBackgroundResource(R.drawable.bg_chip_pill);
            showHud(isNightMode ? "Night Mode: ON" : "Night Mode: OFF");
        });

        if (isMirrored) chipMirror.setBackground(activeChipBg.getConstantState().newDrawable());
        else chipMirror.setBackgroundResource(R.drawable.bg_chip_pill);
        chipMirror.setOnClickListener(v -> {
            isMirrored = !isMirrored;
            applyVideoTransform();
            if (isMirrored) chipMirror.setBackground(activeChipBg.getConstantState().newDrawable());
            else chipMirror.setBackgroundResource(R.drawable.bg_chip_pill);
            showHud(isMirrored ? "Mirror Flip: ON" : "Mirror Flip: OFF");
        });

        String[] loopNames = {"Loop: Off", "Loop: One", "Loop: All"};
        chipLoop.setText(loopNames[repeatMode]);
        if (repeatMode > 0) chipLoop.setBackground(activeChipBg.getConstantState().newDrawable());
        else chipLoop.setBackgroundResource(R.drawable.bg_chip_pill);
        chipLoop.setOnClickListener(v -> {
            repeatMode = (repeatMode + 1) % 3;
            chipLoop.setText(loopNames[repeatMode]);
            if (repeatMode > 0) chipLoop.setBackground(activeChipBg.getConstantState().newDrawable());
            else chipLoop.setBackgroundResource(R.drawable.bg_chip_pill);
            showHud(loopNames[repeatMode]);
        });

        chipShuffle.setOnClickListener(v -> {
            if (PlaylistHolder.currentList.size() > 1) {
                VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
                Collections.shuffle(PlaylistHolder.currentList);
                PlaylistHolder.currentIndex = Math.max(0, PlaylistHolder.currentList.indexOf(cur));
                showHud("Queue Shuffled");
            } else {
                showHud("Only 1 item in queue");
            }
        });

        LinearLayout list = root.findViewById(R.id.toolsActionList);
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_speed, "Playback Speed", String.format(Locale.US, "%.2fx", currentSpeed), false, this::showSpeedDialog);
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_fit_screen, "Aspect Ratio & Zoom", ASPECT_NAMES[ratioMode] + (Math.abs(zoomScale - 1.0f) > 0.03f ? " (" + Math.round(zoomScale * 100f) + "%)" : ""), false, this::showAspectRatioPicker);
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_tune, "Picture, Rotation & Deinterlace", videoRotationDeg + "°", false, () -> PlayerDialogsHelper.showVideoAdjustSheet(this, this));
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_equalizer, "10-Band Equalizer", eqPresetIndex == 0 ? "Flat" : (eqPresetIndex < 0 ? "Custom" : MediaPlayer.Equalizer.getPresetName(eqPresetIndex - 1)), false, () -> PlayerDialogsHelper.showEqualizerSheet(this, this));
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_volume, "Audio Boost & Sync", volumeBoost + "% • " + audioDelayMs + "ms", false, this::showAudioEffectDialog);
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_sub, "Subtitle Style & Sync", prefs.getSubSize() + "sp • " + subDelayMs + "ms", false, this::showSubtitleToolsChoice);
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_bookmark, "Bookmarks & Chapters", curItem != null ? (prefs.getBookmarks(curItem.path).size() + " saved") : null, false, () -> PlayerDialogsHelper.showBookmarksAndChaptersSheet(this, this));
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_repeat, "A-B Repeat", abPointA < 0 ? "Off" : abPointB < 0 ? "Set B" : "Active", false, () -> {
            if (mMediaPlayer == null) return;
            if (abPointA < 0) { abPointA = mMediaPlayer.getTime(); showHud("Point A Set"); }
            else if (abPointB < 0) {
                long b = mMediaPlayer.getTime();
                if (b > abPointA + 500) { abPointB = b; showHud("A-B Loop Active"); }
                else showHud("Point B must be after A");
            } else { abPointA = -1; abPointB = -1; showHud("A-B Cleared"); }
            updateAbBadge();
        });
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_sleep, "Sleep Timer", sleepAtEnd ? "End of item" : sleepAtQueueEnd ? "End of queue" : "Set timer", false, () -> PlayerDialogsHelper.showSleepTimerSheet(this, this));
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_step, "Frame Step (+1 Frame)", "Step forward", false, () -> {
            if (mMediaPlayer != null) {
                if (mMediaPlayer.isPlaying()) mMediaPlayer.pause();
                long anchor = seekCoordinator.getAnchorTime(mMediaPlayer.getTime(), SystemClock.elapsedRealtime());
                requestSeek(anchor + 42L, true, false, false);
                showHud("Step +1 Frame");
            }
        });
        if (curItem != null && !curItem.isVaultItem && curItem.path != null) {
            boolean done = prefs.isCompleted(curItem.path);
            UiHelper.addSheetRow(this, list, bs, R.drawable.ic_check_circle, done ? "Mark Unplayed" : "Mark Completed", done ? "Completed" : null, false, () -> {
                boolean next = !done;
                prefs.setCompleted(curItem.path, next);
                if (next) prefs.savePosition(curItem.path, 0L);
                showHud(next ? "Marked Completed" : "Marked Unplayed");
            });
            UiHelper.addSheetRow(this, list, bs, R.drawable.ic_tune, "Lock Decoder for This File Only", fileDec >= 0 ? decLabels[fileDec] : "Global", false, () -> showPerFileDecoderDialog(curItem));
        }
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_info, "Live Diagnostics & Codec Info", decLabels[activeDecoder], false, () -> PlayerDialogsHelper.showDiagnosticsDialog(this, this));
        UiHelper.addSheetRow(this, list, bs, R.drawable.ic_settings, "Player Settings", "Gestures & preferences", false, () -> startActivity(new Intent(this, SettingsActivity.class)));

        bs.setOnDismissListener(d -> endModal(token));
        bs.show();
    }

    private void showPerFileDecoderDialog(VideoItem item) {
        final int token = beginModal();
        String[] opts = {"Use Global Setting", "Force Auto", "Force HW", "Force HW+", "Force SW"};
        int cur = prefs.getFileDecoderMode(item.path);
        int sel = cur < 0 ? 0 : cur + 1;
        AlertDialog dlg = UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Decoder for This File")
                .setSingleChoiceItems(opts, sel, (d, w) -> {
                    prefs.setFileDecoderMode(item.path, w == 0 ? -1 : w - 1);
                    d.dismiss();
                    long pos = mMediaPlayer != null ? seekCoordinator.getAnchorTime(mMediaPlayer.getTime(), SystemClock.elapsedRealtime()) : 0L;
                    Boolean dp = applyResolvedOrientation(item);
                    startMedia(item.path, item.path, item, currentProbe, ++playbackSeq, dp, null);
                    if (pos > 2000L) {
                        pendingResumeMs = pos;
                        pendingResumeApplied = false;
                    }
                    showHud(opts[w]);
                })
                .setNegativeButton("Cancel", null));
        dlg.setOnDismissListener(d -> endModal(token));
    }

    private void showSubtitleToolsChoice() {
        final int token = beginModal();
        String[] opts = {"Subtitle Appearance (Size, Color, Box, Outline)", "Subtitle Synchronization (" + subDelayMs + " ms)", "Select Subtitle Track"};
        AlertDialog dlg = UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Subtitles")
                .setItems(opts, (d, w) -> {
                    if (w == 0) PlayerDialogsHelper.showSubtitleAppearanceSheet(this, this);
                    else if (w == 1) showSubtitleDelayDialog();
                    else showTrackDialog(false);
                }));
        dlg.setOnDismissListener(d -> endModal(token));
    }

    private void applyDecoderMode(int mode, boolean onlyThisFile) {
        if (mMediaPlayer == null || PlaylistHolder.currentList.isEmpty()) return;
        VideoItem it = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
        if (onlyThisFile && it.path != null) {
            prefs.setFileDecoderMode(it.path, mode);
        } else {
            decoderMode = mode;
            prefs.setDecoderMode(mode);
            if (it.path != null) prefs.setFileDecoderMode(it.path, -1);
        }
        long pos = seekCoordinator.getAnchorTime(mMediaPlayer.getTime(), SystemClock.elapsedRealtime());
        String p = (it.isVaultItem && tempVaultFile != null) ? tempVaultFile.getAbsolutePath() : it.path;
        Boolean desiredPortrait = applyResolvedOrientation(it);
        startMedia(p, it.path, it, currentProbe, ++playbackSeq, desiredPortrait, null);
        if (pos > 3000) {
            pendingResumeMs = pos;
            pendingResumeApplied = false;
        }
        showHud((onlyThisFile ? "File Decoder: " : "Decoder: ") + new String[]{"Auto", "HW", "HW+", "SW"}[mode]);
    }

    private void toggleOrientation() {
        setRequestedOrientation(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    private Dialog createRoundedTrackDialog(View root) {
        UiHelper.capScrollHeight(root.findViewById(R.id.trackScrollView), 0.48f);
        Dialog dialog = new Dialog(this);
        dialog.setContentView(root);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setLayout(Math.min((int) (getResources().getDisplayMetrics().widthPixels * 0.88f), UiHelper.dp(this, 380)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        return dialog;
    }

    private CheckBox makeDialogCheck(String text, boolean checked, View.OnClickListener click) {
        CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setTextColor(0xFFF3F4F6);
        cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        cb.setButtonTintList(ColorStateList.valueOf(prefs.getAccentColor()));
        cb.setChecked(checked);
        cb.setMinimumHeight(UiHelper.dp(this, 44));
        int pH = UiHelper.dp(this, 8);
        int pV = UiHelper.dp(this, 8);
        cb.setPadding(pH, pV, pH, pV);
        cb.setOnClickListener(click);
        return cb;
    }

    private void showAudioEffectDialog() {
        final int token = beginModal();
        View root = getLayoutInflater().inflate(R.layout.dialog_tracks, null);
        ((TextView) root.findViewById(R.id.tvDialogTitle)).setText("Audio Boost & Sync");
        root.findViewById(R.id.rowOpenExternal).setVisibility(View.GONE);
        LinearLayout list = root.findViewById(R.id.trackListContainer);
        Dialog dialog = createRoundedTrackDialog(root);
        int[] boosts = {100, 125, 150, 175, 200};
        String[] bNames = {"Volume 100% (Normal)", "Volume Boost 125%", "Volume Boost 150%", "Volume Boost 175%", "Volume Boost 200% (Max)"};
        for (int i = 0; i < boosts.length; i++) {
            int bv = boosts[i];
            list.addView(makeDialogCheck(bNames[i], volumeBoost == bv, v -> {
                volumeBoost = bv;
                prefs.setDefaultVolumeBoost(bv);
                isMuted = false;
                applyMuteState();
                dialog.dismiss();
                showHud("Boost: " + volumeBoost + "%");
            }));
        }
        TextView syncLabel = new TextView(this);
        syncLabel.setText("Audio Delay: " + audioDelayMs + " ms");
        syncLabel.setTextColor(prefs.getAccentColor());
        syncLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        syncLabel.setTypeface(Typeface.DEFAULT_BOLD);
        syncLabel.setPadding(UiHelper.dp(this, 8), UiHelper.dp(this, 12), UiHelper.dp(this, 8), UiHelper.dp(this, 4));
        list.addView(syncLabel);

        list.addView(makeDialogCheck("Audio Sync: -100 ms", false, v -> {
            ((CheckBox) v).setChecked(false);
            audioDelayMs -= 100;
            if (mMediaPlayer != null) mMediaPlayer.setAudioDelay(audioDelayMs * 1000L);
            syncLabel.setText("Audio Delay: " + audioDelayMs + " ms");
            showHud("Audio Delay: " + audioDelayMs + "ms");
        }));
        list.addView(makeDialogCheck("Audio Sync: +100 ms", false, v -> {
            ((CheckBox) v).setChecked(false);
            audioDelayMs += 100;
            if (mMediaPlayer != null) mMediaPlayer.setAudioDelay(audioDelayMs * 1000L);
            syncLabel.setText("Audio Delay: " + audioDelayMs + " ms");
            showHud("Audio Delay: " + audioDelayMs + "ms");
        }));
        list.addView(makeDialogCheck("Reset Audio Sync (0 ms)", audioDelayMs == 0, v -> {
            audioDelayMs = 0;
            if (mMediaPlayer != null) mMediaPlayer.setAudioDelay(0);
            dialog.dismiss();
            showHud("Audio Sync Reset");
        }));
        root.findViewById(R.id.rowTrackSettings).setOnClickListener(v -> { dialog.dismiss(); startActivity(new Intent(this, SettingsActivity.class)); });
        dialog.setOnDismissListener(d -> endModal(token));
        dialog.show();
    }

    private void showTrackDialog(boolean isAudio) {
        if (mMediaPlayer == null) return;
        final int token = beginModal();
        MediaPlayer.TrackDescription[] tracks = isAudio ? mMediaPlayer.getAudioTracks() : mMediaPlayer.getSpuTracks();
        if (tracks == null) tracks = new MediaPlayer.TrackDescription[0];
        View root = getLayoutInflater().inflate(R.layout.dialog_tracks, null);
        ((TextView) root.findViewById(R.id.tvDialogTitle)).setText(isAudio ? "Audio Track" : "Subtitle");
        int accent = prefs.getAccentColor();
        ImageView ivExt = root.findViewById(R.id.ivOpenExternal);
        TextView tvExt = root.findViewById(R.id.tvOpenExternal);
        if (ivExt != null) ivExt.setImageTintList(ColorStateList.valueOf(accent));
        if (tvExt != null) tvExt.setTextColor(accent);
        root.findViewById(R.id.rowOpenExternal).setVisibility(isAudio ? View.GONE : View.VISIBLE);
        LinearLayout list = root.findViewById(R.id.trackListContainer);
        Dialog dialog = createRoundedTrackDialog(root);
        root.findViewById(R.id.rowOpenExternal).setOnClickListener(v -> {
            dialog.dismiss();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, 202);
        });
        int currentId = isAudio ? mMediaPlayer.getAudioTrack() : mMediaPlayer.getSpuTrack();
        for (MediaPlayer.TrackDescription td : tracks) {
            String nm = td.name == null || td.name.trim().isEmpty() ? (isAudio ? "Audio Track" : "Subtitle") : td.name.trim();
            list.addView(makeDialogCheck(nm, td.id == currentId, v -> {
                if (mMediaPlayer != null) {
                    if (isAudio) mMediaPlayer.setAudioTrack(td.id);
                    else mMediaPlayer.setSpuTrack(td.id);
                }
                dialog.dismiss();
            }));
        }
        if (tracks.length == 0) {
            TextView empty = new TextView(this);
            empty.setText(isAudio ? "No audio tracks" : "No subtitles found");
            empty.setTextColor(0xFF9CA3AF);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            int p = UiHelper.dp(this, 10);
            empty.setPadding(p, p, p, p);
            list.addView(empty);
        }
        root.findViewById(R.id.rowTrackSettings).setOnClickListener(v -> {
            dialog.dismiss();
            if (isAudio) showAudioEffectDialog();
            else PlayerDialogsHelper.showSubtitleAppearanceSheet(this, this);
        });
        dialog.setOnDismissListener(d -> endModal(token));
        dialog.show();
    }

    private void showSpeedDialog() {
        final int token = beginModal();
        BottomSheetDialog bs = new BottomSheetDialog(this);
        View root = getLayoutInflater().inflate(R.layout.sheet_speed, null);
        bs.setContentView(root);
        UiHelper.setupBottomSheet(bs);

        int accent = prefs.getAccentColor();
        int accentSoft = prefs.getAccentSoftColor();
        GradientDrawable activeChipBg = new GradientDrawable();
        activeChipBg.setColor(accent);
        activeChipBg.setCornerRadius(UiHelper.dp(this, 18));

        TextView tvVal = root.findViewById(R.id.tvSpeedValue);
        SeekBar sb = root.findViewById(R.id.speedSeekBar);
        LinearLayout presetsRow = root.findViewById(R.id.speedPresetsRow);
        Switch swPitch = root.findViewById(R.id.swSpeedPitch);

        tvVal.setTextColor(accent);
        sb.setProgressTintList(ColorStateList.valueOf(accent));

        if (swPitch != null) {
            boolean pOn = prefs.isPitchPreserveSpeed();
            swPitch.setChecked(pOn);
            swPitch.setThumbTintList(ColorStateList.valueOf(pOn ? accent : 0xFF9CA3AF));
            swPitch.setTrackTintList(ColorStateList.valueOf(pOn ? accentSoft : 0xFF232836));
            swPitch.setOnCheckedChangeListener((b, chk) -> {
                swPitch.setThumbTintList(ColorStateList.valueOf(chk ? accent : 0xFF9CA3AF));
                swPitch.setTrackTintList(ColorStateList.valueOf(chk ? accentSoft : 0xFF232836));
                prefs.raw().edit().putBoolean("pitch_preserve", chk).apply();
                showHud(chk ? "Pitch Preservation: ON" : "Pitch Preservation: OFF");
            });
        }

        int initProg = Math.max(0, Math.min(75, Math.round((currentSpeed - 0.25f) / 0.05f)));
        sb.setProgress(initProg);
        tvVal.setText(String.format(Locale.US, "%.2fx", currentSpeed));

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                currentSpeed = 0.25f + (progress * 0.05f);
                tvVal.setText(String.format(Locale.US, "%.2fx", currentSpeed));
                if (fromUser && mMediaPlayer != null) mMediaPlayer.setRate(currentSpeed);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                prefs.setDefaultSpeed(currentSpeed);
            }
        });

        float[] presetVals = {0.5f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f, 4.0f};
        for (float pv : presetVals) {
            TextView chip = new TextView(this);
            chip.setText(String.format(Locale.US, "%.2gx", pv));
            boolean isCur = Math.abs(currentSpeed - pv) < 0.03f;
            chip.setTextColor(isCur ? Color.WHITE : 0xFFE5E7EB);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setGravity(Gravity.CENTER);
            if (isCur) chip.setBackground(activeChipBg.getConstantState().newDrawable());
            else chip.setBackgroundResource(R.drawable.bg_chip_pill);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, UiHelper.dp(this, 40), 1f);
            int marginH = UiHelper.dp(this, 2);
            lp.setMargins(marginH, 0, marginH, 0);
            chip.setOnClickListener(v -> {
                currentSpeed = pv;
                if (mMediaPlayer != null) mMediaPlayer.setRate(pv);
                prefs.setDefaultSpeed(pv);
                sb.setProgress(Math.min(75, Math.round((pv - 0.25f) / 0.05f)));
                tvVal.setText(String.format(Locale.US, "%.2fx", pv));
                showHud("Speed: " + String.format(Locale.US, "%.2gx", pv));
            });
            presetsRow.addView(chip, lp);
        }

        root.findViewById(R.id.btnSpeedReset).setOnClickListener(v -> {
            currentSpeed = 1.0f;
            if (mMediaPlayer != null) mMediaPlayer.setRate(1.0f);
            prefs.setDefaultSpeed(1.0f);
            sb.setProgress(15);
            tvVal.setText("1.00x");
            showHud("Speed: 1.0x");
        });

        bs.setOnDismissListener(d2 -> endModal(token));
        bs.show();
    }

    private void showSubtitleDelayDialog() {
        final int token = beginModal();
        String[] dl = {"-500 ms", "-100 ms", "0 ms (Reset)", "+100 ms", "+500 ms"};
        long[] dv = {-500, -100, 0, 100, 500};
        AlertDialog dlg = UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Subtitle Sync (" + subDelayMs + " ms)")
                .setItems(dl, (d, k) -> {
                    subDelayMs = dv[k] == 0 ? 0 : subDelayMs + dv[k];
                    if (mMediaPlayer != null) mMediaPlayer.setSpuDelay(subDelayMs * 1000L);
                    showHud("Sub Delay: " + subDelayMs + "ms");
                }));
        dlg.setOnDismissListener(d -> endModal(token));
    }

    @Override
    protected void onActivityResult(int req, int res, @Nullable Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 202 && res == RESULT_OK && data != null && data.getData() != null && mMediaPlayer != null) {
            Uri uri = data.getData();
            String name = resolveDisplayName(uri);
            if (!name.contains(".")) name += ".srt";
            File copied = copyUriToCache(uri, "ext_sub_" + System.currentTimeMillis() + "_" + name);
            if (copied != null) {
                if (tempSubFile != null && tempSubFile.exists()) tempSubFile.delete();
                tempSubFile = copied;
                mMediaPlayer.addSlave(Media.Slave.Type.Subtitle, Uri.fromFile(copied), true);
            } else {
                mMediaPlayer.addSlave(Media.Slave.Type.Subtitle, uri, true);
            }
            showHud("Subtitle loaded");
        }
    }

    private static final String[] ASPECT_NAMES = {"Best Fit", "16:9", "4:3", "1:1", "21:9 Cinema", "18:9", "Crop (Fill)", "Stretch"};

    private void showAspectRatioPicker() {
        final int token = beginModal();
        String[] opts = new String[ASPECT_NAMES.length + 1];
        System.arraycopy(ASPECT_NAMES, 0, opts, 0, ASPECT_NAMES.length);
        opts[ASPECT_NAMES.length] = "Reset Pinch Zoom (" + Math.round(zoomScale * 100f) + "%)";
        AlertDialog dlg = UiHelper.showDialog(UiHelper.dialogBuilder(this)
                .setTitle("Aspect Ratio & Zoom")
                .setSingleChoiceItems(opts, ratioMode, (d, w) -> {
                    d.dismiss();
                    if (w == ASPECT_NAMES.length) {
                        zoomScale = 1.0f;
                        applyRatioMode();
                        showHud("Zoom Reset (100%)");
                    } else {
                        ratioMode = w;
                        zoomScale = 1.0f;
                        applyRatioMode();
                        showHud("Ratio: " + ASPECT_NAMES[ratioMode]);
                    }
                }));
        dlg.setOnDismissListener(d -> endModal(token));
    }

    private void applyRatioMode() {
        if (mMediaPlayer == null) return;
        switch (ratioMode) {
            case 0: mMediaPlayer.setAspectRatio(null); mMediaPlayer.setScale(0); break;
            case 1: mMediaPlayer.setAspectRatio("16:9"); mMediaPlayer.setScale(0); break;
            case 2: mMediaPlayer.setAspectRatio("4:3"); mMediaPlayer.setScale(0); break;
            case 3: mMediaPlayer.setAspectRatio("1:1"); mMediaPlayer.setScale(0); break;
            case 4: mMediaPlayer.setAspectRatio("21:9"); mMediaPlayer.setScale(0); break;
            case 5: mMediaPlayer.setAspectRatio("18:9"); mMediaPlayer.setScale(0); break;
            case 6:
                mMediaPlayer.setAspectRatio(null);
                float base = getBaseFitScale();
                mMediaPlayer.setScale(base > 0f ? base * 1.35f : 1.35f);
                break;
            case 7:
            default:
                if (mVideoLayout != null && mVideoLayout.getWidth() > 0 && mVideoLayout.getHeight() > 0) {
                    mMediaPlayer.setAspectRatio(mVideoLayout.getWidth() + ":" + mVideoLayout.getHeight());
                }
                mMediaPlayer.setScale(0);
                break;
        }
    }

    private void cycleAspectRatio() {
        if (mMediaPlayer == null) return;
        ratioMode = (ratioMode + 1) % ASPECT_NAMES.length;
        zoomScale = 1.0f;
        applyRatioMode();
        showHud("Ratio: " + ASPECT_NAMES[ratioMode]);
    }

    private void applyVideoTransform() {
        if (mVideoLayout == null) return;
        mVideoLayout.setRotation(videoRotationDeg);
        float fitFactor = 1.0f;
        if ((videoRotationDeg == 90 || videoRotationDeg == 270) && mVideoLayout.getWidth() > 0 && mVideoLayout.getHeight() > 0) {
            float lw = mVideoLayout.getWidth();
            float lh = mVideoLayout.getHeight();
            fitFactor = Math.min(lw / lh, lh / lw);
        }
        mVideoLayout.setScaleX((isMirrored ? -1f : 1f) * fitFactor);
        mVideoLayout.setScaleY(fitFactor);
    }

    private float getBaseFitScale() {
        if (mVideoLayout == null || mMediaPlayer == null) return 0f;
        int lw = mVideoLayout.getWidth();
        int lh = mVideoLayout.getHeight();
        if (lw <= 0 || lh <= 0) return 0f;
        int vw = 0, vh = 0;
        if (PlaylistHolder.currentIndex >= 0 && PlaylistHolder.currentIndex < PlaylistHolder.currentList.size()) {
            VideoItem cur = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
            vw = cur.width;
            vh = cur.height;
        }
        if (vw <= 0 || vh <= 0) {
            Media.VideoTrack vt = mMediaPlayer.getCurrentVideoTrack();
            if (vt != null && vt.width > 0 && vt.height > 0) {
                vw = vt.width;
                vh = vt.height;
                if (vt.orientation == Media.VideoTrack.Orientation.LeftTop
                        || vt.orientation == Media.VideoTrack.Orientation.LeftBottom
                        || vt.orientation == Media.VideoTrack.Orientation.RightTop
                        || vt.orientation == Media.VideoTrack.Orientation.RightBottom) {
                    int tmp = vw;
                    vw = vh;
                    vh = tmp;
                }
            }
        }
        if (vw <= 0 || vh <= 0) return 0f;
        return Math.min(lw / (float) vw, lh / (float) vh);
    }

    private SurfaceView findVideoSurfaceView(View v) {
        if (v instanceof SurfaceView) {
            SurfaceView sv = (SurfaceView) v;
            if (sv.getWidth() > 0 && sv.getHolder().getSurface().isValid()) return sv;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                SurfaceView s = findVideoSurfaceView(vg.getChildAt(i));
                if (s != null) return s;
            }
        }
        return null;
    }

    private void takeScreenshot() {
        try {
            SurfaceView sv = findVideoSurfaceView(mVideoLayout);
            if (sv == null || sv.getWidth() <= 0 || !sv.getHolder().getSurface().isValid()) {
                Toast.makeText(this, "Screenshot unavailable", Toast.LENGTH_SHORT).show();
                return;
            }
            Bitmap bmp = Bitmap.createBitmap(sv.getWidth(), sv.getHeight(), Bitmap.Config.ARGB_8888);
            PixelCopy.request(sv, bmp, res -> {
                if (res == PixelCopy.SUCCESS) {
                    try {
                        ContentValues cv = new ContentValues();
                        cv.put(MediaStore.Images.Media.DISPLAY_NAME, "SuiiPlayer_" + System.currentTimeMillis() + ".jpg");
                        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/SuiiPlayer");
                        }
                        Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                        if (uri != null) {
                            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                                if (os != null) {
                                    bmp.compress(Bitmap.CompressFormat.JPEG, 95, os);
                                    Toast.makeText(this, "Saved to Pictures/SuiiPlayer", Toast.LENGTH_SHORT).show();
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                } else {
                    Toast.makeText(this, "Screenshot failed", Toast.LENGTH_SHORT).show();
                }
            }, handler);
        } catch (Exception e) {
            Toast.makeText(this, "Screenshot failed", Toast.LENGTH_SHORT).show();
        }
    }

    private void setupGestures() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        ScaleGestureDetector sgd = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                if (!prefs.isGesturePinch() || isLocked || mMediaPlayer == null) return false;
                float sens = prefs.getPinchSensitivity();
                float adjFactor = Math.max(0.5f, 1.0f + (d.getScaleFactor() - 1.0f) * sens);
                zoomScale = Math.max(0.5f, Math.min(4.0f, zoomScale * adjFactor));
                float baseFit = getBaseFitScale();
                mMediaPlayer.setAspectRatio(null);
                mMediaPlayer.setScale(baseFit > 0f ? baseFit * zoomScale : zoomScale);
                showHud("Zoom: " + Math.round(zoomScale * 100f) + "%");
                return true;
            }
        });
        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (isLocked) {
                    if (btnUnlock.getVisibility() == View.VISIBLE) {
                        handler.removeCallbacks(hideUnlockRun);
                        btnUnlock.setVisibility(View.GONE);
                    } else {
                        showUnlockBtnTemporarily();
                    }
                    return true;
                }
                if (!prefs.isGestureTap()) return true;
                if (controlsOverlay.getVisibility() == View.VISIBLE) {
                    handler.removeCallbacks(hideRun);
                    controlsOverlay.setVisibility(View.GONE);
                    hideSystemUI();
                } else {
                    showControls();
                }
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (isLocked || !prefs.isGestureDblTap() || mMediaPlayer == null) return true;
                float x = e.getX(), w = Math.max(1, findViewById(R.id.touchOverlay).getWidth());
                long step = prefs.getSeekSec() * 1000L;
                long now = SystemClock.elapsedRealtime();
                long basePos = seekCoordinator.getAnchorTime(mMediaPlayer.getTime(), now);
                if (x < w * 0.35f) {
                    if (now < dblTapExpireAt && dblTapDir == -1) dblTapAccumMs += step;
                    else { dblTapDir = -1; dblTapAccumMs = step; }
                    dblTapExpireAt = now + 750L;
                    long tgt = Math.max(0, basePos - step);
                    seekToPosition(tgt);
                    showSideSeekHud(false, "-" + (dblTapAccumMs / 1000L) + "s");
                } else if (x > w * 0.65f) {
                    if (now < dblTapExpireAt && dblTapDir == 1) dblTapAccumMs += step;
                    else { dblTapDir = 1; dblTapAccumMs = step; }
                    dblTapExpireAt = now + 750L;
                    long maxL = Math.max(totalLen, mMediaPlayer.getLength());
                    long tgt = maxL > 0 ? Math.min(maxL, basePos + step) : basePos + step;
                    seekToPosition(tgt);
                    showSideSeekHud(true, "+" + (dblTapAccumMs / 1000L) + "s");
                } else {
                    if (mMediaPlayer.isPlaying()) {
                        mMediaPlayer.pause();
                        btnPlayPause.setImageResource(R.drawable.ic_play);
                        updateMediaSessionState(PlaybackState.STATE_PAUSED);
                        showHud("Pause");
                    } else {
                        mMediaPlayer.play();
                        btnPlayPause.setImageResource(R.drawable.ic_pause);
                        updateMediaSessionState(PlaybackState.STATE_PLAYING);
                        showHud("Play");
                    }
                }
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                if (!isLocked && prefs.isGestureLongPress() && mMediaPlayer != null) {
                    isLongPressing = true;
                    float lpSpeed = prefs.getLongPressSpeed();
                    mMediaPlayer.setRate(lpSpeed);
                    tvFastBadge.setText(String.format(Locale.US, "%.2gx Fast Play", lpSpeed));
                    tvFastBadge.setVisibility(View.VISIBLE);
                }
            }
        });

        findViewById(R.id.touchOverlay).setOnTouchListener(new View.OnTouchListener() {
            float sx, sy, sb;
            int sv, mode = 0;
            long startTimePos = 0, lastSwipeTarget = 0;
            boolean wasPinching = false;

            @Override public boolean onTouch(View v, MotionEvent e) {
                sgd.onTouchEvent(e);
                if (e.getPointerCount() > 1 || sgd.isInProgress()) {
                    wasPinching = true;
                    mode = 0;
                    if (isLongPressing) {
                        isLongPressing = false;
                        if (mMediaPlayer != null) mMediaPlayer.setRate(currentSpeed);
                        tvFastBadge.setVisibility(View.GONE);
                    }
                    return true;
                }
                gd.onTouchEvent(e);
                if (e.getAction() == MotionEvent.ACTION_UP && isLongPressing) {
                    isLongPressing = false;
                    if (mMediaPlayer != null) mMediaPlayer.setRate(currentSpeed);
                    tvFastBadge.setVisibility(View.GONE);
                }
                if (isLocked || mMediaPlayer == null) return true;
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    wasPinching = false;
                    sx = e.getX(); sy = e.getY(); mode = 0;
                    sv = am != null ? am.getStreamVolume(AudioManager.STREAM_MUSIC) : 0;
                    float b = getWindow().getAttributes().screenBrightness;
                    if (b < 0f) {
                        try {
                            int sysB = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
                            sb = Math.max(0.01f, Math.min(1f, sysB / 255f));
                        } catch (Exception ignored) {
                            sb = 0.5f;
                        }
                    } else {
                        sb = b;
                    }
                    startTimePos = seekCoordinator.getAnchorTime(mMediaPlayer.getTime(), SystemClock.elapsedRealtime());
                    lastSwipeTarget = startTimePos;
                    return true;
                }
                if (wasPinching) {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) wasPinching = false;
                    return true;
                }
                int w = Math.max(1, v.getWidth()), h = Math.max(1, v.getHeight());
                long spanMs = prefs.getSwipeSeekSpanSec() * 1000L;
                float sens = prefs.getVerticalSensitivity();
                if (action == MotionEvent.ACTION_MOVE) {
                    float dx = e.getX() - sx, dy = sy - e.getY();
                    if (mode == 0 && (Math.abs(dx) > 28 || Math.abs(dy) > 22)) {
                        if (Math.abs(dy) > Math.abs(dx)) {
                            int touchSide = sx < w / 2f ? 0 : 1;
                            if (prefs.isGestureVol() && touchSide == prefs.getVolumeSide()) mode = 2;
                            else if (prefs.isGestureBright() && touchSide == prefs.getBrightSide()) mode = 1;
                        } else if (prefs.isGestureSwipeSeek()) {
                            mode = 3;
                        }
                    }
                    if (mode == 1) {
                        float nb = Math.max(0.01f, Math.min(1f, sb + (dy / h) * sens));
                        WindowManager.LayoutParams lp = getWindow().getAttributes();
                        lp.screenBrightness = nb;
                        getWindow().setAttributes(lp);
                        showTopHud(false, Math.round(nb * 100));
                    } else if (mode == 2 && am != null) {
                        if (isMuted) {
                            isMuted = false;
                            applyMuteState();
                        }
                        int mv = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                        int nv = Math.max(0, Math.min(mv, Math.round(sv + (dy / h) * sens * mv)));
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, nv, 0);
                        showTopHud(true, Math.round((nv / (float) mv) * 100));
                    } else if (mode == 3) {
                        long dt = (long) ((dx / w) * spanMs), maxL = Math.max(totalLen, mMediaPlayer.getLength());
                        lastSwipeTarget = maxL > 0 ? Math.max(0, Math.min(maxL, startTimePos + dt)) : Math.max(0, startTimePos + dt);
                        showSeekHud(lastSwipeTarget, lastSwipeTarget - startTimePos);
                        updateSeekUi(lastSwipeTarget, maxL);
                        requestSeek(lastSwipeTarget, false, true, false);
                    }
                } else if (action == MotionEvent.ACTION_UP) {
                    if (mode == 3) {
                        requestSeek(lastSwipeTarget, true, true, true);
                    }
                    if (mode != 0) {
                        handler.removeCallbacks(hideHudRun);
                        handler.postDelayed(hideHudRun, 450);
                    }
                }
                return true;
            }
        });
    }

    private void showSideSeekHud(boolean right, String text) {
        handler.removeCallbacks(hideHudRun);
        topHudPill.setVisibility(View.GONE);
        seekHudContainer.setVisibility(View.GONE);
        tvGestureHud.setVisibility(View.GONE);
        if (right) {
            tvLeftSeekHud.setVisibility(View.GONE);
            tvRightSeekHud.setText(text);
            tvRightSeekHud.setVisibility(View.VISIBLE);
        } else {
            tvRightSeekHud.setVisibility(View.GONE);
            tvLeftSeekHud.setText(text);
            tvLeftSeekHud.setVisibility(View.VISIBLE);
        }
        handler.postDelayed(hideHudRun, 750);
    }

    private void showTopHud(boolean isVol, int pct) {
        handler.removeCallbacks(hideHudRun);
        int clamped = Math.max(0, Math.min(100, pct));
        topHudPill.setVisibility(View.VISIBLE);
        seekHudContainer.setVisibility(View.GONE);
        tvGestureHud.setVisibility(View.GONE);
        tvLeftSeekHud.setVisibility(View.GONE);
        tvRightSeekHud.setVisibility(View.GONE);
        tvTopHudPercent.setText(clamped + "%");
        ivTopHudIcon.setImageResource(isVol ? (clamped == 0 ? R.drawable.ic_mute : R.drawable.ic_volume) : R.drawable.ic_brightness);
        handler.postDelayed(hideHudRun, 700);
    }

    private void showSeekHud(long targetMs, long deltaMs) {
        handler.removeCallbacks(hideHudRun);
        seekHudContainer.setVisibility(View.VISIBLE);
        topHudPill.setVisibility(View.GONE);
        tvGestureHud.setVisibility(View.GONE);
        tvLeftSeekHud.setVisibility(View.GONE);
        tvRightSeekHud.setVisibility(View.GONE);
        tvSeekTarget.setText(fmt(targetMs));
        tvSeekDelta.setText("[" + (deltaMs >= 0 ? "+" : "-") + fmt(Math.abs(deltaMs)) + "]");
        handler.postDelayed(hideHudRun, 800);
    }

    private void showUnlockBtnTemporarily() {
        handler.removeCallbacks(hideUnlockRun);
        btnUnlock.setVisibility(View.VISIBLE);
        handler.postDelayed(hideUnlockRun, 3000L);
    }

    private void showControls() {
        if (isModalOpen || isLocked) return;
        showSystemBars();
        controlsOverlay.setVisibility(View.VISIBLE);
        scheduleHide();
    }

    @Override
    public void showHud(String t) {
        handler.removeCallbacks(hideHudRun);
        tvGestureHud.setText(t);
        tvGestureHud.setVisibility(View.VISIBLE);
        topHudPill.setVisibility(View.GONE);
        seekHudContainer.setVisibility(View.GONE);
        tvLeftSeekHud.setVisibility(View.GONE);
        tvRightSeekHud.setVisibility(View.GONE);
        handler.postDelayed(hideHudRun, 800);
    }

    private void scheduleHide() {
        handler.removeCallbacks(hideRun);
        handler.postDelayed(hideRun, prefs.getAutoHideMs());
    }

    private String fmt(long ms) {
        if (ms <= 0) return "00:00";
        long s = ms / 1000, hr = s / 3600, m = (s % 3600) / 60, sc = s % 60;
        return hr > 0 ? String.format(Locale.US, "%d:%02d:%02d", hr, m, sc) : String.format(Locale.US, "%02d:%02d", m, sc);
    }

    private void saveCurrentPos() {
        if (mMediaPlayer != null && PlaylistHolder.currentList != null && PlaylistHolder.currentIndex >= 0 && PlaylistHolder.currentIndex < PlaylistHolder.currentList.size()) {
            VideoItem vi = PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
            if (!vi.isVaultItem && vi.path != null) {
                long rawTime = mMediaPlayer.getTime();
                long t = seekCoordinator.getAnchorTime(rawTime, SystemClock.elapsedRealtime());
                long len = Math.max(totalLen, vi.duration);
                if (rawTime < 0 && t == 0) return;
                if (len > 3000 && t >= len - 1500) {
                    prefs.savePosition(vi.path, 0L);
                    prefs.setCompleted(vi.path, true);
                } else {
                    prefs.savePosition(vi.path, t);
                }
            }
        }
    }

    private void cleanupVaultPlay() {
        if (activeVaultItem != null) { vaultManager.reLockIfNeeded(activeVaultItem); activeVaultItem = null; }
        if (tempVaultFile != null && tempVaultFile.exists()) tempVaultFile.delete();
        tempVaultFile = null;
    }

    // --- PlayerDialogsHelper.Host implementation ---
    @Override public PrefsManager getPrefs() { return prefs; }
    @Override public MediaPlayer getMediaPlayer() { return mMediaPlayer; }
    @Override public long getCurrentPositionMs() {
        return mMediaPlayer != null ? seekCoordinator.getAnchorTime(mMediaPlayer.getTime(), SystemClock.elapsedRealtime()) : 0L;
    }
    @Override public long getTotalLengthMs() {
        return mMediaPlayer != null ? Math.max(totalLen, mMediaPlayer.getLength()) : totalLen;
    }
    @Override public VideoItem getCurrentItem() {
        if (PlaylistHolder.currentList == null || PlaylistHolder.currentIndex < 0 || PlaylistHolder.currentIndex >= PlaylistHolder.currentList.size()) return null;
        return PlaylistHolder.currentList.get(PlaylistHolder.currentIndex);
    }
    @Override public void seekImmediate(long posMs) {
        requestSeek(posMs, true, true, true);
        showHud("Jumped to " + fmt(posMs));
    }
    @Override public void applyEqualizer(MediaPlayer.Equalizer eq, int presetIdx) {
        eqPresetIndex = presetIdx;
        if (mMediaPlayer != null) mMediaPlayer.setEqualizer(eq);
    }
    @Override public void onSubtitleStyleChanged() {
        rebuildLibVlcAndResume("Subtitle Style Applied");
    }
    @Override public void onVideoFilterChanged() {
        rebuildLibVlcAndResume("Picture Filters Updated");
    }
    @Override public void onVideoRotationChanged(int degrees) {
        videoRotationDeg = degrees % 360;
        applyVideoTransform();
    }
    @Override public void scheduleSleepTimer(long delayMs, boolean atEndOfVideo, boolean atEndOfQueue) {
        handler.removeCallbacks(sleepStopRun);
        sleepAtEnd = atEndOfVideo;
        sleepAtQueueEnd = atEndOfQueue;
        if (!atEndOfVideo && !atEndOfQueue && delayMs > 0L) {
            handler.postDelayed(sleepStopRun, delayMs);
        }
    }
    @Override public void cancelSleepTimer() {
        handler.removeCallbacks(sleepStopRun);
        sleepAtEnd = false;
        sleepAtQueueEnd = false;
    }
    @Override public boolean isSleepAtEnd() { return sleepAtEnd; }
    @Override public boolean isSleepAtQueueEnd() { return sleepAtQueueEnd; }
    @Override public int getVideoRotationDeg() { return videoRotationDeg; }
    @Override public String buildDiagnosticsText() {
        return MediaProbeHelper.buildDiagnosticsText(
                getCurrentItem(), currentProbe, mCurrentMedia, activeDecoder,
                decoderMode, prefs.getAudioOutputMode(), currentSpeed);
    }
    @Override public String formatTime(long ms) { return fmt(ms); }

    @Override
    protected void onStart() {
        super.onStart();
        if (mMediaPlayer != null && mVideoLayout != null && !mMediaPlayer.getVLCVout().areViewsAttached()) {
            mMediaPlayer.attachViews(mVideoLayout, null, true, false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isMuted) applyMuteState();
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveCurrentPos();
        boolean pip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
        if (!isBgPlay && !pip) {
            if (mMediaPlayer != null && mMediaPlayer.isPlaying()) {
                mMediaPlayer.pause();
                updateMediaSessionState(PlaybackState.STATE_PAUSED);
            }
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        boolean pip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
        if (!isBgPlay && !pip && !isChangingConfigurations() && mMediaPlayer != null && mMediaPlayer.getVLCVout().areViewsAttached()) {
            mMediaPlayer.detachViews();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        playbackSeq++;
        pendingPlayStartRun = null;
        volumeRampHandler.removeCallbacksAndMessages(null);
        handler.removeCallbacksAndMessages(null);
        playerBgExec.shutdownNow();
        if (noisyReceiverRegistered) {
            try { unregisterReceiver(noisyReceiver); } catch (Exception ignored) {}
            noisyReceiverRegistered = false;
        }
        if (mediaSession != null) {
            try { mediaSession.setActive(false); mediaSession.release(); } catch (Exception ignored) {}
            mediaSession = null;
        }
        saveCurrentPos();
        if (focusListener != null) {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) am.abandonAudioFocus(focusListener);
        }
        if (mMediaPlayer != null) {
            mMediaPlayer.setVolume(0);
            mMediaPlayer.stop();
            mMediaPlayer.getVLCVout().removeCallback(vlcVoutCallback);
            if (mMediaPlayer.getVLCVout().areViewsAttached()) {
                mMediaPlayer.detachViews();
            }
            mMediaPlayer.release();
            mMediaPlayer = null;
        }
        if (mCurrentMedia != null) {
            try { mCurrentMedia.release(); } catch (Exception ignored) {}
            mCurrentMedia = null;
        }
        if (mLibVLC != null) { mLibVLC.release(); mLibVLC = null; }
        cleanupVaultPlay();
        if (tempSubFile != null && tempSubFile.exists()) tempSubFile.delete();
        if (tempIntentVideoFile != null && tempIntentVideoFile.exists()) tempIntentVideoFile.delete();
    }
}
