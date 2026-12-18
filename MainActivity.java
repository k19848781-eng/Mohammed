package com.mohammed.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.ImageView;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import okhttp3.OkHttpClient;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.cache.CacheWriter;
import java.util.concurrent.ConcurrentHashMap;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.NetworkInterface;
import java.net.URL;
import java.util.Collections;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    static final String PLAYLIST_URL = "https://raw.githubusercontent.com/k19848781-eng/Mohammed/main/playlist.m3u";
    // Channel logos live in the "logos" folder of the GitHub repo: logos/<channel name>.png
    static final String LOGOS_BASE = "https://raw.githubusercontent.com/k19848781-eng/Mohammed/main/logos/";
    static final String USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20";

    // Reads MPEG-TS streams (HEVC/H.264 + AAC) as tolerantly as VLC does: pictures may start on
    // any key-frame type, and the picture units are detected even without AUD markers
    static final androidx.media3.extractor.DefaultExtractorsFactory TS_EXTRACTORS =
            new androidx.media3.extractor.DefaultExtractorsFactory().setTsExtractorFlags(
                    androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES
                    | androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
                    | androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS);

    // HLS (.m3u8) fix for "sound but no picture": do NOT trust the playlist's CODECS line (which can
    // be missing/wrong for HEVC and makes the player drop the video track). Read the real stream.
    static androidx.media3.exoplayer.hls.HlsMediaSource.Factory tolerantHls(
            androidx.media3.datasource.DataSource.Factory ds) {
        return new androidx.media3.exoplayer.hls.HlsMediaSource.Factory(ds)
                .setAllowChunklessPreparation(false)
                .setExtractorFactory(new androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory(
                        androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES
                        | androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS,
                        true));
    }
    androidx.media3.datasource.DataSource.Factory baseDataSource;

    // When true, the Android software video decoder is tried before the hardware one
    static volatile boolean softVideo = false;
    static final androidx.media3.exoplayer.mediacodec.MediaCodecSelector VIDEO_SELECTOR =
            new androidx.media3.exoplayer.mediacodec.MediaCodecSelector() {
                @Override
                public java.util.List<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> getDecoderInfos(
                        String mimeType, boolean requiresSecureDecoder, boolean requiresTunnelingDecoder)
                        throws androidx.media3.exoplayer.mediacodec.MediaCodecUtil.DecoderQueryException {
                    java.util.List<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> l =
                            androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(
                                    mimeType, requiresSecureDecoder, requiresTunnelingDecoder);
                    if (softVideo && MimeTypes.isVideo(mimeType) && l.size() > 1) {
                        java.util.ArrayList<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> sorted =
                                new java.util.ArrayList<>(l);
                        java.util.Collections.sort(sorted, (a, b) ->
                                Boolean.compare(!a.softwareOnly, !b.softwareOnly));   // software first
                        return sorted;
                    }
                    return l;
                }
            };
    static final String CODE_URL = "https://raw.githubusercontent.com/k19848781-eng/Mohammed/main/code.txt";
    static final String DAT_URL = "https://raw.githubusercontent.com/k19848781-eng/Mohammed/main/playlist.dat";
    static final String DAT2_URL = "https://raw.githubusercontent.com/k19848781-eng/Mohammed/main/playlist2.dat";
    static final String DEFAULT_CODE = "1010";
    boolean checking = false;
    boolean blockedNow = false;
    TextView blocker;

    // Network capture / sniffing apps. If any is installed, the app will not play.
    static final String[] SNIFFERS = {
            "com.guoshi.httpcanary", "com.guoshi.httpcanary.premium",
            "app.greyshirts.sslcapture", "com.emanuelef.remote_capture",
            "com.egorovandmax.pcapdroid", "com.egorovandreyrm.pcapremote",
            "com.minhui.networkcapture", "com.reqable.android", "com.proxyman.android",
            "com.greaymitten.proxycapture", "com.evbadroid.packetcapture",
            "com.sniffer.vpn.capture", "com.daasuu.httpcapture", "com.telerik.fiddler",
            "net.portswigger.burp", "com.netsparker.httptoolkit",
            "com.fridatools", "com.elementary.frida", "re.frida.server",
            "de.robv.android.xposed.installer", "org.meowcat.edxposed.manager",
            "org.lsposed.manager", "io.github.lsposed.manager", "com.topjohnwu.magisk",
            "com.sensepost.needle", "com.offsec.nethunter", "com.termux",
            "com.jrummyapps.network.monitor", "org.secfirst.fingbox",
            "com.nighthawkapps.vpnpro", "com.koushikdutta.vysor", "com.koushikdutta.tether",
            "com.sonelli.juicessh", "org.connectbot",
            "com.applisto.appcloner", "com.applisto.appcloneR",
            "com.applisto.appcloneX", "com.applisto.appcloneI", "com.applisto.appclone64"
    };

    // signs of a rooted device
    boolean isRooted() {
        try {
            String[] paths = {"/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/su", "/su/bin/su",
                    "/system/sd/xbin/su", "/data/local/su", "/data/local/bin/su", "/data/local/xbin/su",
                    "/system/app/Superuser.apk", "/system/bin/failsafe/su", "/system/usr/we-need-root/su"};
            for (String p : paths) if (new java.io.File(p).exists()) return true;
            Process pr = Runtime.getRuntime().exec(new String[]{"/system/xbin/which", "su"});
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(pr.getInputStream()));
            if (r.readLine() != null) return true;
        } catch (Throwable ignored) { }
        return false;
    }
    final Runnable guardLoop = new Runnable() {
        @Override public void run() {
            guard();
            // Keeps the Archive.org head-start connections warm the whole time the app is open
            // (warmArchiveHosts() itself only actually does anything once every couple of minutes)
            try { warmArchiveHosts(); } catch (Throwable ignored) { }
            h.postDelayed(this, 5000);
        }
    };

    SharedPreferences prefs;
    ExoPlayer player;
    PlayerView playerView;
    TextView osd, status, dots, msg;
    View guide, act, tap;
    ListView list;
    ArrayAdapter<String> adapter;

    final List<String> names = new ArrayList<>();
    // Your original playlist (from GitHub). names/urls/headers/labels are the customer's personal list
    final List<String> mNames = new ArrayList<>();
    final List<String> mUrls = new ArrayList<>();
    final List<java.util.Map<String, String>> mHeaders = new ArrayList<>();
    final List<String> mLogos = new ArrayList<>();
    final List<String> logos = new ArrayList<>();
    final List<String> urls = new ArrayList<>();
    final List<String> labels = new ArrayList<>();

    // ----- Channel groups (satellite-style categories) -----
    final List<String> mGroups = new ArrayList<>();     // group of each master channel
    final List<String> groups = new ArrayList<>();      // group of each displayed channel
    final List<Integer> viewIdx = new ArrayList<>();    // displayed channels currently shown in the list
    final List<String> viewLabels = new ArrayList<>();
    String filterGroup = null;                          // null = All Channels
    boolean startupGroupsDone = false;   // show the Groups screen once when the app opens
    final List<String> groupNames = new ArrayList<>();   // display names ("Kurdî Channels")
    final List<String> groupValues = new ArrayList<>();  // raw group-title values from the playlist
    int groupSel = 0;
    android.widget.LinearLayout groupBox, groupRows;
    android.widget.ScrollView groupScroll;
    // Extra connection details per channel from the playlist (User-Agent, Referer...), like OTT Player uses
    final List<java.util.Map<String, String>> headers = new ArrayList<>();
    final List<Button> keys = new ArrayList<>();

    int current = -1;
    int retries = 0;
    String code = "";
    boolean swallowCenterUp = false;
    String numBuf = "";
    final Runnable numGo = this::goNumber;
    File pendingApk = null;
    static final String RELEASE_API = "https://api.github.com/repos/k19848781-eng/Mohammed/releases/latest";
    boolean syncPending = false;
    // Moving text (news ticker) at the bottom of your own channels
    static final String TICKER_URL = "https://raw.githubusercontent.com/k19848781-eng/Mohammed/main/ticker.txt";
    // Your logo in the top-right corner of your own channels (no need to add it in CapCut)
    static final String LOGO_URL = "https://raw.githubusercontent.com/k19848781-eng/Mohammed/main/logo.png";
    ImageView channelLogo;
    android.widget.LinearLayout logoBox;
    FrameLayout tickerBar;
    TickerView tickerText;
    String tickerMsg = "";
    final Runnable tickerRefresh = new Runnable() {
        @Override public void run() {
            fetchTicker();
            fetchLogo();
            h.postDelayed(this, 10 * 60 * 1000);
        }
    };
    SimpleCache mediaCache;                       // stores parts of Archive.org videos on the device
    ProgressiveMediaSource.Factory archiveFactory; // player source for Archive.org videos
    OkHttpClient archiveOk;   // same connection pool as archiveFactory, reused to pre-warm hosts
    boolean archiveRetried = false;
    // Smart live mode for your own channels (videos in small pieces, .m3u8)
    CacheDataSource.Factory hlsCacheFactory;
    HlsMediaSource.Factory hlsFactory;
    static class HlsInfo { long[] startMs; long[] durMs; String[] uris; long totalMs; }
    final ConcurrentHashMap<String, HlsInfo> hlsInfo = new ConcurrentHashMap<>();
    final java.util.Set<String> prefetched = java.util.Collections.newSetFromMap(new ConcurrentHashMap<>()); // Archive.org channels: jump to the 'live' moment once ready

    final Handler h = new Handler(Looper.getMainLooper());
    final Runnable hideOsd = () -> {
        osd.setVisibility(View.GONE);
        if (logoBox != null) logoBox.setAlpha(1f);   // logo comes back when the channel name disappears
    };

    // Fast channel zapping while watching: show a moving number+name, open the channel on release.
    int zapIdx = -1;
    final Runnable zapCommit = () -> {
        int pos = zapIdx;
        zapIdx = -1;
        if (pos >= 0 && pos < viewIdx.size()) {
            int full = viewIdx.get(pos);
            if (full != current) tune(full);
        }
    };

    // Up/Down while watching moves only inside the current group.
    void zapStep(int dir) {
        if (viewIdx.isEmpty()) return;
        int n = viewIdx.size();
        int base = (zapIdx >= 0) ? zapIdx : viewIdx.indexOf(current);
        if (base < 0) base = (dir > 0) ? -1 : 0;
        zapIdx = ((base + dir) % n + n) % n;
        int full = viewIdx.get(zapIdx);
        osd.setVisibility(View.GONE);
        sigBuild();
        if (sigBox != null) {
            sigNumCircle.setText(String.valueOf(zapIdx + 1));
            sigTitle.setText(names.get(full));
            sigGroupText.setText(full >= 0 && full < groups.size() && groups.get(full) != null ? groups.get(full) : "");
            sigPeekUntil = android.os.SystemClock.elapsedRealtime() + 4000;
            sigBox.setVisibility(View.VISIBLE);
            sigBox.bringToFront();
        }
        // the corner logo stays while pressing Up/Down; it goes away only when the channel really
        // changes (tune() below), i.e. when the black screen appears
        h.removeCallbacks(hideOsd);
        h.removeCallbacks(numGo);
        h.removeCallbacks(zapCommit);
        h.postDelayed(zapCommit, 900);
    }

    void zapRelease() {
        if (zapIdx < 0) return;
        h.removeCallbacks(zapCommit);
        h.postDelayed(zapCommit, 250);   // open the channel shortly after you let go
    }
    final Runnable hideGuide = this::closeGuide;

    boolean crashScreen = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Crash reporter: if the app crashed last time, show the reason on screen (for a screenshot)
        final android.content.SharedPreferences crashPrefs = getSharedPreferences("crash", MODE_PRIVATE);
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((th, ex) -> {
            try {
                java.io.StringWriter sw = new java.io.StringWriter();
                ex.printStackTrace(new java.io.PrintWriter(sw));
                crashPrefs.edit().putString("trace", sw.toString()).commit();
            } catch (Throwable ignored) { }
            if (previous != null) previous.uncaughtException(th, ex);
        });
        String lastCrash = crashPrefs.getString("trace", null);
        if (lastCrash != null) {
            crashPrefs.edit().remove("trace").commit();
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            TextView tv = new TextView(this);
            tv.setTextColor(Color.WHITE);
            tv.setBackgroundColor(Color.BLACK);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tv.setPadding(24, 24, 24, 24);
            tv.setText("Mohammed TV stopped by mistake. Please send a photo of this screen to\nMohammed Jabbar showroom:  0750 343 4302  /  0777 154 4654\n"
                    + "(Open the app again to continue.)\n\n" + lastCrash);
            sv.addView(tv);
            setContentView(sv);
            crashScreen = true;
            return;
        }
        setContentView(R.layout.activity_main);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // screenshot/recording block removed: on some TV boxes it forced slower, non-hardware video
        // drawing and caused channels to stall more, especially under a busier evening connection
        hideSystemUi();

        prefs = getSharedPreferences("mtv", MODE_PRIVATE);
        playerView = findViewById(R.id.player);
        setupTicker();
        osd = findViewById(R.id.osd);
        status = findViewById(R.id.status);
        guide = findViewById(R.id.guide);
        // Pink-to-blue gradient card with rounded corners, floating off the screen edge,
        // instead of the old flat navy panel flush to the left.
        android.graphics.drawable.GradientDrawable guideBg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#D978C8"), Color.parseColor("#2D6FE0")});
        guideBg.setCornerRadius(dp(24f));
        guide.setBackground(guideBg);
        if (android.os.Build.VERSION.SDK_INT >= 21) guide.setClipToOutline(true);
        ViewGroup.LayoutParams rawGlp = guide.getLayoutParams();
        if (rawGlp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams glp = (FrameLayout.LayoutParams) rawGlp;
            glp.setMargins((int) dp(24f), (int) dp(24f), 0, (int) dp(24f));
            guide.setLayoutParams(glp);
        }
        list = findViewById(R.id.list);
        act = findViewById(R.id.act);
        dots = findViewById(R.id.dots);
        msg = findViewById(R.id.msg);
        tap = findViewById(R.id.tap);
        blocker = findViewById(R.id.blocker);

        // Player that behaves like VLC: any link, http or https, with a VLC user agent
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(USER_AGENT)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(12000);
        DefaultDataSource.Factory dataSource = new DefaultDataSource.Factory(this, http);
        // Start playing after 1 second of video is loaded (default was 2.5 seconds).
        // On a slow or shaky internet connection, a bigger cushion (more seconds of video
        // held in memory before it's needed) means a brief slow patch gets absorbed instead
        // of turning into a stall; and after a stall does happen, waiting for a bit more
        // margin before resuming (8s instead of 5s) means it is less likely to immediately
        // stall again a few seconds later on the same slow connection.
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(45000, 90000, 1500, 8000)
                .build();
        // On a slow connection, automatically drop to a lower-quality version of the channel
        // (when the channel's source offers more than one quality) instead of keeping the
        // better quality and repeatedly stalling to catch up. Starting with a modest guess of
        // the connection's speed, rather than an optimistic one, means the first few seconds
        // are more likely to play smoothly instead of immediately stalling while the real
        // speed gets measured.
        androidx.media3.exoplayer.upstream.DefaultBandwidthMeter bandwidthMeter =
                new androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(this)
                        .setInitialBitrateEstimate(800_000)
                        .build();
        androidx.media3.exoplayer.trackselection.DefaultTrackSelector trackSelector =
                new androidx.media3.exoplayer.trackselection.DefaultTrackSelector(this);
        // Archive.org videos play directly (no device cache), like the version you tested as fast
        mediaCache = null;
        // Your own channels stream directly (no saving to the TV box's storage, which can be slow)
        hlsCacheFactory = null;
        baseDataSource = dataSource;
        hlsFactory = new HlsMediaSource.Factory(dataSource);
        // Archive.org videos use OkHttp, a faster connection method (like Chrome): it keeps the
        // connection to Archive.org open and reuses it, instead of reconnecting for every part
        try {
            archiveOk = new OkHttpClient.Builder()
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .retryOnConnectionFailure(true)
                    .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                    .build();
            OkHttpDataSource.Factory okFactory = new OkHttpDataSource.Factory(archiveOk)
                    .setUserAgent("Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36");
            archiveFactory = new ProgressiveMediaSource.Factory(okFactory);
        } catch (Throwable t) {
            archiveFactory = null;
        }
        // Forget any saved direct server links from the previous version
        SharedPreferences.Editor ed = prefs.edit();
        for (String k : prefs.getAll().keySet()) if (k.startsWith("fin_")) ed.remove(k);
        ed.apply();
        // Sound: decode every audio type inside the app (AC-3/Dolby, E-AC-3, MP2, DTS...),
        // so it plays on every TV box, even ones without those decoders
        // Only the sound part of the decoder is used (its picture part crashed the app)
        DefaultRenderersFactory renderers = new SoundDecoderRenderersFactory(this)
                // Try another available Android video decoder if the preferred decoder fails.
                // Keep FFmpeg video decoding disabled because the existing project notes crashes
                // with its video renderer on some devices. This keeps the same strategy on phones,
                // Android TV, Smart TVs, and TV boxes.
                .setEnableDecoderFallback(true);
        // Normal channels start at the player's own careful quality guess and go up by themselves.
        // (Starting at a high guess made multi-quality channels hang on "Loading" on slower internet.)
        player = new ExoPlayer.Builder(this, renderers)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(dataSource))
                .setLoadControl(loadControl)
                .setTrackSelector(trackSelector)
                .setBandwidthMeter(bandwidthMeter)
                .build();
        // Jumps land on the nearest start-point of the picture, so no extra decoding is needed
        player.setSeekParameters(SeekParameters.PREVIOUS_SYNC);
        playerView.setPlayer(player);
        player.addAnalyticsListener(new androidx.media3.exoplayer.analytics.AnalyticsListener() {
            public void onLoadStarted(EventTime t, androidx.media3.exoplayer.source.LoadEventInfo info,
                    androidx.media3.exoplayer.source.MediaLoadData data) {
                dStarted++;
                dLastUri = String.valueOf(info.uri);
            }
            public void onLoadCompleted(EventTime t, androidx.media3.exoplayer.source.LoadEventInfo info,
                    androidx.media3.exoplayer.source.MediaLoadData data) {
                dDone++;
                dBytes += info.bytesLoaded;
                if (data.dataType == C.DATA_TYPE_MEDIA && data.mediaStartTimeMs != C.TIME_UNSET
                        && data.mediaEndTimeMs != C.TIME_UNSET && info.loadDurationMs > 0
                        && data.mediaEndTimeMs > data.mediaStartTimeMs) {
                    float r = (data.mediaEndTimeMs - data.mediaStartTimeMs) / (float) info.loadDurationMs;
                    sigRatio = sigRatio < 0 ? r : sigRatio * 0.6f + r * 0.4f;
                }
            }
            public void onLoadError(EventTime t, androidx.media3.exoplayer.source.LoadEventInfo info,
                    androidx.media3.exoplayer.source.MediaLoadData data, java.io.IOException error, boolean wasCanceled) {
                dLoadErrs++;
                dLoadErr = error.getClass().getSimpleName() + ": " + error.getMessage();
            }
            public void onVideoDecoderReleased(EventTime t, String name) { dDecReleases++; }
            public void onVideoDisabled(EventTime t, androidx.media3.exoplayer.DecoderCounters c) { dVidOff++; }
            public void onDroppedVideoFrames(EventTime t, int dropped, long elapsedMs) { dDropped += dropped; }
            public void onPlaybackStateChanged(EventTime t, int state) { if (state == Player.STATE_BUFFERING) dBufEvents++; }
            public void onVideoSizeChanged(EventTime t, androidx.media3.common.VideoSize vs) {
                dSizeChanges++;
                String sz = vs.width + "x" + vs.height;
                if (!dSizes.contains(sz) && dSizes.length() < 120) dSizes = dSizes.equals("-") ? sz : dSizes + ", " + sz;
            }
            public void onPositionDiscontinuity(EventTime t, Player.PositionInfo oldP, Player.PositionInfo newP, int reason) {
                dJumps++;
                String[] why = {"normal", "seek", "seek-adjust", "skip", "remove", "internal"};
                dJumpWhy = (reason >= 0 && reason < why.length ? why[reason] : "r" + reason)
                        + " " + (newP.positionMs - oldP.positionMs) + " ms at " + dSec() + " s";
            }
            public void onVideoDecoderInitialized(EventTime t, String name, long at, long took) {
                dDecInits++;
                dVDec = name + " (started at " + dSec() + " s, took " + took + " ms)";
            }
            public void onAudioDecoderInitialized(EventTime t, String name, long at, long took) { dADec = name; }
            public void onVideoInputFormatChanged(EventTime t, androidx.media3.common.Format f,
                    androidx.media3.exoplayer.DecoderReuseEvaluation r) {
                dFmtChanges++;
                dVideo = f.sampleMimeType + " " + f.codecs + " " + f.width + "x" + f.height + " (seen at " + dSec() + " s)";
                fmtW = f.width; fmtH = f.height; fmtFps = f.frameRate;
                String mime = f.sampleMimeType == null ? "" : f.sampleMimeType.toLowerCase();
                fmtH264 = mime.contains("avc");
                fmtH265 = mime.contains("hevc");
                fmtHdr = f.colorInfo != null && (f.colorInfo.colorTransfer == C.COLOR_TRANSFER_ST2084
                        || f.colorInfo.colorTransfer == C.COLOR_TRANSFER_HLG);
                try { updateFormatBadges(); } catch (Throwable ignored) { }
            }
            public void onAudioInputFormatChanged(EventTime t, androidx.media3.common.Format f,
                    androidx.media3.exoplayer.DecoderReuseEvaluation r) {
                dAudio = f.sampleMimeType + " " + f.codecs + " " + f.channelCount + "ch";
                fmtChannels = f.channelCount;
                String amime = f.sampleMimeType == null ? "" : f.sampleMimeType.toLowerCase();
                fmtAac = amime.contains("mp4a") || amime.contains("aac");
                fmtMp3 = amime.contains("mp3") || amime.contains("mpeg");
                fmtDolby = amime.contains("ac3");
                try { updateFormatBadges(); } catch (Throwable ignored) { }
            }
            public void onVideoCodecError(EventTime t, Exception e) { dCodecErr = "video " + e; }
            public void onAudioCodecError(EventTime t, Exception e) { dCodecErr = "audio " + e; }
            public void onAudioSinkError(EventTime t, Exception e) { dCodecErr = "sink " + e; }
            public void onRenderedFirstFrame(EventTime t, Object output, long renderTimeMs) {
                dFirstFrames++;
                pictureShown = true;
                try { hideTuningOverlay(); } catch (Throwable ignored) { }
                dFrameLog.add(dSec());
                while (dFrameLog.size() > 8) dFrameLog.remove(0);
                if (!dFirstFrame) dFrameAt = dSec();
                dFirstFrame = true;
                // fill the green line at the same moment the picture appears
                try { sigUpdate(); } catch (Throwable ignored) { }
            }
        });
        playerView.setUseController(false);
        // TVs: whole picture; phones: fill the screen (no black bars at the sides)
        applyScreenFill();
        playerView.setKeepScreenOn(true);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                h.removeCallbacks(stallCheck);
                if (state == Player.STATE_READY) {
                    // count a freeze only when the picture really stopped for a moment the viewer can see
                    long nowR = android.os.SystemClock.elapsedRealtime();
                    if (sigBufStart > 0 && nowR - sigBufStart >= 1000) sigStalls.add(nowR);
                    sigBufStart = 0;
                    h.removeCallbacks(startCheck);
                    retries = 0;
                    webRetryCount = 0;
                    playedOk = true;
                    try {   // #web channels only: no black blink when the video restarts for a moment
                        boolean wb = current >= 0 && current < urls.size() && urls.get(current).contains("#web");
                        playerView.setKeepContentOnPlayerReset(wb);
                        playerView.setShutterBackgroundColor(wb ? Color.TRANSPARENT : Color.BLACK);
                    } catch (Throwable ignored) { }
                    stopWebWait();
                    try {
                        if (current >= 0 && current < urls.size() && urls.get(current).contains("#web")) {
                            if (playGrab != null) stopGrabber();   // the saved link works: no search needed
                            String pg = pageOf(urls.get(current));
                            String[] wf = webFound.get(pg);
                            if (wf != null && wf.length > 1) {
                                wf[1] = String.valueOf(System.currentTimeMillis());
                                saveWebCache();
                            }
                            webSkipScan.remove(pg);
                        }
                    } catch (Throwable ignored) { }
                    midTries = 0;
                    updateTicker();
                    if (syncPending) {
                        syncPending = false;
                        long d = player.getDuration();
                        if (d != C.TIME_UNSET && d > 0) {
                            // Remember the length, so next time the channel opens directly at the right moment
                            if (current >= 0 && current < urls.size()) {
                                prefs.edit().putLong(durKey(urls.get(current)), d).apply();
                            }
                            // Same moment for everyone, based on the clock, like real live TV
                            // First time on this device: keep playing from the beginning (no second load).
                            // From the next time, the channel opens directly at the live moment.
                        }
                    }
                    status.setVisibility(View.GONE);
                } else if (state == Player.STATE_BUFFERING) {
                    showStatus("Loading…");
                    if (playedOk && sigBufStart == 0) sigBufStart = android.os.SystemClock.elapsedRealtime();
                    // Only for a channel that was already playing: if it freezes for a while,
                    // quietly do what you did by hand (switch away and back). Given 14 seconds
                    // rather than 8: on a slow (but still working) connection, the player itself
                    // now deliberately waits for up to 8 seconds of rebuilt buffer before resuming
                    // on its own, so forcing a reconnect any sooner than that would cut off a
                    // natural recovery that was already under way and make the pause longer, not
                    // shorter.
                    if (playedOk) h.postDelayed(stallCheck, 14000);
                } else if (state == Player.STATE_ENDED && current >= 0 && current < urls.size()
                        && !isLoopChannel(urls.get(current))) {
                    // A live channel "ended" (the server stopped the stream): reconnect by itself
                    reconnect();
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                try {
                    Throwable dr = error;
                    while (dr.getCause() != null && dr.getCause() != dr) dr = dr.getCause();
                    dPlayerErr = error.getErrorCodeName() + " / " + dr.getClass().getSimpleName() + ": " + dr.getMessage();
                } catch (Throwable ignored) { }
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition();
                    player.prepare();
                    return;
                }
                if (current >= 0 && current < urls.size()) {
                    String u = urls.get(current);
                    if (isLoopChannel(u) && !archiveRetried && prefs.contains(finalKey(u))) {
                        // The saved direct server link stopped working: forget it and try the normal link
                        archiveRetried = true;
                        prefs.edit().remove(finalKey(u)).apply();
                        tune(current);
                        return;
                    }
                }
                // Error in the middle of a channel that was playing: reopen it quietly.
                // A channel that never started shows "not available" right away.
                // Web page channel: its video link may have expired, or the page blocked this one
                // attempt (some sites only block some tries, not every one) — look it up again, a
                // few times, before giving up. Retried silently, so the on-screen countdown is left
                // running smoothly the whole time instead of restarting at 30 for every attempt.
                if (current >= 0 && current < urls.size() && urls.get(current).contains("#web") && playGrab != null) {
                    return;   // a fresh search is already running: its result will play
                }
                if (current >= 0 && current < urls.size() && urls.get(current).contains("#web") && webRetryCount < 4) {
                    webRetryCount++;
                    webSkipScan.add(pageOf(urls.get(current)));   // this link came from the page text and failed: use the browser next
                    webFound.remove(urls.get(current).replace("#web", "").replace("#noticker", "").trim());
                    silentTune = true;
                    tune(current);
                    silentTune = false;
                    return;
                }
                if (midReconnect()) return;
                // First load failed (for example the first connection after switching on the box):
                // try again by itself, up to 3 times, instead of waiting for the viewer to change channel
                if (!playedOk && !blockedNow && current >= 0 && autoRetries < 3) {
                    autoRetries++;
                    final int chRetry = current;
                    h.postDelayed(() -> {
                        if (current != chRetry || blockedNow || player == null || playedOk) return;
                        int keepRetries = autoRetries;
                        silentTune = true;
                        tune(chRetry);
                        silentTune = false;
                        autoRetries = keepRetries;
                    }, 1500L * autoRetries);
                    return;
                }
                showStatus("No signal");
            }
        });

        adapter = new ArrayAdapter<String>(this, R.layout.item_channel, viewLabels) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                View v = super.getView(position, convertView, parent);
                if (v instanceof TextView && position >= 0 && position < viewIdx.size())
                    bindLogo((TextView) v, viewIdx.get(position));
                return v;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < viewIdx.size()) {
                int pressed = viewIdx.get(position);
                if (pressed == current) { closeGuide(); return; }   // OK again on the playing channel: hide the list
                h.removeCallbacks(peekStart);
                stopPeek();
                tune(pressed);                                       // first OK: play it, the list stays open
                resetGuideTimer();
            } else {
                closeGuide();
            }
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < viewIdx.size()) channelMenu(viewIdx.get(position));
            return true;
        });
        list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(android.widget.AbsListView v, int s) { resetGuideTimer(); }
            @Override public void onScroll(android.widget.AbsListView v, int a, int b, int c) { }
        });
        // Look up a web channel's video link the moment it is highlighted in the list, before
        // OK is even pressed, so by the time you press it the link may already be ready. Only
        // one of these ever runs, only for the single channel currently highlighted, and it is
        // cancelled the instant the highlight moves — unlike the old background search (kept
        // off above) which cycled through every web channel and slowed the remote down.
        list.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View v, int position, long id) {
                h.removeCallbacks(peekStart);
                stopPeek();
                if (position < 0 || position >= viewIdx.size()) return;
                int ch = viewIdx.get(position);
                if (ch < 0 || ch >= urls.size()) return;
                String u = urls.get(ch);
                if (!u.contains("#web")) return;
                peekPage = pageOf(u);
                h.postDelayed(peekStart, 450);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });

        tap.setOnClickListener(v -> {
            if (guide.getVisibility() == View.VISIBLE) closeGuide();
            else openGuide();
        });
        // Phone / touch: press and hold the top-left corner of the video opens a number keyboard; the code 5339 shows the link
        final float[] lastTouch = new float[2];
        tap.setOnTouchListener((v, ev) -> {
            lastTouch[0] = ev.getX();
            lastTouch[1] = ev.getY();
            return false;
        });
        tap.setOnLongClickListener(v -> {
            if (lastTouch[0] < v.getWidth() * 0.25f && lastTouch[1] < v.getHeight() * 0.2f) {
                askLinkCode();
                return true;
            }
            return false;
        });

        buildKeypad();

        guard();
        // Activation code removed: go straight to the channels
        act.setVisibility(View.GONE);
        licenseGate();   // free mode: opens at once. paid mode: asks for the customer's code
        h.postDelayed(this::checkUpdate, 6000);
        h.postDelayed(tickerRefresh, 2000);
    }

    // ---------- License (free / paid switch, controlled from the admin app) ----------

    static final String LICENSE_URL = "https://mohammed-license.k19848781.workers.dev";
    static final long LIC_OFFLINE_GRACE_MS = 7L * 24 * 3600 * 1000;   // paid customer may watch 7 days without contacting the server
    static final long LIC_RECHECK_MS = 30L * 60 * 1000;               // ask the server again every 30 minutes
    boolean licOk = false;        // true = the app may play
    boolean licStarted = false;   // start() was already called
    boolean licBusy = false;
    FrameLayout licView;
    android.widget.EditText licInput;
    TextView licMsg;
    final Runnable licRecheck = () -> licenseGate();

    String deviceId() {
        String d = prefs.getString("devid", null);
        if (d == null) {
            String a = null;
            try { a = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID); } catch (Throwable ignored) { }
            if (a == null || a.isEmpty() || a.equals("9774d56d682e549c")) a = java.util.UUID.randomUUID().toString();
            d = "a-" + a;
            prefs.edit().putString("devid", d).apply();
        }
        return d;
    }

    // Talks to the license server. Returns the JSON answer, or null when the server can't be reached.
    JSONObject licCall(String path, String body) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(LICENSE_URL + path).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            if (body != null) {
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                java.io.OutputStream os = c.getOutputStream();
                os.write(body.getBytes(StandardCharsets.UTF_8));
                os.close();
            }
            int rc = c.getResponseCode();
            InputStream is = rc >= 400 ? c.getErrorStream() : c.getInputStream();
            if (is == null) return null;
            BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            return new JSONObject(sb.toString());
        } catch (Throwable e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    String licBody(String code) {
        try { return new JSONObject().put("code", code).put("device", deviceId()).toString(); }
        catch (Throwable e) { return "{}"; }
    }

    String licText(String err) {
        if (err == null || err.isEmpty()) return "";
        switch (err) {
            case "invalid": return "Wrong code. Try again.";
            case "blocked": return "This code is blocked. Contact the showroom.";
            case "expired": return "This code has expired. Ask for a new one.";
            case "too_many_devices": return "This code is already used on another device.";
            default: return "Could not check the code. Try again.";
        }
    }

    // Asks the server: free or paid? Free: play. Paid: the customer needs a valid code.
    void licenseGate() {
        h.removeCallbacks(licRecheck);
        h.postDelayed(licRecheck, LIC_RECHECK_MS);
        if (licBusy) return;
        licBusy = true;
        new Thread(() -> {
            String mode = null;
            JSONObject st = licCall("/api/status", null);
            if (st != null) mode = st.optString("mode", null);
            String saved = prefs.getString("licCode", "");
            String result;        // "free" | "ok" | "offline" | "need:<reason>"
            if (mode == null) {
                result = "offline";
            } else if (!mode.equals("paid")) {
                result = "free";
            } else if (saved.isEmpty()) {
                result = "need:";
            } else {
                JSONObject r = licCall("/api/check", licBody(saved));
                if (r == null) result = "offline";
                else if (r.optBoolean("ok", false)) result = "ok";
                else if ("device".equals(r.optString("error"))) {
                    JSONObject a = licCall("/api/activate", licBody(saved));
                    if (a == null) result = "offline";
                    else if (a.optBoolean("ok", false)) result = "ok";
                    else result = "need:" + a.optString("error", "");
                } else result = "need:" + r.optString("error", "");
            }
            final String res = result;
            h.post(() -> { licBusy = false; licenseResult(res); });
        }).start();
    }

    void licenseResult(String res) {
        long now = System.currentTimeMillis();
        if (res.equals("free")) {
            prefs.edit().putString("licMode", "free").apply();
            licenseOpen();
        } else if (res.equals("ok")) {
            prefs.edit().putString("licMode", "paid").putLong("licLastOk", now).apply();
            licenseOpen();
        } else if (res.equals("offline")) {
            // no contact with the server: a paid customer who checked in the last 7 days keeps watching
            boolean paid = "paid".equals(prefs.getString("licMode", ""));
            if (!paid || now - prefs.getLong("licLastOk", 0) < LIC_OFFLINE_GRACE_MS) licenseOpen();
            else licenseAsk("No internet. Connect to check your code.");
        } else {
            prefs.edit().putString("licMode", "paid").apply();
            licenseAsk(licText(res.substring(5)));
        }
    }

    void licenseOpen() {
        licOk = true;
        if (licView != null) licView.setVisibility(View.GONE);
        if (!licStarted) {
            licStarted = true;
            if (!blockedNow) start();
        } else if (!blockedNow && urls.isEmpty()) {
            start();
        }
    }

    // Shows the "Enter your code" screen and stops the picture
    void licenseAsk(String message) {
        licOk = false;
        try { if (player != null) player.stop(); stopVlc(); stopGrabber(); } catch (Throwable ignored) { }
        buildLicenseView();
        licMsg.setText(message == null ? "" : message);
        licView.setVisibility(View.VISIBLE);
        licView.bringToFront();
        licInput.requestFocus();
    }

    void buildLicenseView() {
        if (licView != null) return;
        licView = new FrameLayout(this);
        licView.setBackgroundColor(0xFF0B1A2B);
        licView.setClickable(true);
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(24), dp(24), dp(24), dp(24));

        TextView title = new TextView(this);
        title.setText("Enter your activation code");
        title.setTextColor(0xFFEAF1F8);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView sub = new TextView(this);
        sub.setText("");
        sub.setTextColor(0xFF9FB3C8);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(6), 0, dp(14));
        box.addView(sub);

        licInput = new android.widget.EditText(this);
        licInput.setSingleLine(true);
        licInput.setTextColor(0xFFF5B83D);
        licInput.setHintTextColor(0xFF6B7F94);
        licInput.setHint("");
        licInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        licInput.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        licInput.setGravity(Gravity.CENTER);
        licInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        licInput.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789 -"));
        licInput.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(14) });
        licInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        licInput.setOnEditorActionListener((v, actionId, ev) -> { licenseSubmit(); return true; });
        box.addView(licInput, new android.widget.LinearLayout.LayoutParams(dp(340), ViewGroup.LayoutParams.WRAP_CONTENT));

        licMsg = new TextView(this);
        licMsg.setTextColor(0xFFFF8A8A);
        licMsg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        licMsg.setGravity(Gravity.CENTER);
        licMsg.setMinHeight(dp(36));
        licMsg.setPadding(0, dp(8), 0, dp(8));
        box.addView(licMsg);

        Button go = new Button(this);
        go.setText("Activate");
        go.setAllCaps(false);
        go.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        go.setTypeface(Typeface.DEFAULT_BOLD);
        go.setTextColor(0xFFF5B83D);
        go.setFocusable(true);
        go.setBackgroundResource(R.drawable.key_bg);
        go.setOnClickListener(v -> licenseSubmit());
        box.addView(go, new android.widget.LinearLayout.LayoutParams(dp(220), dp(56)));

        View line = new View(this);
        line.setBackgroundColor(0xFF2B3A52);
        android.widget.LinearLayout.LayoutParams lineLp = new android.widget.LinearLayout.LayoutParams(dp(260), 2);
        lineLp.setMargins(0, dp(22), 0, dp(14));
        box.addView(line, lineLp);

        TextView ask = new TextView(this);
        ask.setText("To get a code, message us on WhatsApp");
        ask.setTextColor(0xFFC9D6E5);
        ask.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        ask.setGravity(Gravity.CENTER);
        ask.setPadding(0, 0, 0, dp(10));
        box.addView(ask);

        addWhatsAppButton(box, "0750 343 4302", "9647503434302");
        addWhatsAppButton(box, "0777 154 4654", "9647771544654");

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        licView.addView(box, lp);
        ((ViewGroup) findViewById(android.R.id.content)).addView(licView,
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // Green button with a phone number: opens a WhatsApp chat with that number
    void addWhatsAppButton(android.widget.LinearLayout box, final String shown, final String intl) {
        Button wa = new Button(this);
        wa.setText(shown);
        wa.setAllCaps(false);
        wa.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        wa.setTypeface(Typeface.DEFAULT_BOLD);
        wa.setTextColor(Color.WHITE);
        wa.setFocusable(true);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(0xFF1F8F4E);
        g.setCornerRadius(dp(12));
        wa.setBackground(g);
        wa.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + intl)));
            } catch (Throwable e) {
                licMsg.setTextColor(0xFFEAF1F8);
                licMsg.setText("Message us on WhatsApp: " + shown);
            }
        });
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(dp(230), dp(52));
        lp.setMargins(0, 0, 0, dp(8));
        box.addView(wa, lp);
    }

    void licenseSubmit() {
        if (licBusy) return;
        final String entered = licInput.getText().toString().replaceAll("[^0-9]", "");
        if (entered.isEmpty()) { licMsg.setText("Type your code first."); return; }
        licBusy = true;
        licMsg.setTextColor(0xFFEAF1F8);
        licMsg.setText("Checking…");
        new Thread(() -> {
            JSONObject a = licCall("/api/activate", licBody(entered));
            h.post(() -> {
                licBusy = false;
                licMsg.setTextColor(0xFFFF8A8A);
                if (a == null) { licMsg.setText("No internet. Connect and try again."); return; }
                if (a.optBoolean("ok", false)) {
                    prefs.edit().putString("licCode", entered).putString("licMode", "paid")
                            .putLong("licLastOk", System.currentTimeMillis()).apply();
                    licenseOpen();
                } else {
                    licMsg.setText(licText(a.optString("error", "")));
                }
            });
        }).start();
    }

    // ---------- Activation ----------

    void buildKeypad() {
        GridLayout pad = findViewById(R.id.pad);
        String[] labelsArr = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK"};
        int size = dp(76);
        int gap = dp(6);
        for (String k : labelsArr) {
            Button b = new Button(this);
            b.setText(k);
            b.setAllCaps(false);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setGravity(Gravity.CENTER);
            b.setFocusable(true);
            b.setBackgroundResource(R.drawable.key_bg);
            b.setTextColor(k.equals("OK") ? 0xFFF5B83D : 0xFFEAF1F8);
            b.setStateListAnimator(null);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = (int) (size * 1.25);
            lp.height = size;
            lp.setMargins(gap, gap, gap, gap);
            b.setLayoutParams(lp);
            final String key = k.equals("⌫") ? "del" : k.equals("OK") ? "ok" : k;
            b.setOnClickListener(v -> press(key));
            pad.addView(b);
            keys.add(b);
        }
    }

    void press(String k) {
        msg.setText("");
        if (k.equals("del")) {
            if (code.length() > 0) code = code.substring(0, code.length() - 1);
        } else if (k.equals("ok")) {
            check();
            return;
        } else if (code.length() < 4) {
            code += k;
            if (code.length() == 4) {
                drawCode();
                h.postDelayed(this::check, 250);
                return;
            }
        }
        drawCode();
    }

    void check() {
        if (checking) return;
        checking = true;
        final String entered = code;
        msg.setText("Checking…");
        new Thread(() -> {
            // The activation code lives in code.txt on GitHub, so it can be changed any time
            long t = System.currentTimeMillis();
            String remote = codeFrom(decrypt(downloadDat(t)));
            if (remote == null) {
                remote = download(CODE_URL + "?t=" + t);
                if (remote != null && remote.contains("<")) remote = null;
            }
            if (remote != null) remote = remote.trim();
            final String fetched = (remote != null && !remote.isEmpty() && remote.length() <= 20) ? remote : null;
            h.post(() -> {
                checking = false;
                if (fetched != null) prefs.edit().putString("lastCode", fetched).apply();
                String expected = fetched != null ? fetched : prefs.getString("lastCode", DEFAULT_CODE);
                if (entered.equals(expected)) {
                    prefs.edit().putBoolean("activated", true).apply();
                    msg.setText("");
                    act.setVisibility(View.GONE);
                    start();
                } else {
                    msg.setText(fetched == null ? "No internet. Connect and try again." : "Wrong code. Try again.");
                    code = "";
                    drawCode();
                }
            });
        }).start();
    }

    void drawCode() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            sb.append(i < code.length() ? "●" : "○");
            if (i < 3) sb.append(' ');
        }
        dots.setText(sb.toString());
    }

    // ---------- Playlist ----------

    void loadWebCache() {
        try {
            String str = prefs.getString("webcache", null);
            if (str == null) return;
            JSONObject o = new JSONObject(str);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                org.json.JSONArray a = o.getJSONArray(k);
                webFound.put(k, new String[]{a.getString(0), a.getString(1), a.optString(2, "{}")});
            }
        } catch (Throwable ignored) { }
    }

    void saveWebCache() {
        try {
            JSONObject o = new JSONObject();
            for (java.util.Map.Entry<String, String[]> e : webFound.entrySet()) {
                String[] v = e.getValue();
                org.json.JSONArray a = new org.json.JSONArray();
                a.put(v[0]).put(v[1]).put(v.length > 2 ? v[2] : "{}");
                o.put(e.getKey(), a);
            }
            prefs.edit().putString("webcache", o.toString()).apply();
        } catch (Throwable ignored) { }
    }

    void start() {
        if (!licOk) return;
        loadWebCache();
        if (blockedNow) return;
        String cached = decrypt(prefs.getString("dat", null));
        if (cached == null) cached = prefs.getString("playlist", null);
        if (cached != null) {
            parse(cached);
            openLast();
        }
        if (urls.isEmpty()) showStatus("Loading channels…");
        new Thread(() -> {
            // If the download fails (box just switched on, network not ready), try again by itself:
            // after 2, 4, 6, 8 s and then every 10 s, for up to about 2 minutes
            String enc = null, text = null;
            boolean fromDat = false;
            for (int attempt = 0; attempt < 14 && !isFinishing(); attempt++) {
                long t = System.currentTimeMillis();
                enc = downloadDat(t);
                text = decrypt(enc);
                fromDat = text != null;
                if (!fromDat) text = download(PLAYLIST_URL + "?t=" + t);
                // Require a real channel list, not just the start of one: on some phones'
                // mobile networks a weak carrier proxy has been seen to cut a download short
                // without signaling an error, which used to look like a tiny "successful"
                // download (sometimes only the very first channel) and stopped the retries
                // early. A genuine playlist always has far more than a handful of channels.
                if (text != null && countChannels(text) >= 10) break;
                text = null;
                final int next = attempt + 1;
                h.post(() -> { if (urls.isEmpty()) showStatus("Can't load channels. Trying again…"); });
                try { Thread.sleep(Math.min(2000L * next, 10000L)); } catch (InterruptedException e) { return; }
            }
            final String result = text;
            final String encFinal = enc;
            final boolean datFinal = fromDat;
            if (result == null) {
                h.post(() -> { if (urls.isEmpty()) showStatus("Can't load channels. Check the internet."); });
                return;
            }
            h.post(() -> {
                if (datFinal) prefs.edit().putString("dat", encFinal.trim()).remove("playlist").apply();
                else prefs.edit().putString("playlist", result).apply();
                parse(result);
                if (current < 0 || current >= urls.size()) openLast();
                else { buildGroupNames(); applyFilter(); }
                if (groupsOpen()) {
                    buildGroupNames();
                    if (groupSel >= groupNames.size()) groupSel = 0;
                    renderGroupRows();
                }
            });
        }).start();
    }

    // Playlist is published encrypted (playlist.dat); only this app can read it
    // The playlist is locked with a key. KEY_NEW is the current key; KEY_OLD only reads
    // playlists saved by older versions.
    static final String[] KEY_NEW = {
                "MIIEvwIBADANBgkqhkiG9w0BAQEFAASCBKkwggSlAgEAAoIBAQDhMQiZkspB6oPGA6meyzEv7vY9",
                "CYtqCjuT5rTGI7HFCqxIisiHmFf9MAFNN77DpZrUFNWB30StfdnrJ17l7ATbPLtzFwc8XTkNqw0J",
                "GIoyCy8i6bOFxXSidlhQxxl/JUjJoomJf6BppQMpKd3cKiY/BtyVbcfU5zsFLA5k4Zc2uUmapUIF",
                "xYgMPU0zNxgIqXB5ufByU/okwe40p3jjvJBXAfAK8NAGqI5Hs3Srl+JY3m57eox3/fKvcJjzr0Rq",
                "lXOekDxAg19kq20uZIEU6cMXLvVK3twff1DZbatJUrJiwduRj7FV17wxFGSoMhEUwHvvY1fhcUG8",
                "SuvgA/lidhrDAgMBAAECggEAAOX0KQ5Vf7KSXMz00BoM29/JAW/A9+BuBAD3ByDf2mEBE69HZx1k",
                "GTg4J+UGcrAF3WyHCnXVOq2N4ydBdKNbg9Rcq0HRkzDGiW9Ex9Cb7YYPnmBwK0nmzSaXv9hOtWzM",
                "ciMTljtnYvxkdI6KmdYsJDmWErQjbO9ZuIOCmfksmBM60CG+EkRLPY5s7kYmaPuKzb2gN+I+YTDf",
                "cGMeyMkgTAodVAq0cLiE+QDefcExE4u4TK1qQEGpgdvczCcMc2cLyplupv0gfHFlJ35Sg776MWTP",
                "Dv008rshWe/3z6VwcQNVivFJmjrC/pW+cojC4llMVYVNeaBTJqa/du4QLM4qQQKBgQDyB75zQi94",
                "gw5VrUT/Pwdq1Ze1zHGBqJ4obgCO09f1kMLQrscMQbI4DHUJv1zf9PFQQUDRwQVEL0JgwJ2PiBD6",
                "eZCwCQTpeP4ql/6/7jSM8aAq5GCSuc8HOi1PonUTDfdPGUHTktpMP1ltqyT0UQ1eF85tDa09pFt1",
                "84s86cjCCQKBgQDuMHrKC2W6bG4H/n2y5l0coZS7n8FDr8tLKViKaIlzdBrgT2NBexXAMBGkjD/s",
                "Jhvtfo74vj7/1zJ190X4y0J5OBRi/0i6/YTr8A+xvPj6SHNTGhKzw+t1mTMLD0EZrpvEjPxQIMrn",
                "KcfJpQWf5FhtyXveicKC1w4dHNtK19E5awKBgQCAZjtTSjmE5YIlUdbY0sdMliP1/o/5CUteh30k",
                "SJ65WCMCMrbGedPiiDlPAoZzCa87tGJ+5Le2hJviWE0+aCEZwIRR33cLpXSxhBFSIT0fyM//8UiK",
                "jqiWXPbM2JLjmPUqsWuKos3MxY7b73+bXaSJ1ndcw3S0zwz2dk3X8u7egQKBgQC+ayFu7wenrtGU",
                "MH77C7E6l26ZRJEz9JEYiHhRRltEYniuBKl8CtOLrqIcI0djGeBP0FKqRyWEUNz1c/aLfKuqzwt1",
                "TVMuskiWeneBh2qgZFVWBU0YS7OscwpceBh6WJ4M1w1LXbv4a+1dpkDF375WHrKZaRaIlTaiTZR+",
                "0+Re+wKBgQCzvVYEjJV091gm7CHiNSJCcdDX8K/fdlhuU19tSNcNvmf6dudpYb889DBFbY5Tfxrn",
                "iv/wDMV8UVxVjalOd60HZQzdVf43q0XYJT9IjOYH1SCPAEcC9MM+23P1YmQK8jSj1d5TcRvyZedT",
                "/NQDX7HrdC45rk2YsaMXjpcb75YHRw=="
    };
    static final String[] KEY_OLD = {
                "MIIEvgIBADANBgkqhkiG9w0BAQEFAASCBKgwggSkAgEAAoIBAQDa9yjM9aUMabej99bpkMgIyeR0",
                "rC8CeunRFfCRvGkwktAQR9W6OuDFxHObam4OlOV05Y/LGrxACeVBW9iTHq/xnn130JLUuFM7OXLY",
                "A1MkDUlaS/sM9UNKxxhJiUAn2ibu8djpDqVqE+9lXBY/ZLWYFi1AqEpXmOzbJ4kE5sT5wxTQLC5K",
                "8L/xF2iRYMdJ44rmSOsI9J6LOfmyWc5EAdqSrbXX1h/4F7Oy8I2umW37lCSe1d5GIt9wmz8rSrL/",
                "37Ny9JX5ieiNDlmhn+cPgCncWZtKdNF1OZAMSZ3dZStv6590WSSaAMfJw/seibp75S2hZrKqjeKu",
                "5gaFyLZtnyj7AgMBAAECggEADP0PQwUpOrDEr2nCqk0nyHmtXwxdp4CCASCTihmKhdKXm/ee4nKe",
                "payPDP+FssC7UbFSU8Jsu0G7AyL/GE8AMc1sdOB+7TZX3ZH9UXn1AxT0rnIGXNDponRn6OjG0PZc",
                "S901uDFht4aiMzmAqlb/fJuIKKcy7bpJBoD0XEGSGpyPMUKnQUJlGfkpaxqB6G6EMtS+vc7N3n4I",
                "g/ef4gT9VrgauAzmN1iifjkcU7r6ZHwdR9YWObLAUHnLLCMUKUe49/G/9YXTI5X9uIhKvHzgbjGY",
                "xbdjtyGhq6u7BbGfkC02Zj52B5+9uVDhRYnPa6O7CunJAwYEWFswA33ag+U3uQKBgQD2tIiHCR9R",
                "rytHZioFEB+NIYjoKmSsZl7We1kIRSzXS78vd7V+Kt+j3/4hZ47sSS6fzF3U0klJg4c30P+dftU0",
                "KH759lLX5SxJwcQZOSjQXrj/e3OuxNUQDffn1b36BszQJ2dOPfo32G6/qwKFNX2Y65DG6dEFD8hW",
                "PbTEG+sQyQKBgQDjNxOqr+m006K+moqvuafD3JebLolhxtNd0rvm6Xiyj8SUyXM51oOSYpiyOQ9v",
                "/C7xYe+4EtGEl4/rb5zitV4+pWMDN78SaCExp6+Zf9ZI7J6JWXKi1filtO78bkYknZYYh+ymYXDK",
                "rdPkmQaJLIPJWX1J94ZZTNTlzrikZlUxowKBgQDJYtHYOXAhg/a2UAWZIHJBCNDzhDeuK9rbBtHE",
                "2IMkNKcanoO/PExXP6/5oMmgxJSUyYUHB6nfosisnaUr8a8k5rHQZm1145PlmZD0bh6NCeXGWAY0",
                "8mRiuKRX0blE8mwaty+zRRCOqdSuDXD/QI0IWbNTTObdVObaz4BSXd/jUQKBgCE6PLYJY7P9/x7A",
                "mud3zwDlkYYwGAckfGSMHM539h6mx6i6jQ84P6V4pbvqfEd0KalDGTtiBSHOyE011UuSGmYu6Xve",
                "+yJF+BS64QMhnsSrVcPgQNNvVx1kiE6CEd/o67pKpmDufwAky4fymPIWgG9BlwDqIcuNYNT6liX0",
                "kSDhAoGBAOWb3pilH6BbAqMTfCjaU2llML2mFm3iGYVNbRQtPz+EWrK0bU9KOC+fbIK60jJlT4MY",
                "JOeew93b6/hFHshvYrFqDFM5dMq8hodaavK07VD8ZXHX2cBvpZXGB3uC9O6i1D7jSi2/aPCgGNLU",
                "6vZ2LACrQwd6EeQRbnhTQH29kbjL"
    };

    String decrypt(String b64) {
        String r = decryptWith(b64, KEY_NEW);
        return r != null ? r : decryptWith(b64, KEY_OLD);
    }

    String decryptWith(String b64, String[] p) {
        if (b64 == null) return null;
        try {
            byte[] raw = android.util.Base64.decode(b64.trim(), android.util.Base64.DEFAULT);
            if (raw.length <= 256) return null;
            StringBuilder sb = new StringBuilder();
            for (String x : p) sb.append(x);
            PrivateKey pk = KeyFactory.getInstance("RSA").generatePrivate(
                    new PKCS8EncodedKeySpec(android.util.Base64.decode(sb.toString(), android.util.Base64.DEFAULT)));
            Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            rsa.init(Cipher.DECRYPT_MODE, pk);
            byte[] kv = rsa.doFinal(Arrays.copyOfRange(raw, 0, 256));
            if (kv.length != 48) return null;
            Cipher aes = Cipher.getInstance("AES/CBC/PKCS5Padding");
            aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Arrays.copyOfRange(kv, 0, 32), "AES"),
                    new IvParameterSpec(Arrays.copyOfRange(kv, 32, 48)));
            return new String(aes.doFinal(Arrays.copyOfRange(raw, 256, raw.length)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    // New-key playlist first; the old file is only a fallback while it still exists
    String downloadDat(long t) {
        String d = download(DAT2_URL + "?t=" + t);
        if (d != null && decrypt(d) != null) return d;
        return download(DAT_URL + "?t=" + t);
    }

    static int countChannels(String text) {
        if (text == null) return 0;
        int n = 0;
        for (String line : text.split("\n")) if (line.trim().startsWith("#EXTINF")) n++;
        return n;
    }

    static String codeFrom(String text) {
        if (text == null) return null;
        for (String line : text.split("\n")) {
            line = line.trim();
            if (line.startsWith("#CODE:")) {
                String c = line.substring(6).trim();
                return c.isEmpty() ? null : c;
            }
        }
        return null;
    }

    String download(String address) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(address).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(true);
            if (c.getResponseCode() != 200) return null;
            int expectedLen = c.getContentLength();   // bytes the server said to expect, -1 if it did not say
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            java.io.InputStream in = c.getInputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            byte[] bytes = bos.toByteArray();
            // On some phones' mobile networks a carrier proxy quietly cuts the download short
            // instead of signaling an error, which used to look like a successful but tiny
            // channel list (sometimes only the very first channel). If the server told us how
            // many bytes to expect and we clearly got much less, treat it as failed so the app
            // retries instead of showing that half-finished list as if it were the real one.
            // (Compared in raw bytes, not characters, so Kurdish/Arabic names with multi-byte
            // UTF-8 characters are never mistaken for a short/incomplete download.)
            if (expectedLen > 0 && bytes.length < expectedLen * 9 / 10) return null;
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // Reads key="value" from an #EXTINF line
    static String attr(String line, String key) {
        String low = line.toLowerCase();
        int i = low.indexOf(key.toLowerCase() + "=\"");
        if (i < 0) return null;
        int start = i + key.length() + 2;
        int end = line.indexOf('"', start);
        if (end < 0) return null;
        String v = line.substring(start, end).trim();
        return v.isEmpty() ? null : v;
    }

    void parse(String text) {
        String keepUrl = (current >= 0 && current < urls.size()) ? urls.get(current) : null;
        mNames.clear();
        mUrls.clear();
        mHeaders.clear();
        mLogos.clear();
        mGroups.clear();
        String name = null;
        String logo = null;
        String grp = null;
        java.util.Map<String, String> hdr = new java.util.HashMap<>();
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF")) {
                int comma = line.lastIndexOf(',');
                name = comma >= 0 ? line.substring(comma + 1).trim() : null;
                logo = attr(line, "tvg-logo");
                grp = attr(line, "group-title");
                String ua = attr(line, "user-agent");
                if (ua == null) ua = attr(line, "http-user-agent");
                if (ua != null) hdr.put("User-Agent", ua);
                String ref = attr(line, "http-referrer");
                if (ref == null) ref = attr(line, "referer");
                if (ref != null) hdr.put("Referer", ref);
            } else if (line.startsWith("#EXTVLCOPT:")) {
                String opt = line.substring(11).trim();
                int eq = opt.indexOf('=');
                if (eq > 0) {
                    String k = opt.substring(0, eq).trim().toLowerCase();
                    String v = opt.substring(eq + 1).trim();
                    if (k.equals("http-user-agent")) hdr.put("User-Agent", v);
                    else if (k.equals("http-referrer") || k.equals("http-referer")) hdr.put("Referer", v);
                    else if (k.equals("http-origin")) hdr.put("Origin", v);
                }
            } else if (line.startsWith("#EXTHTTP:")) {
                try {
                    JSONObject o = new JSONObject(line.substring(9).trim());
                    java.util.Iterator<String> it = o.keys();
                    while (it.hasNext()) { String k = it.next(); hdr.put(k, o.optString(k)); }
                } catch (Exception ignored) { }
            } else if (!line.startsWith("#")) {
                String u = line;
                int bar = u.indexOf('|');
                if (bar > 0) {   // Kodi style: link|User-Agent=...&Referer=...
                    for (String part : u.substring(bar + 1).split("&")) {
                        int eq = part.indexOf('=');
                        if (eq > 0) {
                            String k = part.substring(0, eq).trim();
                            String v = part.substring(eq + 1).trim();
                            try { v = java.net.URLDecoder.decode(v, "UTF-8"); } catch (Exception ignored) { }
                            hdr.put(k, v);
                        }
                    }
                    u = u.substring(0, bar).trim();
                }
                String n = (name == null || name.isEmpty()) ? "Channel " + (urls.size() + 1) : name;
                mNames.add(n);
                mUrls.add(u);
                mHeaders.add(hdr);
                mLogos.add(logo);
                mGroups.add(grp == null ? "" : grp);
                name = null;
                logo = null;
                hdr = new java.util.HashMap<>();
            }
        }
        applyCustom(keepUrl);
        preloadHlsInfo();
        schedulePrefetch(1000);
    }

    // Piece lists of your own channels: the channel you watched last is read at once, the rest
    // one by one in ONE background thread, a few seconds later (not all together at startup).
    boolean hlsPreloadScheduled = false;

    void preloadHlsInfo() {
        String last = prefs.getString("lastChannel", null);
        if (isOwnHls(last)) loadHlsInfo(cleanUrl(last));
        if (hlsPreloadScheduled) return;
        hlsPreloadScheduled = true;
        h.postDelayed(() -> new Thread(() -> {
            try {
                for (String u : new ArrayList<>(urls)) {
                    if (isFinishing()) return;
                    if (!isOwnHls(u)) continue;
                    String pu = cleanUrl(u);
                    if (hlsInfo.containsKey(pu)) continue;
                    loadHlsInfoNow(pu);
                    Thread.sleep(300);
                }
            } catch (Throwable ignored) { }
        }).start(), 10000);
    }

    // ---------- Channel logos (square, small, saved on the device) ----------

    android.util.LruCache<String, android.graphics.Bitmap> logoCache =
            new android.util.LruCache<String, android.graphics.Bitmap>(
                    (int) Math.min(Runtime.getRuntime().maxMemory() / 16, 8L * 1024 * 1024)) {
                @Override protected int sizeOf(String k, android.graphics.Bitmap b) { return b.getByteCount(); }
            };
    final java.util.concurrent.ExecutorService logoPool = java.util.concurrent.Executors.newFixedThreadPool(3);
    final java.util.Set<String> logoLoading = java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());
    final java.util.Set<String> logoFailed = java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());
    android.graphics.Bitmap logoPlaceholder;
    static final int LOGO_PX = 96;

    int logoSizeDp() { return 44; }

    // Square tile with slightly rounded corners; the logo fits inside without being cut
    android.graphics.Bitmap squareTile(android.graphics.Bitmap src) {
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(LOGO_PX, LOGO_PX, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(out);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.parseColor("#1C2B42"));
        c.drawRoundRect(new android.graphics.RectF(0, 0, LOGO_PX, LOGO_PX), 12, 12, p);
        if (src != null) {
            float pad = 6;
            float box = LOGO_PX - pad * 2;
            float sc = Math.min(box / src.getWidth(), box / src.getHeight());
            float w = src.getWidth() * sc, hh = src.getHeight() * sc;
            float l = (LOGO_PX - w) / 2f, t = (LOGO_PX - hh) / 2f;
            p.setFilterBitmap(true);
            c.drawBitmap(src, null, new android.graphics.RectF(l, t, l + w, t + hh), p);
        } else {
            // default: small TV drawing for channels without a logo
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(5);
            p.setColor(Color.parseColor("#8FA3BC"));
            c.drawRoundRect(new android.graphics.RectF(22, 34, 74, 70), 6, 6, p);
            c.drawLine(38, 22, 48, 33, p);
            c.drawLine(58, 22, 48, 33, p);
        }
        return out;
    }

    // The logo file is named like the channel in your playlist (not a name the customer renamed)
    String logoName(int idx) {
        if (idx < 0 || idx >= urls.size()) return null;
        int mi = mUrls.indexOf(urls.get(idx));
        String n = (mi >= 0 && mi < mNames.size()) ? mNames.get(mi) : names.get(idx);
        return n == null ? null : n.trim();
    }

    // Places to look for the logo: logos/<name>.png (.jpg, .jpeg, .webp), then tvg-logo from the playlist
    List<String> logoCandidates(int idx) {
        List<String> out = new ArrayList<>();
        String n = logoName(idx);
        if (n != null && !n.isEmpty()) {
            String enc = Uri.encode(n);
            for (String ext : new String[]{".png", ".jpg", ".jpeg", ".webp"}) out.add(LOGOS_BASE + enc + ext);
        }
        String tv = (idx >= 0 && idx < logos.size()) ? logos.get(idx) : null;
        if (tv != null && !tv.isEmpty()) out.add(tv);
        return out;
    }

    android.graphics.drawable.Drawable dollarBadge;

    // A plain circled "$" that sits at the end of every channel row, like the reference app.
    android.graphics.drawable.Drawable buildDollarBadge() {
        int sz = (int) dp(26f);
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(sz, sz, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(bmp);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeWidth(dp(2f));
        p.setColor(Color.parseColor("#CCFFFFFF"));
        float r = sz / 2f - dp(2f);
        c.drawCircle(sz / 2f, sz / 2f, r, p);
        p.setStyle(android.graphics.Paint.Style.FILL);
        p.setColor(Color.WHITE);
        p.setTextAlign(android.graphics.Paint.Align.CENTER);
        p.setTextSize(dp(13f));
        p.setTypeface(Typeface.DEFAULT_BOLD);
        float ty = sz / 2f - (p.descent() + p.ascent()) / 2f;
        c.drawText("$", sz / 2f, ty, p);
        android.graphics.drawable.BitmapDrawable d = new android.graphics.drawable.BitmapDrawable(getResources(), bmp);
        d.setBounds(0, 0, sz, sz);
        return d;
    }

    void bindLogo(TextView tv, int idx) {
        // Channel picture-icons in the list are switched off: text only, but every row still
        // carries its own circled "$" badge at the end, like the reference app's channel list.
        tv.setTag(null);
        if (dollarBadge == null) dollarBadge = buildDollarBadge();
        tv.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, dollarBadge, null);
        tv.setCompoundDrawablePadding((int) dp(14f));
    }

    void setRowIcon(TextView tv, android.graphics.Bitmap b) {
        if (true) return;
        android.graphics.drawable.BitmapDrawable d = new android.graphics.drawable.BitmapDrawable(getResources(), b);
        int sz = (int) dp(logoSizeDp());
        d.setBounds(0, 0, sz, sz);
        tv.setCompoundDrawablesRelative(d, null, null, null);
        tv.setCompoundDrawablePadding((int) dp(14));
    }

    byte[] fetchBytes(String address) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(address).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10)");
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            if (c.getResponseCode() != 200) return null;   // 404 = no logo with this name/extension
            try (InputStream in = c.getInputStream(); java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0 && bo.size() < 2 * 1024 * 1024) bo.write(buf, 0, n);
                return bo.toByteArray();
            }
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) { try { c.disconnect(); } catch (Throwable ignored) { } }
        }
    }

    void loadLogo(final String key, final List<String> candidates) {
        if (!logoLoading.add(key)) return;
        logoPool.execute(() -> {
            android.graphics.Bitmap tile = null;
            File f = new File(new File(getCacheDir(), "logos"), Integer.toHexString(key.hashCode()) + ".png");
            try {
                // a saved copy is used for one day; after that the logo is checked again on GitHub,
                // so a new logo you upload replaces the old one
                boolean freshFile = f.exists() && System.currentTimeMillis() - f.lastModified() < 24L * 3600 * 1000;
                if (freshFile) tile = BitmapFactory.decodeFile(f.getPath());
                if (tile == null) {
                    for (String address : candidates) {
                        byte[] data = fetchBytes(address);
                        if (data == null || data.length == 0) continue;
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(data, 0, data.length, o);
                        int sample = 1;
                        while (o.outWidth / (sample * 2) >= LOGO_PX && o.outHeight / (sample * 2) >= LOGO_PX) sample *= 2;
                        o = new BitmapFactory.Options();
                        o.inSampleSize = sample;
                        android.graphics.Bitmap src = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                        if (src == null) continue;
                        tile = squareTile(src);
                        src.recycle();
                        f.getParentFile().mkdirs();
                        try (FileOutputStream out = new FileOutputStream(f)) {
                            tile.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                        }
                        break;
                    }
                    if (tile == null && f.exists()) tile = BitmapFactory.decodeFile(f.getPath());   // offline: use the old copy
                }
            } catch (Throwable ignored) { }
            final android.graphics.Bitmap done = tile;
            logoLoading.remove(key);
            if (done == null) { logoFailed.add(key); return; }
            logoCache.put(key, done);
            runOnUiThread(() -> {
                for (int i = 0; i < list.getChildCount(); i++) {
                    View v = list.getChildAt(i);
                    if (v instanceof TextView && key.equals(v.getTag())) setRowIcon((TextView) v, done);
                }
            });
        });
    }

    // ---------- Personal channel list (search, move, rename, hide) ----------

    java.util.List<String> loadList(String key) {
        java.util.List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }

    void saveList(String key, java.util.List<String> l) {
        prefs.edit().putString(key, new JSONArray(l).toString()).apply();
    }

    JSONObject loadNames() {
        try { return new JSONObject(prefs.getString("my_names", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    // Builds the customer's list from your playlist + their changes. Channel 1 always stays first.
    // New channels you add later appear at the end of their list.
    void applyCustom(String keepUrl) {
        java.util.List<String> order = loadList("my_order");
        java.util.Set<String> hidden = new java.util.HashSet<>(loadList("my_hidden"));
        JSONObject renamed = loadNames();
        java.util.List<Integer> idx = new ArrayList<>();
        if (!mUrls.isEmpty()) idx.add(0);
        java.util.Set<Integer> used = new java.util.HashSet<>(idx);
        for (String key : order) {
            int i = mUrls.indexOf(key);
            if (i > 0 && !used.contains(i) && !hidden.contains(key)) { idx.add(i); used.add(i); }
        }
        for (int i = 1; i < mUrls.size(); i++) {
            if (!used.contains(i) && !hidden.contains(mUrls.get(i))) { idx.add(i); used.add(i); }
        }
        names.clear(); urls.clear(); headers.clear(); labels.clear(); logos.clear(); groups.clear();
        for (int i : idx) {
            String u = mUrls.get(i);
            String n = (i > 0) ? renamed.optString(u, mNames.get(i)) : mNames.get(i);
            names.add(n);
            urls.add(u);
            headers.add(mHeaders.get(i));
            logos.add(i < mLogos.size() ? mLogos.get(i) : null);
            groups.add(i < mGroups.size() ? mGroups.get(i) : "");
            labels.add(urls.size() + "    " + n);
        }
        if (keepUrl != null) {
            int k = urls.indexOf(keepUrl);
            if (k >= 0) current = k;
        }
        if (current >= urls.size()) current = urls.isEmpty() ? -1 : 0;
        applyFilter();
        warmArchiveHosts();
    }

    long archiveWarmedAt = 0;
    // Your own channels (Archive.org and similar) can take a few seconds to start the first
    // time, mostly because the phone/box still needs to find the server (DNS), open a secure
    // connection to it, and wait for it to answer — before a single second of video has even
    // started downloading. None of that depends on which of your channels gets opened, only on
    // which server it comes from, so this does all of that waiting ahead of time, quietly in the
    // background, as soon as the channel list is ready — long before the viewer actually presses
    // anything. By the time they do open one of these channels, the connection to its server is
    // usually already open and warm, so only the actual video itself is left to wait for.
    void warmArchiveHosts() {
        if (archiveOk == null || urls.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (now - archiveWarmedAt < 150000) return;   // already warmed recently, no need again yet
        archiveWarmedAt = now;
        java.util.LinkedHashSet<String> hosts = new java.util.LinkedHashSet<>();
        for (String u : urls) {
            if (!isLoopChannel(u)) continue;
            try {
                String h = Uri.parse(u).getHost();
                if (h != null) hosts.add(h);
            } catch (Throwable ignored) { }
            if (hosts.size() >= 8) break;   // a handful is enough; avoid warming up too many at once
        }
        for (String host : hosts) {
            new Thread(() -> {
                try {
                    okhttp3.Request req = new okhttp3.Request.Builder()
                            .url("https://" + host + "/").head().build();
                    archiveOk.newCall(req).execute().close();
                } catch (Throwable ignored) { }   // this is only a head start, never required
            }).start();
        }
    }

    // Show only the channels of the chosen group (or all). Channel numbers stay global.
    void applyFilter() {
        if (filterGroup == null) buildGroupNames();
        boolean all = (filterGroup == null || filterGroup.isEmpty());
        viewIdx.clear(); viewLabels.clear();
        for (int i = 0; i < urls.size(); i++) {
            if (all || groups.get(i).equalsIgnoreCase(filterGroup)) {
                viewIdx.add(i);
                viewLabels.add(viewIdx.size() + " - " + names.get(i));   // numbers 1..N
            }
        }
        if (viewIdx.isEmpty()) {   // safety: show all if the group is empty
            for (int i = 0; i < urls.size(); i++) { viewIdx.add(i); viewLabels.add(viewIdx.size() + " - " + names.get(i)); }
        }
        adapter.notifyDataSetChanged();
        int p = viewIdx.indexOf(current);
        if (p >= 0) list.setItemChecked(p, true);
    }

    // ----- Groups screen -----
    // "Kurdî" or "Kurdî Channels" -> always shown as "Kurdî Channels"
    String displayGroup(String v) {
        String s = v.trim();
        String low = s.toLowerCase();
        if (low.endsWith(" channels")) s = s.substring(0, s.length() - 9).trim();
        else if (low.endsWith(" channel")) s = s.substring(0, s.length() - 8).trim();
        return s;
    }

    void buildGroupNames() {
        groupValues.clear(); groupNames.clear();
        groupValues.add("");                                   // "" = All Channels
        groupNames.add("All Channels  [" + mNames.size() + "]");
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (String g : mGroups) if (g != null && !g.isEmpty()) set.add(g);
        for (String v : set) {
            int c = 0;
            for (String g : mGroups) if (v.equalsIgnoreCase(g)) c++;
            groupValues.add(v);
            groupNames.add(displayGroup(v) + "  [" + c + "]");
        }
        if (filterGroup == null || !groupValues.contains(filterGroup)) filterGroup = "";  // default All
    }

    void buildGroupBox() {
        if (groupBox != null) return;
        ViewGroup root = (ViewGroup) playerView.getParent();
        groupBox = new android.widget.LinearLayout(this);
        groupBox.setOrientation(android.widget.LinearLayout.VERTICAL);
        groupBox.setBackgroundColor(Color.parseColor("#F20E1A2B"));
        groupBox.setPadding((int) dp(8), (int) dp(18), 0, (int) dp(10));   // small insets for TVs that cut the edges
        TextView title = new TextView(this);
        title.setText("Categories");
        title.setTextColor(SIG_GOLD);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setPadding((int) dp(26), 0, (int) dp(20), (int) dp(8));
        groupBox.addView(title);
        groupScroll = new android.widget.ScrollView(this);
        groupScroll.setVerticalScrollBarEnabled(false);
        groupRows = new android.widget.LinearLayout(this);
        groupRows.setOrientation(android.widget.LinearLayout.VERTICAL);
        groupScroll.addView(groupRows);
        groupBox.addView(groupScroll, new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                (int) dp(320), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START | Gravity.TOP);
        root.addView(groupBox, lp);
        groupBox.setVisibility(View.GONE);
    }

    void renderGroupRows() {
        if (groupRows == null) return;
        groupRows.removeAllViews();
        for (int i = 0; i < groupNames.size(); i++) {
            TextView t = new TextView(this);
            t.setText(i == 0 ? groupNames.get(i) : (i + " - " + groupNames.get(i)));   // All Channels has no number; Kurdi=1 ... Farsi=7
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            t.setTextColor(Color.WHITE);
            t.setPadding((int) dp(26), (int) dp(11), (int) dp(20), (int) dp(11));
            if (i == groupSel) {
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                bg.setColor(Color.parseColor("#33F2B33D"));
                t.setBackground(bg);
                t.setTypeface(Typeface.DEFAULT_BOLD);
            }
            groupRows.addView(t);
        }
        if (groupScroll != null) {
            final int sel = groupSel;
            groupScroll.post(() -> {
                View c = groupRows.getChildAt(sel);
                if (c != null) {
                    android.graphics.Rect r = new android.graphics.Rect(c.getLeft(), c.getTop(), c.getRight(), c.getBottom());
                    groupScroll.requestChildRectangleOnScreen(groupRows, r, false);
                }
            });
        }
    }

    boolean groupsOpen() { return groupBox != null && groupBox.getVisibility() == View.VISIBLE; }

    void openGroups() {
        buildGroupNames();
        if (groupNames.isEmpty()) return;   // no groups in the playlist
        buildGroupBox();
        groupSel = 0;
        if (filterGroup != null) { int kk = groupValues.indexOf(filterGroup); if (kk >= 0) groupSel = kk; }
        renderGroupRows();
        groupBox.setVisibility(View.VISIBLE);
        groupBox.bringToFront();
    }

    void closeGroups() { if (groupBox != null) groupBox.setVisibility(View.GONE); }

    // Open on the channel the viewer watched last (or channel 1). Set its group so numbers/zap match.
    void openLast() {
        if (urls.isEmpty()) return;
        filterGroup = "";          // All Channels
        buildGroupNames();
        applyFilter();
        tune(0);                   // always open on channel 1 (Reklam)
    }

    // When the app opens, show the Groups screen first (once), so the viewer picks a category.
    void maybeStartupGroups() {
        if (startupGroupsDone || urls.isEmpty()) return;
        startupGroupsDone = true;
        buildGroupNames();
        if (!groupNames.isEmpty()) openGroups();
    }

    void applyGroupSelection() {
        if (groupSel >= 0 && groupSel < groupValues.size()) filterGroup = groupValues.get(groupSel);
        applyFilter();
        closeGroups();
        if (guide.getVisibility() != View.VISIBLE) openGuide();
        else {
            list.requestFocus();
            int p = viewIdx.indexOf(current); if (p < 0) p = 0;
            list.setSelectionFromTop(p, 0);
        }
        resetGuideTimer();
    }

    String keepCurrentUrl() {
        return (current >= 0 && current < urls.size()) ? urls.get(current) : null;
    }

    android.widget.EditText inputBox(String text, boolean numbers) {
        android.widget.EditText e = new android.widget.EditText(this);
        e.setSingleLine(true);
        if (text != null) { e.setText(text); e.setSelection(text.length()); }
        if (numbers) e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        int p = (int) dp(20);
        e.setPadding(p, p / 2, p, p / 2);
        return e;
    }

    void showKeyboard(AlertDialog d) {
        try {
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        } catch (Exception ignored) { }
    }

    // Hold OK (or Menu) on a channel in the list
    void channelMenu(int pos) {
        if (pos < 0 || pos >= urls.size()) return;
        h.removeCallbacks(hideGuide);
        java.util.List<String> items = new ArrayList<>();
        if (pos > 0) {   // channel 1 (shop ad) is locked
            items.add("Rename this channel");
            items.add("Move this channel");
            items.add("Delete this channel");
        }
        items.add("Reset the channel list");
        new AlertDialog.Builder(this)
                .setTitle((pos + 1) + "   " + names.get(pos) + (pos == 0 ? "   (can't be changed)" : ""))
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    String it = items.get(w);
                    if (it.startsWith("Rename")) renameDialog(pos);
                    else if (it.startsWith("Move")) moveDialog(pos);
                    else if (it.startsWith("Delete")) hideChannel(pos);
                    else if (it.startsWith("Reset")) resetDialog();
                })
                .setOnDismissListener(d -> resetGuideTimer())
                .show();
    }

    void searchDialog() {
        android.widget.EditText e = inputBox("", false);
        e.setHint("Channel name");
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Search channels")
                .setView(e)
                .setPositiveButton("Search", (x, w) -> showResults(e.getText().toString()))
                .setNegativeButton("Cancel", null)
                .create();
        e.setOnEditorActionListener((v, a, ev) -> { d.dismiss(); showResults(e.getText().toString()); return true; });
        showKeyboard(d);
        d.show();
        e.requestFocus();
    }

    void showResults(String q) {
        String query = q.trim().toLowerCase();
        if (query.isEmpty()) return;
        java.util.List<Integer> found = new ArrayList<>();
        java.util.List<String> shown = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            if (names.get(i).toLowerCase().contains(query) || String.valueOf(i + 1).equals(query)) {
                found.add(i);
                shown.add((i + 1) + "    " + names.get(i));
            }
        }
        if (found.isEmpty()) {
            new AlertDialog.Builder(this).setMessage("No channel found for \"" + q.trim() + "\".")
                    .setPositiveButton("OK", null).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(found.size() + " found")
                .setItems(shown.toArray(new String[0]), (d, w) -> {
                    closeGuide();
                    tune(found.get(w));
                })
                .setNegativeButton("Close", null)
                .show();
    }

    void moveDialog(int pos) {
        int max = urls.size();
        android.widget.EditText e = inputBox("", true);
        e.setHint("2 – " + max);
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Move \"" + names.get(pos) + "\" to number:")
                .setView(e)
                .setPositiveButton("Move", (x, w) -> {
                    int to;
                    try { to = Integer.parseInt(e.getText().toString().trim()); } catch (Exception ex) { return; }
                    to = Math.max(2, Math.min(max, to));
                    String keep = keepCurrentUrl();
                    java.util.List<String> order = new ArrayList<>(urls.subList(1, urls.size()));
                    String key = urls.get(pos);
                    order.remove(key);
                    order.add(to - 2, key);
                    saveList("my_order", order);
                    applyCustom(keep);
                    list.setSelection(to - 1);
                })
                .setNegativeButton("Cancel", null)
                .create();
        showKeyboard(d);
        d.show();
        e.requestFocus();
    }

    void renameDialog(int pos) {
        String key = urls.get(pos);
        android.widget.EditText e = inputBox(names.get(pos), false);
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Rename channel")
                .setView(e)
                .setPositiveButton("Save", (x, w) -> {
                    JSONObject r = loadNames();
                    String n = e.getText().toString().trim();
                    int mi = mUrls.indexOf(key);
                    try {
                        if (n.isEmpty() || (mi >= 0 && n.equals(mNames.get(mi)))) r.remove(key);
                        else r.put(key, n);
                    } catch (Exception ignored) { }
                    prefs.edit().putString("my_names", r.toString()).apply();
                    applyCustom(keepCurrentUrl());
                    list.setSelection(pos);
                })
                .setNegativeButton("Cancel", null)
                .create();
        showKeyboard(d);
        d.show();
        e.requestFocus();
    }

    void hideChannel(int pos) {
        String key = urls.get(pos);
        new AlertDialog.Builder(this)
                .setTitle("Delete \"" + names.get(pos) + "\"?")
                .setMessage("You can get it back anytime with \"Reset the channel list\".")
                .setPositiveButton("Delete", (x, w) -> {
                    java.util.List<String> hid = loadList("my_hidden");
                    if (!hid.contains(key)) hid.add(key);
                    saveList("my_hidden", hid);
                    boolean wasCurrent = (pos == current);
                    String keep = wasCurrent ? null : keepCurrentUrl();
                    applyCustom(keep);
                    if (wasCurrent && !urls.isEmpty()) tune(Math.min(pos, urls.size() - 1));
                    list.setSelection(Math.min(pos, Math.max(0, urls.size() - 1)));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    void hiddenDialog() {
        java.util.List<String> hid = loadList("my_hidden");
        java.util.List<String> keys = new ArrayList<>();
        java.util.List<String> shown = new ArrayList<>();
        for (String k : hid) {
            int i = mUrls.indexOf(k);
            if (i >= 0) { keys.add(k); shown.add(mNames.get(i)); }
        }
        if (keys.isEmpty()) {
            new AlertDialog.Builder(this).setMessage("You have no hidden channels.").setPositiveButton("OK", null).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Tap a channel to show it again")
                .setItems(shown.toArray(new String[0]), (d, w) -> {
                    java.util.List<String> h2 = loadList("my_hidden");
                    h2.remove(keys.get(w));
                    saveList("my_hidden", h2);
                    applyCustom(keepCurrentUrl());
                })
                .setNegativeButton("Close", null)
                .show();
    }

    void resetDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Reset the channel list?")
                .setMessage("All renamed, moved and deleted channels go back to the original list.")
                .setPositiveButton("Reset", (x, w) -> {
                    prefs.edit().remove("my_order").remove("my_names").remove("my_hidden").apply();
                    applyCustom(keepCurrentUrl());
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---------- Playback ----------

    // A live channel that is still on "Loading" a while after you opened it gets a fresh
    // connection, quietly (the same as switching away and back). At most 2 times per channel.
    int startTries = 0;
    final Runnable startCheck = new Runnable() {
        @Override public void run() {
            if (diagOn) return;   // test screen on: show one clean attempt, no quiet restarts
            if (player == null || blockedNow || playedOk || current < 0 || current >= urls.size()) return;
            if (player.getPlaybackState() != Player.STATE_BUFFERING) return;   // playing, or already "not available"
            String u = urls.get(current);
            if (u.contains("#web") || isLoopChannel(u) || startTries >= 2) return;
            startTries++;
            int keep = startTries;
            silentTune = true;
            tune(current);
            silentTune = false;
            startTries = keep;
            h.postDelayed(this, 10000);
        }
    };

    // ---------- (VLC engine removed, as in version 1.589) ----------
    boolean vlcActive = false;
    boolean vlcStarted = false;
    final java.util.HashSet<String> noVlc = new java.util.HashSet<>();
    void stopVlc() { vlcActive = false; }
    boolean playVlc(String url) { return false; }
    String vlcKey(String u) { return "vlc_" + u; }
    final Runnable vlcStartCheck = new Runnable() { @Override public void run() { } };

    // Sound but no picture (typical for HEVC/H.265 channels whose hardware decoder stays silent):
    // switch to the software video decoder and reopen the channel once, like VLC would do.
    boolean pictureShown = false;
    boolean dVideoSeen() { return dVideo != null && !dVideo.equals("-") && !dVideo.isEmpty(); }
    int softTries = 0;
    int noPicChecks = 0;
    final Runnable noPictureCheck = new Runnable() {
        @Override public void run() {
            try {
                if (player == null || blockedNow || current < 0 || current >= urls.size()) return;
                if (pictureShown) return;
                String u = urls.get(current);
                int ps = player.getPlaybackState();
                if (ps == Player.STATE_IDLE || ps == Player.STATE_ENDED) return;
                if (u.contains("#web") && webWaitMsg) return;
                noPicChecks++;
                // radio / audio-only channels have no video track: nothing to fix there
                if (!player.getCurrentTracks().containsType(C.TRACK_TYPE_VIDEO)
                        && ps == Player.STATE_READY && !dVideoSeen()) return;
                boolean sound = playedOk || ps == Player.STATE_READY;
                if (vlcActive) return;
                if (false) {
                    // sound but no picture: let VLC's engine play it, and remember that for this channel
                    String pu = u.replace("#noticker", "");
                    player.stop();
                    stopVlc();
                    if (playVlc(pu)) {
                        prefs.edit().putBoolean(vlcKey(u), true).apply();
                        return;
                    }
                }
                if (sound && softTries < 1) {
                    softTries++;
                    softVideo = true;
                    silentTune = true;
                    try { tune(current); } finally { silentTune = false; }
                    return;
                }
                if (noPicChecks < 4) h.postDelayed(this, 4000);
            } catch (Throwable ignored) { }
        }
    };

    void tune(int i) {
        if (blockedNow || !licOk) return;
        if (i >= 0 && i < urls.size()) prefs.edit().putString("lastChannel", urls.get(i)).apply();
        h.removeCallbacks(startCheck);
        if (!silentTune && pendingRetry != null) { h.removeCallbacks(pendingRetry); pendingRetry = null; }
        if (!silentTune) {
            startTries = 0;
            h.postDelayed(startCheck, 8000);
            diagReset();
        } else {
            dSilent++;
        }
        stopGrabber();
        // a background search for web page channels must never compete with the channel being opened
        stopPrefetch();
        schedulePrefetch(8000);
        int n = urls.size();
        if (n == 0) return;
        current = ((i % n) + n) % n;
        retries = 0;
        if (webWaitMsg) { stopWebWait(); status.setVisibility(View.GONE); }
        try {   // back to normal when a channel opens, so an old picture is never kept
            playerView.setKeepContentOnPlayerReset(false);
            playerView.setShutterBackgroundColor(Color.BLACK);
        } catch (Throwable ignored) { }
        if (!silentTune) {
            playedOk = false; midTries = 0; autoRetries = 0; softVideo = false; softTries = 0;
            // A fresh, deliberate channel open always starts at full quality again; any step-down
            // only applies to the channel that actually showed the stalling, not the next one.
            qualityCapLevel = 0; lastStallAt = 0; applyQualityCap();
        }
        h.removeCallbacks(vlcStartCheck);
        stopVlc();
        pictureShown = false;
        hideTuningOverlay();
        noPicChecks = 0;
        h.removeCallbacks(noPictureCheck);
        String url = urls.get(current);
        if (!isLoopChannel(url) || !prefs.contains(finalKey(url))) archiveRetried = false;
        if (!silentTune) {
            osd.setVisibility(View.GONE);
            if (logoBox != null) logoBox.setAlpha(0f);
            h.removeCallbacks(hideOsd);
            sigStart();
        }
        list.setItemChecked(current, true);

        // Web page channel (link ends with #web): find the video inside the page, then play it
        if (url.contains("#web")) {
            String page = url.replace("#web", "").replace("#noticker", "").trim();
            // switch right away: stop the previous channel and show a black screen with "Loading…"
            player.stop();
            player.clearMediaItems();
            player.setRepeatMode(Player.REPEAT_MODE_OFF);
            showStatus("Loading…");
            updateTicker();
            // Allow a few fresh searches if the saved link fails — but only reset the count on a
            // real, deliberate channel open. The retry below calls tune() again by itself when a
            // fresh search also fails; if this reset happened on every entry here, each retry's
            // own tune() call would reset it right back to zero, letting it retry forever.
            if (!silentTune) {
                webRetryCount = 0;
                showWebWait();   // the 30 → 1 count shows once, for the real open — not for every retry
            }
            String[] f = webFound.get(page);
            if (f != null) {
                playWeb(page, f[0]);  // play the remembered link at once
                // An old saved link may be dead: search for a fresh one at the same time, so a dead link
                // does not cost extra waiting. The search stops by itself as soon as the saved link plays.
                long age = Long.MAX_VALUE;
                try { age = System.currentTimeMillis() - Long.parseLong(f[1]); } catch (Throwable ignored) { }
                if (age > WEB_FRESH_MS) grabWeb(page, current);
            }
            else { grabWeb(page, current); }
            return;
        }

        if (!silentTune) showTuningOverlay();

        // Always give the next channel a fresh video decoder. This TV's decoder (Rockchip) stops
        // producing pictures when it is re-used for a channel with a different picture format:
        // the data loads, but no picture ever appears. stop() releases the decoder.
        player.stop();
        setBestQuality(false);
        String playUrl = url.replace("#noticker", "");
        // Falcon 1 (HEVC/H.265 HLS) always plays with VLC's engine; others only if remembered
        // Normal player (fast, no delay) for every channel. Only channels listed here, or ones the app
        // has already learned need VLC (sound but no picture), start with VLC's engine.
        String chName = (current >= 0 && current < names.size() && names.get(current) != null)
                ? names.get(current).toLowerCase(java.util.Locale.ROOT) : "";
        MediaItem.Builder b = new MediaItem.Builder().setUri(playUrl);
        String low = url.toLowerCase();
        boolean isM3u8 = isM3u8Url(url);
        if (isM3u8) {
            b.setMimeType(MimeTypes.APPLICATION_M3U8);
        }
        boolean loopChannel = isLoopChannel(url);
        // Live feature OFF: your own channels always start from the beginning and repeat at the end
        long knownDur = 0;
        syncPending = false;
        player.setRepeatMode(loopChannel ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
        if (!silentTune) showStatus("Loading…");
        if (loopChannel && isM3u8 && hlsFactory != null) {
            // Smart live: open exactly at the start of the piece that is "live" now
            MediaItem item = new MediaItem.Builder().setUri(playUrl).setMimeType(MimeTypes.APPLICATION_M3U8).build();
            MediaSource ms = hlsFactory.createMediaSource(item);
            HlsInfo info = hlsInfo.get(playUrl);
            // Channel 1 (shop ad) starts from the beginning; all other own channels are live
            if (current != 0 && info != null) player.setMediaSource(ms, liveStart(info));
            else {
                player.setMediaSource(ms);
                if (info == null) loadHlsInfo(playUrl);
            }
        } else if (loopChannel && archiveFactory != null && !isM3u8) {  // m3u8 = video in small pieces, uses the normal player
            MediaItem item = new MediaItem.Builder().setUri(playUrl).build();
            MediaSource ms = archiveFactory.createMediaSource(item);
            if (knownDur > 0) player.setMediaSource(ms, livePos(knownDur));
            else player.setMediaSource(ms);
        } else if (current < headers.size() && !headers.get(current).isEmpty()) {
            java.util.Map<String, String> hm = new java.util.HashMap<>(headers.get(current));
            String ua = USER_AGENT;
            for (String k : new ArrayList<>(hm.keySet())) {
                if (k.equalsIgnoreCase("User-Agent")) { ua = hm.remove(k); }
            }
            DefaultHttpDataSource.Factory hf = new DefaultHttpDataSource.Factory()
                    .setUserAgent(ua)
                    .setDefaultRequestProperties(hm)
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(15000)
                    .setReadTimeoutMs(20000);
            MediaSource ms = new DefaultMediaSourceFactory(hf).createMediaSource(b.build());
            player.setMediaSource(ms);
        } else if (knownDur > 0) {
            // Open directly at the live moment: only one load, no jump afterwards
            player.setMediaItem(b.build(), livePos(knownDur));
        } else {
            player.setMediaItem(b.build());
        }
        player.prepare();
        player.play();
        updateTicker();
    }

    // Opens the same channel again with a fresh connection. Many live servers drop the
    // connection after a while; other players (like OTT Player) also reconnect quietly.
    boolean silentTune = false;

    boolean playedOk = false;   // the current channel has shown picture at least once

    // Automatic picture-quality step-down: when a channel freezes/stalls (a sign the
    // connection is too slow for its current quality), the app lowers the quality by itself —
    // HD down toward SD — instead of continuing to ask for a quality the connection can't
    // keep up with. 0 = full/normal quality, 1 = capped around HD, 2 = capped around SD.
    // On purpose, this never quietly climbs back up on its own while you keep watching the same
    // channel: trying a higher quality again is a gamble, and if the connection is still just as
    // slow, that gamble is itself another freeze — the exact thing being avoided. Once a channel
    // has dropped, it stays at that quality for as long as you keep watching it; leaving the
    // channel and coming back (a fresh, deliberate open) is what gives it a clean chance again.
    int qualityCapLevel = 0;
    long lastStallAt = 0;

    void applyQualityCap() {
        try {
            TrackSelectionParameters.Builder b = player.getTrackSelectionParameters().buildUpon();
            if (qualityCapLevel <= 0) {
                b.setMaxVideoSize(Integer.MAX_VALUE, Integer.MAX_VALUE).setMaxVideoBitrate(Integer.MAX_VALUE);
            } else if (qualityCapLevel == 1) {
                b.setMaxVideoSize(1280, 720).setMaxVideoBitrate(2_500_000);  // around HD
            } else {
                b.setMaxVideoSize(720, 480).setMaxVideoBitrate(900_000);    // around SD
            }
            player.setTrackSelectionParameters(b.build());
        } catch (Throwable ignored) { }
    }

    // A real stall/freeze just happened on the channel that's playing now: step the quality
    // down a notch right away, from this very moment, so the picture has a better chance of
    // recovering instead of going black again a few seconds later at the same too-high quality.
    void noteStall() {
        // Turned off: a stall/freeze is simply noted (for the record), but no longer lowers
        // picture quality by itself.
        lastStallAt = System.currentTimeMillis();
    }

    // Picture frozen while the player thinks it is playing (the server jumped in time):
    // if no new picture appears for 6 seconds, quietly reopen the channel (like switching back)
    long lastFrames = -1;
    int frozenMs = 0;
    final Runnable freezeWatch = new Runnable() {
        @Override public void run() {
            try {
                if (player != null && playedOk && !blockedNow
                        && player.getPlaybackState() == Player.STATE_READY && player.getPlayWhenReady()) {
                    androidx.media3.exoplayer.DecoderCounters dc = player.getVideoDecoderCounters();
                    if (dc != null) {
                        dc.ensureUpdated();
                        long frames = dc.renderedOutputBufferCount;
                        if (frames == lastFrames) frozenMs += 2000; else frozenMs = 0;
                        lastFrames = frames;
                        if (frozenMs >= 6000) {
                            frozenMs = 0;
                            lastFrames = -1;
                            midTries = 0;
                            midReconnect();
                        }
                    }
                } else {
                    frozenMs = 0;
                    lastFrames = -1;
                }
            } catch (Throwable ignored) { }
            h.postDelayed(this, 2000);
        }
    };
    int midTries = 0;
    int autoRetries = 0;   // automatic retries after a failed first load

    final Runnable stallCheck = () -> {
        if (player != null && player.getPlaybackState() == Player.STATE_BUFFERING && playedOk) {
            if (!midReconnect()) showStatus("No signal");
        }
    };

    // Reopen the same channel quietly, only if it was already playing.
    // The first 3 tries are immediate; after that it keeps trying every 4 seconds until the
    // channel plays again or the viewer changes channel (it no longer gives up and stays black).
    Runnable pendingRetry;

    boolean midReconnect() {
        if (!playedOk || current < 0 || blockedNow || player == null) return false;
        noteStall();   // this is a real freeze/stall: count it toward stepping quality down
        midTries++;
        final int tries = midTries;
        final int ch = current;
        if (pendingRetry != null) h.removeCallbacks(pendingRetry);
        pendingRetry = () -> {
            pendingRetry = null;
            if (current != ch || blockedNow || player == null) return;
            silentTune = true;
            tune(ch);
            silentTune = false;
            playedOk = true;     // keep allowing quiet reopen while it recovers
            midTries = tries;
        };
        if (tries <= 3) h.post(pendingRetry);
        else {
            showStatus("Reconnecting…");
            h.postDelayed(pendingRetry, 4000L);
        }
        return true;
    }

    // A live channel whose server ended the stream: reopen it again and again (every 1-3 seconds)
    // until it plays or the viewer changes channel.
    boolean reconnect() {
        if (current < 0 || blockedNow || player == null) return false;
        retries++;
        final int ch = current;
        final int r = retries;
        if (pendingRetry != null) h.removeCallbacks(pendingRetry);
        pendingRetry = () -> {
            pendingRetry = null;
            if (current == ch && !blockedNow && player != null) {
                silentTune = true;   // reconnect quietly: no channel name, no message
                tune(ch);
                silentTune = false;
                retries = r;   // keep counting until the channel plays again
            }
        };
        h.postDelayed(pendingRetry, Math.min(1000L * r, 3000L));
        return true;
    }

    // Long screens (phones, wider than a TV) are filled completely; TV-shaped screens stay as they are
    void applyScreenFill() {
        try {
            android.util.DisplayMetrics m = new android.util.DisplayMetrics();
            getWindowManager().getDefaultDisplay().getRealMetrics(m);
            float w = Math.max(m.widthPixels, m.heightPixels), hh = Math.min(m.widthPixels, m.heightPixels);
            boolean longScreen = hh > 0 && (w / hh) > 1.85f;
            // Whole picture on every screen (black bars at the sides on long phone screens, like before)
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        } catch (Throwable ignored) { }
    }

    boolean isTvDevice() {
        try {
            android.app.UiModeManager ui = (android.app.UiModeManager) getSystemService(UI_MODE_SERVICE);
            if (ui != null && ui.getCurrentModeType() == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION) return true;
            android.content.pm.PackageManager pm = getPackageManager();
            if (pm.hasSystemFeature("android.software.leanback")) return true;
            if (!pm.hasSystemFeature("android.hardware.touchscreen")) return true;   // TV boxes have no touch screen
        } catch (Throwable ignored) { }
        return false;
    }

    // ---------- Web page channels (like "URL" in other IPTV apps) ----------

    final java.util.Map<String, String[]> webFound = new java.util.HashMap<>();
    static final long WEB_FRESH_MS = 30 * 60 * 1000L;   // a found link is reused for 30 minutes
    WebGrab playGrab;      // the search for the channel you are opening
    WebGrab preGrab;       // searches done in advance, so channels open instantly
    int webRetryCount = 0;   // how many times this channel open has already retried the search
    boolean webWaitMsg = false;   // true while the "please wait" message of a first-time web channel is on screen
    final java.util.ArrayDeque<String> preQueue = new java.util.ArrayDeque<>();

    // One hidden browser is kept ready and reused for every web-channel search, instead of
    // building a brand new one and throwing it away each time. Creating the browser from
    // scratch has its own startup cost on a slow box, on top of the website's own loading
    // time; reusing the same one skips that cost. If it ever breaks (its page process is
    // killed by Android), this is set back to null so the next search quietly builds a fresh
    // one instead of reusing a broken one.
    android.webkit.WebView sharedHiddenWv;

    interface Found { void on(String url); }

    static boolean isStreamUrl(String u) {
        String l = u.toLowerCase();
        if (l.contains(".ts?") || l.endsWith(".ts") || l.contains(".m4s") || l.contains(".aac")) return false;
        return l.contains(".m3u8") || l.contains(".mpd") || l.contains("m3u8") || l.contains("mpegurl");
    }

    // Some channel-panel links (Stalker/Xtream-style "live.php?...&extension=m3u8") name the
    // format in a query parameter instead of ending the address in ".m3u8" itself. VLC looks at
    // the actual file it gets back and plays it regardless; the normal player here needs to be
    // told up front which kind of file this is, so every place that decides "is this HLS" must
    // check for both forms, not just the ".m3u8" ending, or it silently falls back to the wrong
    // player mode and the channel never plays even though the link is completely correct.
    static boolean isM3u8Url(String u) {
        return u != null && u.toLowerCase(java.util.Locale.ROOT).contains("m3u8");
    }

    // Extra video-link patterns used only inside web pages
    static boolean isPageStreamUrl(String u) {
        if (isStreamUrl(u)) return true;
        String l = u.toLowerCase();
        String path = l.split("\\?")[0];
        if (path.endsWith(".js") || path.endsWith(".css") || path.endsWith(".json") || path.endsWith(".png")
                || path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".svg") || path.endsWith(".gif")
                || path.endsWith(".webp") || path.endsWith(".woff") || path.endsWith(".woff2") || path.endsWith(".html")
                || path.endsWith(".ico") || path.endsWith(".ts") || path.endsWith(".m4s")) return false;
        return path.endsWith(".flv") || path.contains("chunklist") || path.contains("/playlist")
                || (path.contains("manifest") && !path.contains("webmanifest"));
    }

    // Test info for web pages that don't play: the media-like addresses the page asked for
    static boolean looksMedia(String u) {
        String l = u.toLowerCase();
        return l.contains("live") || l.contains("stream") || l.contains("hls") || l.contains("m3u")
                || l.contains(".ts") || l.contains(".mp4") || l.contains(".flv") || l.contains("manifest")
                || l.contains("playlist") || l.contains("chunk") || l.contains("player") || l.contains("embed")
                || l.contains("video") || l.contains("cdn");
    }

    String pageOf(String url) {
        return url.replace("#web", "").replace("#noticker", "").trim();
    }

    // Pages whose text-link did not play: next time go straight to the hidden browser
    final java.util.Set<String> webSkipScan = java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

    // Things the hidden page does not need to find the video: pictures, fonts, ads, trackers
    static boolean isHeavyWebResource(String u, String lu) {
        if (lu.endsWith(".jpg") || lu.endsWith(".jpeg") || lu.endsWith(".png") || lu.endsWith(".gif")
                || lu.endsWith(".webp") || lu.endsWith(".svg") || lu.endsWith(".ico") || lu.endsWith(".woff")
                || lu.endsWith(".woff2") || lu.endsWith(".ttf") || lu.endsWith(".otf")) return true;
        String l = u.toLowerCase();
        return l.contains("doubleclick") || l.contains("googlesyndication") || l.contains("google-analytics")
                || l.contains("googletagmanager") || l.contains("googleadservices") || l.contains("adservice")
                || l.contains("facebook.net") || l.contains("facebook.com/tr") || l.contains("hotjar")
                || l.contains("clarity.ms") || l.contains("histats") || l.contains("popads")
                || l.contains("adsterra") || l.contains("propeller");
    }

    // Opens the page invisibly (full size, behind the video), starts its player, and catches the video link
    class WebGrab {
        final String page;
        final Found found;
        final Runnable failed;
        android.webkit.WebView wv;
        // Some channel pages are just a thin wrapper with no player of their own: the real
        // video page is behind a frame/embed address on another site. When the quick text
        // scan finds one of those instead of a direct stream link, this remembers it so the
        // hidden browser opens THAT page directly instead of the wrapper.
        volatile String framePage = null;
        boolean done = false;
        final java.util.List<String> seen = java.util.Collections.synchronizedList(new ArrayList<>());
        volatile int requests = 0;
        volatile String title = "";
        volatile String jsErr = "";            // test screen: last page script errors
        volatile boolean rendererGone = false; // test screen: the page's browser process died (low memory)
        int pokes = 0;
        final Runnable timeout = () -> finish(null, null);
        final Runnable poke = new Runnable() {
            @Override public void run() {
                if (done || wv == null) return;
                pokes++;
                try {
                    wv.evaluateJavascript("(function(){var v=document.querySelectorAll('video');"
                            + "for(var i=0;i<v.length;i++){try{v[i].muted=true;v[i].play();}catch(e){}}"
                            + "var b=document.querySelectorAll('.vjs-big-play-button,.jw-icon-display,.plyr__control--overlaid,.play-button,.btn-play,[aria-label=Play],[title=Play]');"
                            + "for(var j=0;j<b.length&&j<3;j++){try{b[j].click();}catch(e){}}"
                            + "var s=[];for(var i=0;i<v.length;i++){s.push(v[i].currentSrc||v[i].src||'');}"
                            + "return s.join(' ');})()", res -> {
                        if (res == null || done) return;
                        for (String part : res.replace("\"", "").split(" ")) {
                            if (part.startsWith("http") && isPageStreamUrl(part)) { finish(part, null); return; }
                        }
                    });
                    // a real "tap" in the middle of the page, for players that need a click to start
                    if (pokes == 2 || pokes == 4 || pokes == 7 || pokes == 10 || pokes == 13 || pokes == 17) {
                        float x = wv.getWidth() / 2f, y = wv.getHeight() / 2f;
                        long t = android.os.SystemClock.uptimeMillis();
                        android.view.MotionEvent d = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0);
                        android.view.MotionEvent u = android.view.MotionEvent.obtain(t, t + 60, android.view.MotionEvent.ACTION_UP, x, y, 0);
                        wv.dispatchTouchEvent(d);
                        wv.dispatchTouchEvent(u);
                        d.recycle();
                        u.recycle();
                    }
                } catch (Throwable ignored) { }
                h.postDelayed(this, 1500);
            }
        };

        // Test screen text: what this web page asked for while the app searched for the video link
        String info(String result) {
            StringBuilder b = new StringBuilder();
            b.append("web page: ").append(dCut(page, 100)).append("\n");
            b.append("result: ").append(result).append("  |  page title: ").append(dCut(title, 50))
                    .append("  |  page asked for ").append(requests).append(" addresses  |  checks ").append(pokes).append("\n");
            b.append("browser crashed: ").append(rendererGone ? "YES (low memory)" : "no")
                    .append("  |  page script errors: ").append(jsErr.isEmpty() ? "none" : jsErr).append("\n");
            synchronized (seen) {
                if (seen.isEmpty()) b.append("video-like addresses the page asked for: none\n");
                else {
                    b.append("video-like addresses the page asked for:\n");
                    for (int k = 0; k < seen.size() && k < 8; k++) b.append("   ").append(dCut(seen.get(k), 90)).append("\n");
                }
            }
            return b.toString();
        }

        WebGrab(String page, Found found, Runnable failed) {
            this.page = page;
            this.found = found;
            this.failed = failed;
        }

        boolean scanned = false;   // the quick page-text read was already done for this search

        void start(long timeoutMs) {
            // The quick page-text read and the real hidden browser now both start at once,
            // instead of waiting for the text read to finish first: most channels used to sit
            // through 1-2 seconds of plain reading before the browser even opened, even though
            // the browser was going to be needed anyway. Whichever one finds the video link
            // first wins (finish() below only ever acts on the first result). If the text read
            // finds a frame/embed address instead of a direct link, and the browser is already
            // open and still on the original wrapper page, it is redirected straight to that
            // address rather than left to find its own way there.
            if (!webSkipScan.contains(page)) {
                scanned = true;
                final String ua1 = webUserAgent();
                final String[] frameOut = new String[1];
                new Thread(() -> {
                    final String u = scanPageForStream(page, ua1, frameOut);
                    runOnUiThread(() -> {
                        if (done) return;
                        if (u != null) { finish(u, null); return; }
                        String frame = frameOut[0];
                        if (frame == null) return;
                        framePage = frame;
                        if (wv != null) {
                            java.util.Map<String, String> fh = new java.util.HashMap<>();
                            fh.put("Referer", page);
                            try { wv.loadUrl(frame, fh); } catch (Throwable ignored) { }
                        }
                    });
                }).start();
            }
            startBrowser(timeoutMs);
        }

        void startBrowser(long timeoutMs) {
            try {
                dWebPages++;
                // Reuse the one hidden browser kept warm from the last search instead of
                // building a brand new one — that skips its own startup cost on a slow box.
                // A broken one (its page process got killed) was already cleared to null, so
                // this only ever reuses a healthy one.
                if (sharedHiddenWv != null) {
                    wv = sharedHiddenWv;
                } else {
                    wv = new android.webkit.WebView(MainActivity.this);
                    sharedHiddenWv = wv;
                }
                // This page is hidden and only ever searched by code, never looked at or touched
                // by the viewer, so it must never take the remote control's key presses. Without
                // this, the OK button and up/down can occasionally be swallowed by this invisible
                // page instead of reaching the channel list, while a #web channel is searching.
                wv.setFocusable(false);
                wv.setFocusableInTouchMode(false);
                wv.setClickable(false);
                android.webkit.WebSettings ws = wv.getSettings();
                ws.setJavaScriptEnabled(true);
                ws.setDomStorageEnabled(true);
                ws.setMediaPlaybackRequiresUserGesture(false);
                // Images are left alone here: some player pages wait on a poster/thumbnail
                // image before their script starts the video, and blocking images could stall
                // those pages. The actual video itself is still blocked below, in
                // shouldInterceptRequest, which is the part that matters for data use.
                ws.setUserAgentString(webUserAgent());
                ws.setLoadWithOverviewMode(true);
                ws.setUseWideViewPort(true);
                // Many free/older channel mirrors still serve their video over plain http://
                // from an https:// page; without this, newer Android silently blocks that
                // request before it ever reaches shouldInterceptRequest below.
                try { ws.setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW); } catch (Throwable ignored) { }
                android.webkit.CookieManager.getInstance().setAcceptCookie(true);
                if (Build.VERSION.SDK_INT >= 21) android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);
                wv.setWebViewClient(new android.webkit.WebViewClient() {
                    @Override
                    public void onReceivedSslError(android.webkit.WebView v, android.webkit.SslErrorHandler handler,
                            android.net.http.SslError error) {
                        // This page is only being searched for a video link, never shown to the
                        // viewer or trusted with anything of theirs, so a small free channel
                        // mirror's expired or self-signed certificate should not stop the search.
                        try { handler.proceed(); } catch (Throwable ignored) { handler.cancel(); }
                    }

                    @Override
                    public boolean onRenderProcessGone(android.webkit.WebView v, android.webkit.RenderProcessGoneDetail d) {
                        // On a box with very little memory Android can kill the page's browser process.
                        rendererGone = true;
                        runOnUiThread(() -> {
                            h.removeCallbacks(poke);
                            android.webkit.WebView w = wv;
                            wv = null;
                            if (sharedHiddenWv == w) sharedHiddenWv = null;   // don't hand out a broken one next time
                            if (w != null) {
                                try {
                                    ViewGroup pr = (ViewGroup) w.getParent();
                                    if (pr != null) pr.removeView(w);
                                    w.destroy();
                                } catch (Throwable ignored) { }
                            }
                        });
                        return true;
                    }

                    @Override
                    public android.webkit.WebResourceResponse shouldInterceptRequest(android.webkit.WebView v,
                            android.webkit.WebResourceRequest r) {
                        String u = r.getUrl().toString();
                        requests++;
                        if (isPageStreamUrl(u)) {
                            java.util.Map<String, String> hd = new java.util.HashMap<>();
                            try { if (r.getRequestHeaders() != null) hd.putAll(r.getRequestHeaders()); } catch (Throwable ignored) { }
                            runOnUiThread(() -> finish(u, hd));
                        }
                        else if (looksMedia(u) && seen.size() < 40 && !seen.contains(u)) seen.add(u);
                        // The hidden page must never download or play the video itself: that would
                        // use the TV's video decoder and internet. Give it an empty answer instead.
                        String lu = u.toLowerCase().split("\\?")[0];
                        if (isHeavyWebResource(u, lu) ||
                                isPageStreamUrl(u) || lu.endsWith(".ts") || lu.endsWith(".m4s") || lu.endsWith(".mp4")
                                || lu.endsWith(".m4a") || lu.endsWith(".aac") || lu.endsWith(".m4v")) {
                            return new android.webkit.WebResourceResponse("text/plain", "utf-8",
                                    new java.io.ByteArrayInputStream(new byte[0]));
                        }
                        return null;
                    }
                });
                wv.setWebChromeClient(new android.webkit.WebChromeClient() {
                    @Override public void onReceivedTitle(android.webkit.WebView v, String t) { title = t; }
                    @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage cm) {
                        try {
                            if (cm.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR && jsErr.length() < 240)
                                jsErr = jsErr + dCut(cm.message(), 70) + " ; ";
                        } catch (Throwable ignored) { }
                        return true;
                    }
                });
                wv.setAlpha(0.01f);
                // full size so the page's player really starts, but hidden behind the video.
                // A reused browser is usually already attached here from last time; only
                // move it if it isn't (freshly created, or the player view changed underneath).
                ViewGroup wantParent = (ViewGroup) playerView.getParent();
                if (wv.getParent() != wantParent) {
                    try {
                        ViewGroup oldParent = (ViewGroup) wv.getParent();
                        if (oldParent != null) oldParent.removeView(wv);
                    } catch (Throwable ignored) { }
                    wantParent.addView(wv, 0, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                }
                // If the wrapper page only pointed us at a frame/embed address, open that address
                // itself (with a Referer back to the wrapper, like a real browser would send for
                // an iframe) so its own player script runs as the page, not hidden inside a cross-site
                // frame our page-poke script cannot reach into.
                if (framePage != null) {
                    java.util.Map<String, String> fh = new java.util.HashMap<>();
                    fh.put("Referer", page);
                    wv.loadUrl(framePage, fh);
                } else {
                    wv.loadUrl(page);
                }
                h.postDelayed(poke, 800);
                h.postDelayed(timeout, timeoutMs);
                // Backup for weak boxes: read the page's text directly (no scripts needed) and look for a
                // video link inside it. Used the moment it's found — no more waiting around first.
                final String ua0 = webUserAgent();
                final String scanTarget = framePage != null ? framePage : page;
                if (!scanned) new Thread(() -> {
                    String u = scanPageForStream(scanTarget, ua0);
                    if (u == null) return;
                    final String fu = u;
                    runOnUiThread(() -> { if (!done) finish(fu, null); });
                }).start();
            } catch (Throwable t) {
                finish(null, null);
            }
        }

        void finish(String url, java.util.Map<String, String> hd) {
            if (done) return;
            // cookies the website gave the page (some video servers need them)
            String cookies = null;
            if (url != null) {
                try { cookies = android.webkit.CookieManager.getInstance().getCookie(url); } catch (Throwable ignored) { }
            }
            done = true;
            try { dWebInfo = info(url != null ? "video link found" : "no video link found"); } catch (Throwable ignored) { }
            cleanup();
            if (url != null) {
                JSONObject hj = new JSONObject();
                try {
                    if (hd != null) for (java.util.Map.Entry<String, String> e : hd.entrySet()) hj.put(e.getKey(), e.getValue());
                    if (cookies != null && !cookies.isEmpty()) hj.put("Cookie", cookies);
                } catch (Exception ignored) { }
                webFound.put(page, new String[]{url, String.valueOf(System.currentTimeMillis()), hj.toString()});
                saveWebCache();
                if (found != null) found.on(url);
            } else if (failed != null) {
                failed.run();
            }
        }

        void cleanup() {
            h.removeCallbacks(timeout);
            h.removeCallbacks(poke);
            if (wv != null) {
                android.webkit.WebView w = wv;
                wv = null;
                if (w == sharedHiddenWv) {
                    // Keep it ready for the next search instead of destroying it: stop this
                    // page and sit idle (still hidden, still attached), rather than tearing the
                    // whole browser down and paying its startup cost again next time.
                    try {
                        w.stopLoading();
                        w.loadUrl("about:blank");
                        w.setWebViewClient(new android.webkit.WebViewClient());
                        w.setWebChromeClient(null);
                    } catch (Throwable ignored) { sharedHiddenWv = null; try { w.destroy(); } catch (Throwable ignored2) { } }
                } else {
                    try {
                        ViewGroup p = (ViewGroup) w.getParent();
                        if (p != null) p.removeView(w);
                        w.destroy();
                    } catch (Throwable ignored) { }
                }
            }
        }
    }

    // Reads a web page as plain text and returns the first video link (.m3u8 / .mpd) written inside it, or null.
    String scanPageForStream(String page, String ua) { return scanPageForStream(page, ua, null); }

    // frameOut, if given, is filled with the FIRST frame/embed/resolver address found when the
    // page itself has no direct video link but points at one on another address (frameOut[0]
    // stays null otherwise). Some sites chain two or three such pages together (a channel page
    // pointing at a small resolver script, say), so this follows up to 3 hops looking for a
    // direct video link at each one, the way a real browser opening the page would end up there.
    String scanPageForStream(String page, String ua, String[] frameOut) {
        String cur = page;
        String ref = null;
        long started = System.currentTimeMillis();
        for (int hop = 0; hop < 3; hop++) {
            // This quick text scan must leave real time for the hidden browser fallback within
            // the channel's overall time budget, so it gives up on chasing more hops past ~12s
            // total rather than slowly using up the whole wait on a slow or dead mirror site.
            if (hop > 0 && System.currentTimeMillis() - started > 12000) return null;
            String t = fetchPageText(cur, ua, ref);
            if (t == null) return null;
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("https?://[^\\s\"'<>\\\\]+?\\.(?:m3u8|mpd)[^\\s\"'<>\\\\]*").matcher(t);
            while (m.find()) {
                String u = m.group();
                if (isStreamUrl(u)) return u;
            }
            String frame = findFrameUrl(t, cur);
            if (frame == null || frame.equals(cur)) return null;
            if (hop == 0 && frameOut != null) frameOut[0] = frame;
            ref = cur;
            cur = frame;
        }
        return null;
    }

    // Plain GET of a page's text, with a Referer when following a link from another page.
    String fetchPageText(String url, String ua, String referer) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(6000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept", "text/html,*/*");
            if (referer != null) c.setRequestProperty("Referer", referer);
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                char[] buf = new char[8192];
                int n;
                while ((n = br.read(buf)) > 0 && sb.length() < 1500000) sb.append(buf, 0, n);
            }
            return sb.toString().replace("\\/", "/").replace("\\u002F", "/").replace("\\u002f", "/")
                    .replace("\\u0026", "&").replace("&quot;", "\"").replace("&amp;", "&");
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (c != null) { try { c.disconnect(); } catch (Throwable ignored) { } }
        }
    }

    // Finds the address of a real player/resolver page a wrapper page points to, checked in order:
    // 1) a real <iframe src="..."> or an AMP page's <amp-iframe src="...">

    // 2) a small resolver script address (".php?..." with a channel/stream-looking parameter,
    //    the pattern some Turkish/Kurdish mirror sites use to hand out the live link)
    // 3) a bare link that names itself as a frame/embed/live-player address
    static String findFrameUrl(String html, String baseUrl) {
        try {
            java.util.regex.Matcher im = java.util.regex.Pattern
                    .compile("<[a-zA-Z0-9-]*iframe[^>]+src=[\"']([^\"']+)[\"']", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html);
            String cand = im.find() ? im.group(1) : null;
            if (cand == null) {
                java.util.regex.Matcher pm = java.util.regex.Pattern
                        .compile("https?://[^\\s\"'<>\\\\]+?\\.php\\?[^\\s\"'<>\\\\]*(?:kanal|channel|yayin|stream|id)=[^\\s\"'<>\\\\]*",
                                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html);
                if (pm.find()) cand = pm.group();
            }
            if (cand == null) {
                java.util.regex.Matcher fm = java.util.regex.Pattern
                        .compile("https?://[^\\s\"'<>\\\\]*(?:frame|embed|geolive|player)[^\\s\"'<>\\\\]*",
                                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html);
                if (fm.find()) cand = fm.group();
            }
            if (cand == null) return null;
            String u = cand.startsWith("//") ? "https:" + cand : new URL(new URL(baseUrl), cand).toString();
            String lu = u.toLowerCase();
            if (lu.contains("doubleclick") || lu.contains("googlesyndication") || lu.contains("googletagmanager")
                    || lu.contains("google.com") || lu.contains("facebook.com") || lu.contains("disqus")
                    || lu.contains("recaptcha")) return null;
            return u;
        } catch (Throwable t) { return null; }
    }

    void grabWeb(String page, int ch) {
        stopGrabber();
        stopPrefetch();   // the channel you open comes first
        final WebGrab[] me = new WebGrab[1];
        playGrab = new WebGrab(page, url -> {
            playGrab = null;
            if (current == ch) playWeb(page, url);
            schedulePrefetch(3000);
        }, () -> {
            playGrab = null;
            if (current == ch) {
                showStatus("No signal");
            }
            schedulePrefetch(3000);
        });
        me[0] = playGrab;
        playGrab.start(30000);   // give up after 30 seconds and show "No signal"
    }

    void stopGrabber() {
        if (playGrab != null) {
            WebGrab g = playGrab;
            playGrab = null;
            g.done = true;
            g.cleanup();
        }
    }

    // ---- find the links of all web page channels in advance (one at a time, in the background)
    final Runnable prefetchStep = this::prefetchNext;

    // Background searching is ON: a little after the app opens (and while a channel is playing),
    // the app quietly finds the video links of the web page channels (Kurdmax Sorani/Badini),
    // so they open fast the first time. It searches one at a time and refreshes every ~10 minutes.
    // Background searching is now OFF: it made the remote slow on weak TV boxes.
    // Web channels are found only when you open them (saved links are still used).
    static final boolean BACKGROUND_SEARCH = false;

    void schedulePrefetch(long delayMs) {
        h.removeCallbacks(prefetchStep);
        if (!BACKGROUND_SEARCH) return;
        h.postDelayed(prefetchStep, delayMs);
    }

    void stopPrefetch() {
        h.removeCallbacks(prefetchStep);
        if (preGrab != null) {
            WebGrab g = preGrab;
            preGrab = null;
            g.done = true;
            g.cleanup();
        }
    }

    // Highlight-ahead search: while browsing the channel list, look up the web link for
    // whichever single channel is currently highlighted, so pressing OK can play it right away
    // instead of starting the search from zero. Never more than one of these runs at a time.
    WebGrab peekGrab;
    String peekPage;
    final Runnable peekStart = () -> {
        if (peekPage == null || playGrab != null || preGrab != null || peekGrab != null
                || blockedNow || !licOk || guide.getVisibility() != View.VISIBLE) return;
        String[] f = webFound.get(peekPage);
        boolean fresh = f != null && System.currentTimeMillis() - Long.parseLong(f[1]) < WEB_FRESH_MS;
        if (fresh) return;
        final String pg = peekPage;
        peekGrab = new WebGrab(pg, url -> { if (peekGrab != null && peekGrab.page.equals(pg)) peekGrab = null; },
                () -> { if (peekGrab != null && peekGrab.page.equals(pg)) peekGrab = null; });
        peekGrab.start(12000);
    };
    void stopPeek() {
        if (peekGrab != null) {
            WebGrab g = peekGrab;
            peekGrab = null;
            g.done = true;
            g.cleanup();
        }
    }

    void prefetchNext() {
        if (!BACKGROUND_SEARCH) return;
        if (playGrab != null || preGrab != null || blockedNow || !licOk) return;
        // only search in the background while a channel is already playing
        if (player == null || player.getPlaybackState() != Player.STATE_READY) { schedulePrefetch(5000); return; }
        if (preQueue.isEmpty()) {
            for (String u : urls) {
                if (!u.contains("#web")) continue;
                String page = pageOf(u);
                String[] f = webFound.get(page);
                // refresh links older than 10 minutes, so a fresh link is always ready
                boolean fresh = f != null && System.currentTimeMillis() - Long.parseLong(f[1]) < 10 * 60 * 1000L;
                if (!fresh && !preQueue.contains(page)) preQueue.add(page);
            }
            if (preQueue.isEmpty()) { schedulePrefetch(3 * 60 * 1000L); return; }   // check again later
        }
        String page = preQueue.poll();
        preGrab = new WebGrab(page, url -> { preGrab = null; schedulePrefetch(1000); },
                () -> { preGrab = null; schedulePrefetch(1000); });
        preGrab.start(30000);
    }

    void setBestQuality(boolean on) {
        try {
            player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                    .setForceHighestSupportedBitrate(on).build());
        } catch (Throwable ignored) { }
    }

    String webUserAgent() {
        try {
            return android.webkit.WebSettings.getDefaultUserAgent(this).replace("; wv", "");
        } catch (Throwable t) {
            return "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36";
        }
    }

    String lastWebTried;

    void playWeb(String page, String m3u8) {
        lastWebTried = m3u8;
        java.util.Map<String, String> hm = new java.util.HashMap<>();
        String ua = webUserAgent();
        String[] f = webFound.get(page);
        boolean haveExact = false;
        if (f != null && f.length > 2 && f[2] != null) {
            try {
                JSONObject hj = new JSONObject(f[2]);
                java.util.Iterator<String> it = hj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    String v = hj.optString(k);
                    if (k.equalsIgnoreCase("User-Agent")) { ua = v; continue; }
                    if (k.equalsIgnoreCase("Range") || k.equalsIgnoreCase("Accept-Encoding")) continue;
                    hm.put(k, v);
                    if (k.equalsIgnoreCase("Referer")) haveExact = true;
                }
            } catch (Exception ignored) { }
        }
        if (!haveExact) {   // the page's own address and website, like a browser sends
            hm.put("Referer", page);
            try {
                Uri pu = Uri.parse(page);
                hm.put("Origin", pu.getScheme() + "://" + pu.getHost());
            } catch (Exception ignored) { }
        }
        DefaultHttpDataSource.Factory hf = new DefaultHttpDataSource.Factory()
                .setUserAgent(ua)
                .setDefaultRequestProperties(hm)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(20000);
        MediaItem item = new MediaItem.Builder().setUri(m3u8)
                .setMimeType(m3u8.toLowerCase().contains(".mpd") ? MimeTypes.APPLICATION_MPD : MimeTypes.APPLICATION_M3U8).build();
        setBestQuality(true);   // web page channels: always the best quality the page offers
        player.setMediaSource(new DefaultMediaSourceFactory(hf).createMediaSource(item));
        player.prepare();
        player.play();
    }

    String cleanUrl(String u) {
        return u == null ? null : u.replace("#noticker", "");
    }

    boolean isOwnHls(String u) {
        return u != null && isLoopChannel(u) && isM3u8Url(u);
    }

    // Read the list of pieces (start time and link of each piece) once, in the background
    void loadHlsInfo(String playUrl) {
        if (playUrl == null || hlsInfo.containsKey(playUrl)) return;
        new Thread(() -> loadHlsInfoNow(playUrl)).start();
    }

    void loadHlsInfoNow(String playUrl) {
        {
            String text = download(playUrl);
            if (text == null) return;
            java.util.ArrayList<Long> durs = new java.util.ArrayList<>();
            java.util.ArrayList<String> us = new java.util.ArrayList<>();
            double pending = -1;
            for (String line : text.split("\n")) {
                line = line.trim();
                if (line.startsWith("#EXTINF:")) {
                    try {
                        String v = line.substring(8);
                        int comma = v.indexOf(',');
                        pending = Double.parseDouble(comma >= 0 ? v.substring(0, comma) : v);
                    } catch (Exception e) { pending = -1; }
                } else if (!line.isEmpty() && !line.startsWith("#") && pending >= 0) {
                    String abs;
                    try { abs = new URL(new URL(playUrl), line).toString(); } catch (Exception e) { abs = line; }
                    durs.add((long) (pending * 1000));
                    us.add(abs);
                    pending = -1;
                }
            }
            if (us.isEmpty()) return;
            HlsInfo info = new HlsInfo();
            int n = us.size();
            info.startMs = new long[n];
            info.durMs = new long[n];
            info.uris = us.toArray(new String[0]);
            long t = 0;
            for (int k = 0; k < n; k++) { info.startMs[k] = t; info.durMs[k] = durs.get(k); t += durs.get(k); }
            info.totalMs = t;
            if (t > 0) hlsInfo.put(playUrl, info);
        }
    }

    int liveIndex(HlsInfo info) {
        long t = System.currentTimeMillis() % info.totalMs;
        int lo = 0, hi = info.startMs.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (info.startMs[mid] <= t) lo = mid; else hi = mid - 1;
        }
        return lo;
    }

    // Start of the live piece (+0.1 s): the TV only needs that one piece from its beginning
    long liveStart(HlsInfo info) {
        int k = liveIndex(info);
        return k == 0 ? 0 : info.startMs[k] + 100;
    }

    // Download the live piece of the channels above and below in advance (one piece each)
    void prefetchNeighbors(int cur) {
        int n = urls.size();
        if (n < 2 || hlsCacheFactory == null) return;
        for (int d : new int[]{1, -1}) {
            String u = urls.get(((cur + d) % n + n) % n);
            if (!isOwnHls(u)) continue;
            String pu = cleanUrl(u);
            HlsInfo info = hlsInfo.get(pu);
            if (info == null) { loadHlsInfo(pu); continue; }
            int k = liveIndex(info);
            prefetchUrl(pu);
            prefetchUrl(info.uris[k]);
        }
    }

    void prefetchUrl(String u) {
        if (u == null || hlsCacheFactory == null || !prefetched.add(u)) return;
        new Thread(() -> {
            try {
                CacheWriter w = new CacheWriter(hlsCacheFactory.createDataSource(),
                        new DataSpec(Uri.parse(u)), null, null);
                w.cache();
            } catch (Throwable e) {
                prefetched.remove(u);
            }
        }).start();
    }

    // ---------- News ticker ----------

    float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    void setupTicker() {
        ViewGroup root = (ViewGroup) playerView.getParent();
        tickerBar = new FrameLayout(this);
        tickerBar.setBackgroundColor(Color.parseColor("#CC0E1A2B"));
        tickerBar.setClipChildren(true);
        tickerText = new TickerView(this, dp(20 * getResources().getConfiguration().fontScale), dp(6), dp(110));
        tickerBar.addView(tickerText, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        // Placed just above the video, below the channel list and other screens
        root.addView(tickerBar, root.indexOfChild(playerView) + 1, lp);

        channelLogo = new ImageView(this);
        channelLogo.setAdjustViewBounds(true);
        channelLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        channelLogo.setAlpha(0.9f);
        // softly rounded corners (not a full circle), so square pictures look nicer
        if (Build.VERSION.SDK_INT >= 21) {
            channelLogo.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Math.min(v.getWidth(), v.getHeight()) * 0.22f);
                }
            });
            channelLogo.setClipToOutline(true);
        }
        Bitmap saved = BitmapFactory.decodeFile(new File(getFilesDir(), "logo.png").getPath());
        defaultLogo = saved;
        showDefaultLogo();
        // Logo only, in the top-right corner (same as the first version)
        logoBox = new android.widget.LinearLayout(this);
        int size = (int) Math.min(getResources().getDisplayMetrics().heightPixels * 0.14f, dp(110));
        logoBox.addView(channelLogo, new android.widget.LinearLayout.LayoutParams(size, size));
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        llp.setMargins((int) dp(24), (int) dp(20), 0, 0);   // top-left corner
        // soft rounded badge behind the logo (not a full circle)
        android.graphics.drawable.GradientDrawable badge = new android.graphics.drawable.GradientDrawable();
        badge.setColor(Color.parseColor("#55000000"));
        badge.setCornerRadius(dp(18));
        logoBox.setBackground(badge);
        int bp = (int) dp(6);
        logoBox.setPadding(bp, bp, bp, bp);

        // Channel name written in the top-right corner (bold black) instead of a logo,
        // for all your own channels except channel 1
        nameTag = new TextView(this);
        nameTag.setTextColor(Color.WHITE);
        nameTag.setTypeface(Typeface.DEFAULT_BOLD);
        nameTag.setSingleLine(true);
        nameTag.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                Math.min(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels) * 0.05f);
        // intense black badge with rounded corners behind the name
        android.graphics.drawable.GradientDrawable nameBg = new android.graphics.drawable.GradientDrawable();
        nameBg.setColor(Color.parseColor("#EB000000"));
        nameBg.setCornerRadius(dp(10));
        nameTag.setBackground(nameBg);
        nameTag.setPadding((int) dp(12), (int) dp(4), (int) dp(12), (int) dp(4));
        nameTag.setIncludeFontPadding(false);
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        nlp.setMargins(0, (int) dp(20), (int) dp(28), 0);
        root.addView(nameTag, root.indexOfChild(tickerBar) + 1, nlp);
        nameTag.setVisibility(View.GONE);
        root.addView(logoBox, root.indexOfChild(tickerBar) + 1, llp);
        logoBox.setVisibility(View.GONE);
        tickerBar.setVisibility(View.GONE);
    }

    // If you upload logo.png to GitHub, the app uses it instead of the built-in logo
    // ---- Corner logo: each own channel can have its own logo (tvg-logo in the playlist) ----
    Bitmap defaultLogo;
    final java.util.Map<String, Bitmap> cornerLogos = new java.util.HashMap<>();
    final java.util.Set<String> cornerLoading = new java.util.HashSet<>();

    void showDefaultLogo() {
        if (defaultLogo != null) setCornerImage(defaultLogo);
        else setCornerImage(BitmapFactory.decodeResource(getResources(), R.drawable.channel_logo));
    }

    // Logo with softly rounded corners (not a full circle)
    void setCornerImage(Bitmap b) {
        if (b == null) return;
        try {
            androidx.core.graphics.drawable.RoundedBitmapDrawable rd =
                    androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(getResources(), b);
            rd.setCornerRadius(Math.min(b.getWidth(), b.getHeight()) * 0.22f);
            rd.setAntiAlias(true);
            channelLogo.setImageDrawable(rd);
        } catch (Throwable t) {
            channelLogo.setImageBitmap(b);
        }
    }

    TextView nameTag;

    void refreshCornerLogo() {
        if (channelLogo == null) return;
        String lu = (current >= 0 && current < logos.size()) ? logos.get(current) : null;
        if (lu == null || lu.isEmpty()) { showDefaultLogo(); return; }
        Bitmap b = cornerLogos.get(lu);
        if (b != null) { setCornerImage(b); return; }
        showDefaultLogo();
        if (!cornerLoading.add(lu)) return;
        final String url = lu;
        new Thread(() -> {
            Bitmap got = null;
            File f = new File(new File(getCacheDir(), "corner"), Integer.toHexString(url.hashCode()) + ".png");
            try {
                if (f.exists()) got = BitmapFactory.decodeFile(f.getPath());
                if (got == null) {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setInstanceFollowRedirects(true);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10)");
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(15000);
                    Bitmap src;
                    try (InputStream in = c.getInputStream()) { src = BitmapFactory.decodeStream(in); }
                    if (src != null) {
                        int max = 320;
                        float sc = Math.min(1f, Math.min((float) max / src.getWidth(), (float) max / src.getHeight()));
                        got = sc < 1f ? Bitmap.createScaledBitmap(src, Math.round(src.getWidth() * sc),
                                Math.round(src.getHeight() * sc), true) : src;
                        f.getParentFile().mkdirs();
                        try (FileOutputStream out = new FileOutputStream(f)) { got.compress(Bitmap.CompressFormat.PNG, 100, out); }
                    }
                }
            } catch (Throwable ignored) { }
            final Bitmap done = got;
            runOnUiThread(() -> {
                cornerLoading.remove(url);
                if (done == null) return;
                cornerLogos.put(url, done);
                String nowUrl = (current >= 0 && current < logos.size()) ? logos.get(current) : null;
                if (url.equals(nowUrl)) setCornerImage(done);
            });
        }).start();
    }

    void fetchLogo() {
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                File saved = new File(getFilesDir(), "logo.png");
                c = (HttpURLConnection) new URL(LOGO_URL).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                String etag = prefs.getString("logoEtag", null);
                if (etag != null && saved.exists()) c.setRequestProperty("If-None-Match", etag);
                int code = c.getResponseCode();
                if (code == 304 || code != 200) return;     // same logo as before: nothing to save
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                try (java.io.InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                }
                byte[] data = bo.toByteArray();
                Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length);
                if (bmp == null) return;
                try (FileOutputStream out = new FileOutputStream(saved)) { out.write(data); }
                String newTag = c.getHeaderField("ETag");
                if (newTag != null) prefs.edit().putString("logoEtag", newTag).apply();
                runOnUiThread(() -> { defaultLogo = bmp; refreshCornerLogo(); });
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    void fetchTicker() {
        new Thread(() -> {
            String t = download(TICKER_URL + "?t=" + System.currentTimeMillis());
            if (t == null) return; // no internet or no file: keep what we have
            String msg = t.replace('\n', ' ').replace('\r', ' ').trim();
            if (msg.contains("<")) msg = "";
            final String m = msg;
            runOnUiThread(() -> {
                if (!m.equals(tickerMsg)) {
                    tickerMsg = m;
                    tickerText.setText(m);
                }
                updateTicker();
            });
        }).start();
    }

    // ---- Kshtukal TV: shows its own logo in a rounded square in the top-left corner ----
    boolean kelgaStyleOn = false;
    android.graphics.drawable.GradientDrawable kelgaRing;

    boolean isKelgaChannel() {
        if (current < 0 || current >= urls.size()) return false;
        int mi = mUrls.indexOf(urls.get(current));
        String nm = (mi >= 0 && mi < mNames.size()) ? mNames.get(mi) : names.get(current);
        return nm != null && nm.toLowerCase().contains("kshtukal");
    }

    // Which corner logo (rounded square, same style as Kshtukal) belongs to the channel that is playing; 0 = none
    int ownLogoRes() {
        if (current < 0 || current >= urls.size()) return 0;
        int mi = mUrls.indexOf(urls.get(current));
        String nm = (mi >= 0 && mi < mNames.size()) ? mNames.get(mi) : names.get(current);
        if (nm == null) return 0;
        String l = nm.toLowerCase();
        if (l.contains("kshtukal")) return R.drawable.kelga_logo;
        if (l.contains("quran")) return R.drawable.logo_quran;
        if (l.contains("animals")) return R.drawable.logo_animals;
        if (l.contains("nasa")) return R.drawable.logo_nasa;
        if (l.contains("factory")) return R.drawable.logo_factory;
        if (l.contains("sport")) return R.drawable.logo_sport;
        return 0;
    }

    // Puts the Kshtukal rounded-square logo exactly over the video's top-left corner so the logo that is
    // baked into the video (T98) is fully hidden behind it.
    void positionKelga() {
        if (logoBox == null || playerView == null || player == null) return;
        int pw = playerView.getWidth(), ph = playerView.getHeight();
        if (pw <= 0 || ph <= 0) return;
        float vw = pw, vh = ph, ox = 0, oy = 0;
        androidx.media3.common.VideoSize vs = player.getVideoSize();
        if (vs != null && vs.width > 0 && vs.height > 0) {
            float ar = vs.width * vs.pixelWidthHeightRatio / vs.height;
            if (pw / (float) ph > ar) { vw = ph * ar; ox = (pw - vw) / 2f; }
            else { vh = pw / ar; oy = (ph - vh) / 2f; }
        }
        int size = Math.round(vh * 0.135f);                // smaller logo (still over the old one)
        if (kelgaRing != null) kelgaRing.setCornerRadius(size * 0.22f);
        if (Build.VERSION.SDK_INT >= 21) channelLogo.invalidateOutline();
        int lx = Math.round(ox + vh * 0.029f);   // gap from the left edge (equal to top)
        int ty = Math.round(oy + vh * 0.018f);   // gap from the top edge
        android.view.ViewGroup.LayoutParams cp = channelLogo.getLayoutParams();
        if (cp != null) { cp.width = size; cp.height = size; channelLogo.setLayoutParams(cp); }
        android.view.ViewGroup.LayoutParams lp0 = logoBox.getLayoutParams();
        if (lp0 instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) lp0;
            lp.setMargins(lx, ty, 0, 0);
            logoBox.setLayoutParams(lp);
        }
    }

    int kelgaResId = 0;

    void applyKelgaStyle(boolean on, int res) {
        if (logoBox == null || channelLogo == null) return;
        if (on && kelgaStyleOn && res != kelgaResId) {      // another channel with its own logo
            kelgaResId = res;
            channelLogo.setImageBitmap(BitmapFactory.decodeResource(getResources(), res));
        }
        if (on == kelgaStyleOn) { if (on) positionKelga(); return; }
        kelgaStyleOn = on;
        if (on) kelgaResId = res;
        int bp = (int) dp(6);
        if (on) {
            if (Build.VERSION.SDK_INT >= 21) {
                channelLogo.setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override public void getOutline(View v, android.graphics.Outline o) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Math.min(v.getWidth(), v.getHeight()) * 0.2f);
                    }
                });
                channelLogo.setClipToOutline(true);
                channelLogo.invalidateOutline();
            }
            Bitmap b = BitmapFactory.decodeResource(getResources(), kelgaResId);
            channelLogo.setImageBitmap(b);
            channelLogo.setAlpha(1f);
            android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
            ring.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            ring.setColor(Color.BLACK);
            ring.setStroke((int) dp(2), Color.WHITE);
            ring.setCornerRadius(dp(18));
            kelgaRing = ring;
            logoBox.setBackground(ring);
            logoBox.setPadding(bp / 2, bp / 2, bp / 2, bp / 2);
            positionKelga();
        } else {
            if (Build.VERSION.SDK_INT >= 21) {
                channelLogo.setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override public void getOutline(View v, android.graphics.Outline o) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Math.min(v.getWidth(), v.getHeight()) * 0.22f);
                    }
                });
                channelLogo.setClipToOutline(true);
                channelLogo.invalidateOutline();
            }
            channelLogo.setAlpha(0.9f);
            int osz = (int) Math.min(getResources().getDisplayMetrics().heightPixels * 0.14f, dp(110));
            android.view.ViewGroup.LayoutParams cp2 = channelLogo.getLayoutParams();
            if (cp2 != null) { cp2.width = osz; cp2.height = osz; channelLogo.setLayoutParams(cp2); }
            android.view.ViewGroup.LayoutParams lq = logoBox.getLayoutParams();
            if (lq instanceof FrameLayout.LayoutParams) {
                ((FrameLayout.LayoutParams) lq).setMargins((int) dp(24), (int) dp(20), 0, 0);
                logoBox.setLayoutParams(lq);
            }
            android.graphics.drawable.GradientDrawable badge = new android.graphics.drawable.GradientDrawable();
            badge.setColor(Color.parseColor("#55000000"));
            badge.setCornerRadius(dp(18));
            logoBox.setBackground(badge);
            logoBox.setPadding(bp, bp, bp, bp);
            refreshCornerLogo();
        }
    }

    void updateTicker() {
        if (tickerBar == null) return;
        boolean own = current >= 0 && current < urls.size() && isLoopChannel(urls.get(current));
        // Logo and moving text appear only after the video has started, so they never slow down loading
        boolean playing = player != null && player.getPlaybackState() == Player.STATE_READY;
        boolean showLogo = own && playing && !blockedNow;
        // Channel 1 (shop ad) shows no logo; Kshtukal shows its logo; the other own channels show their name
        int logoRes = showLogo ? ownLogoRes() : 0;
        boolean kelgaHere = logoRes != 0;
        boolean logoHere = showLogo && kelgaHere;
        boolean nameHere = showLogo && current != 0 && !kelgaHere;
        if (logoBox != null) logoBox.setVisibility(logoHere ? View.VISIBLE : View.GONE);
        applyKelgaStyle(kelgaHere, logoRes);
        // tune() hides the corner logo (alpha 0) and nothing brought it back: show it again once no
        // channel name / number is on screen
        if (logoBox != null && logoHere && zapIdx < 0 && numBuf.isEmpty()
                && osd.getVisibility() != View.VISIBLE) logoBox.setAlpha(1f);
        if (logoHere && !kelgaHere) refreshCornerLogo();
        if (nameTag != null) {
            if (nameHere) {
                // the name from your playlist (not a customer's renamed one)
                int mi = mUrls.indexOf(urls.get(current));
                String nm = (mi >= 0 ? mNames.get(mi) : names.get(current)).trim();
                // the word "TV" at the end is written in gold, the rest in white
                android.text.SpannableString sp = new android.text.SpannableString(nm);
                if (nm.toUpperCase().endsWith(" TV")) {
                    sp.setSpan(new android.text.style.ForegroundColorSpan(Color.parseColor("#F2B33D")),
                            nm.length() - 2, nm.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                nameTag.setText(sp);
            }
            nameTag.setVisibility(nameHere ? View.VISIBLE : View.GONE);
        }
        // Channel 1 (your shop ad) never shows the moving text; all your other own channels do
        boolean show = showLogo && !tickerMsg.isEmpty() && current != 0 && !noTicker(urls.get(current));
        tickerBar.setVisibility(show ? View.VISIBLE : View.GONE);
        tickerText.setRunning(show);
    }

    // Adds the built-in sound decoder (FFmpeg) first, then the normal sound and picture players
    static class SoundDecoderRenderersFactory extends DefaultRenderersFactory {
        SoundDecoderRenderersFactory(android.content.Context c) { super(c); }

        @Override
        protected void buildAudioRenderers(android.content.Context context, int extensionRendererMode,
                androidx.media3.exoplayer.mediacodec.MediaCodecSelector mediaCodecSelector,
                boolean enableDecoderFallback, androidx.media3.exoplayer.audio.AudioSink audioSink,
                android.os.Handler eventHandler,
                androidx.media3.exoplayer.audio.AudioRendererEventListener eventListener,
                java.util.ArrayList<androidx.media3.exoplayer.Renderer> out) {
            try {
                out.add(new androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer(eventHandler, eventListener, audioSink));
            } catch (Throwable ignored) { }
            super.buildAudioRenderers(context, EXTENSION_RENDERER_MODE_OFF, mediaCodecSelector,
                    enableDecoderFallback, audioSink, eventHandler, eventListener, out);
        }
    }

    // Light-weight moving text: draws only the text, no big animated view
    static class TickerView extends View {
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final float pad, speed;
        String text = "";
        float textW, x;
        boolean rtl, running, needReset = true;
        long last;

        TickerView(android.content.Context c, float textPx, float pad, float speedPxPerSec) {
            super(c);
            this.pad = pad;
            this.speed = speedPxPerSec;
            p.setColor(Color.WHITE);
            p.setTextSize(textPx);
            p.setTypeface(Typeface.DEFAULT_BOLD);
        }

        void setText(String t) {
            text = t == null ? "" : t;
            textW = p.measureText(text);
            // Kurdish/Arabic text moves left-to-right, English text moves right-to-left
            rtl = text.matches(".*[\\u0600-\\u06FF\\u0750-\\u077F\\uFB50-\\uFEFF].*");
            needReset = true;
            invalidate();
        }

        // Its own steady timer keeps the text moving, even if the TV box is busy for a moment
        final Runnable tick = new Runnable() {
            @Override public void run() {
                if (!running) return;
                invalidate();
                postOnAnimation(this);
            }
        };

        void setRunning(boolean r) {
            running = r;
            removeCallbacks(tick);
            if (r) post(tick);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (running) { removeCallbacks(tick); post(tick); }
        }

        @Override
        protected void onWindowVisibilityChanged(int v) {
            super.onWindowVisibilityChanged(v);
            if (v == VISIBLE && running) { removeCallbacks(tick); last = 0; post(tick); }
        }

        @Override
        protected void onVisibilityChanged(View changed, int v) {
            super.onVisibilityChanged(changed, v);
            if (v == VISIBLE && running) { removeCallbacks(tick); last = 0; post(tick); }
        }

        @Override
        protected void onMeasure(int w, int h) {
            android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
            int height = (int) Math.ceil(fm.descent - fm.ascent + pad * 2);
            setMeasuredDimension(MeasureSpec.getSize(w), height);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            needReset = true;
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            if (text.isEmpty() || getWidth() == 0) return;
            if (needReset) {
                x = rtl ? -textW : getWidth();
                needReset = false;
                last = 0;
            }
            long now = android.os.SystemClock.uptimeMillis();
            if (running && last != 0) {
                long dt = Math.min(now - last, 100); // after a short freeze, continue smoothly instead of jumping
                float dx = speed * dt / 1000f;
                x += rtl ? dx : -dx;
                if (!rtl && x < -textW) x = getWidth();
                if (rtl && x > getWidth()) x = -textW;
            }
            last = now;
            android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
            float y = getHeight() / 2f - (fm.ascent + fm.descent) / 2f;
            c.drawText(text, x, y, p);
        }
    }


    String finalKey(String url) {
        return "fin_" + url.hashCode();
    }

    // Archive.org links first jump (redirect) to the real server. Find that server once
    // and save it, so next time the video opens without the extra jump.
    void resolveArchive(String url) {
        new Thread(() -> {
            try {
                String u = url;
                for (int hop = 0; hop < 6; hop++) {
                    HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
                    c.setInstanceFollowRedirects(false);
                    c.setRequestMethod("HEAD");
                    c.setRequestProperty("User-Agent", USER_AGENT);
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(15000);
                    int code = c.getResponseCode();
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (code >= 300 && code < 400 && loc != null) {
                        u = new URL(new URL(u), loc).toString();
                        continue;
                    }
                    if (code >= 200 && code < 300 && !u.equals(url)) {
                        prefs.edit().putString(finalKey(url), u).apply();
                    }
                    return;
                }
            } catch (Exception ignored) {
            }
        }).start();
    }

    // Videos hosted on Archive.org play like a live channel (continue + loop)
    // Channels without the moving text: your shop ad channel, or any link ending with #noticker
    boolean noTicker(String url) {
        if (url == null) return false;
        return url.contains("#noticker") || url.contains("VID_20260919_031449_288");
    }

    // The live moment, moved to just after the start of the 30-second video piece it falls in.
    // The TV then only downloads a few seconds of that piece before playing, so it opens fast.
    long livePos(long dur) {
        long t = System.currentTimeMillis() % dur;
        long a = (t / 30000L) * 30000L + 6000L;
        return a < dur ? a : t;
    }

    String durKey(String url) {
        return "dur_" + url.hashCode();
    }

    boolean isLoopChannel(String url) {
        if (url == null) return false;
        String u = url.toLowerCase();
        // Your own channels: videos on Archive.org, or fixed videos in your GitHub "videos" release
        return u.contains("archive.org") || u.contains("/releases/download/videos/");
    }

    // ---------- Test info: press Menu while watching to switch it on or off ----------
    boolean diagOn = false;
    TextView diagView;
    long dTuneAt, dBytes, dRxLast = -1, dRxAt;
    int dStarted, dDone, dLoadErrs, dSilent, dKbps;
    // black-flash counters (test screen)
    int dDecInits, dDecReleases, dFmtChanges, dSizeChanges, dJumps, dBufEvents, dVidOff, dFirstFrames;
    long dDropped;
    String dSizes = "-", dJumpWhy = "-", dFrameTimes = "-";
    final java.util.ArrayList<Long> dFrameLog = new java.util.ArrayList<>();
    String dLastUri = "-", dLoadErr = "-", dVideo = "-", dAudio = "-", dVDec = "-", dADec = "-",
            dCodecErr = "-", dPlayerErr = "-";
    boolean dFirstFrame;
    long dFrameAt;
    int dWebPages;
    String dWebInfo = null;   // test screen: what the last web page search found

    long dSec() {
        return (android.os.SystemClock.elapsedRealtime() - dTuneAt) / 1000;
    }

    void diagReset() {
        dTuneAt = android.os.SystemClock.elapsedRealtime();
        dStarted = dDone = dLoadErrs = dSilent = 0;
        dDecInits = dDecReleases = dFmtChanges = dSizeChanges = dJumps = dBufEvents = dVidOff = dFirstFrames = 0;
        dDropped = 0; dSizes = dJumpWhy = dFrameTimes = "-"; dFrameLog.clear();
        dBytes = 0;
        dLastUri = dLoadErr = dVideo = dAudio = dVDec = dADec = dCodecErr = dPlayerErr = "-";
        dFirstFrame = false;
    }

    final Runnable diagTick = new Runnable() {
        @Override public void run() {
            if (!diagOn || diagView == null) return;
            try { sigPingNow(); diagView.setText(diagText()); } catch (Throwable ignored) { }
            h.postDelayed(this, 1000);
        }
    };

    void toggleDiag() {
        diagOn = !diagOn;
        if (diagView == null) {
            diagView = new TextView(this);
            diagView.setTextColor(Color.WHITE);
            diagView.setBackgroundColor(Color.parseColor("#E6000000"));
            diagView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            diagView.setPadding(16, 12, 16, 12);
            ViewGroup root = (ViewGroup) playerView.getParent();
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
            root.addView(diagView, lp);
        }
        diagView.setVisibility(diagOn ? View.VISIBLE : View.GONE);
        h.removeCallbacks(diagTick);
        if (diagOn) h.post(diagTick);
    }

    // ---------- Stream link only (hidden code 5339) ----------
    boolean linkOn = false;
    TextView linkView;

    final Runnable linkTick = new Runnable() {
        @Override public void run() {
            if (!linkOn || linkView == null) return;
            try { linkView.setText(linkText()); } catch (Throwable ignored) { }
            h.postDelayed(this, 1000);
        }
    };

    // Number keyboard for touch screens: only the right code shows the stream link. A wrong code closes it silently.
    void askLinkCode() {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        et.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(4) });
        et.setGravity(Gravity.CENTER);
        final android.app.AlertDialog d = new android.app.AlertDialog.Builder(this).setView(et).create();
        et.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence t, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence t, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable e) {
                if (e.length() == 4) {
                    String code = e.toString();
                    d.dismiss();
                    if (code.equals("5339")) toggleLink();
                    else if (code.equals("1990")) toggleDiag();
                }
            }
        });
        if (d.getWindow() != null)
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        d.show();
    }

    void toggleLink() {
        linkOn = !linkOn;
        if (linkView == null) {
            linkView = new TextView(this);
            linkView.setTextColor(Color.WHITE);
            linkView.setBackgroundColor(Color.parseColor("#E6000000"));
            linkView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            linkView.setPadding(24, 16, 24, 16);
            ViewGroup root = (ViewGroup) playerView.getParent();
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
            root.addView(linkView, lp);
            linkView.setOnClickListener(v -> {
                try {
                    String t = linkCopyText();
                    if (t.isEmpty()) return;
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("stream", t));
                    android.widget.Toast.makeText(this, "Copied", android.widget.Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) { }
            });
            linkView.setOnLongClickListener(v -> { toggleLink(); return true; });
            linkView.setFocusable(false);
        }
        linkView.setVisibility(linkOn ? View.VISIBLE : View.GONE);
        h.removeCallbacks(linkTick);
        if (linkOn) h.post(linkTick);
    }

    void wrapInto(StringBuilder b, String label, String v) {
        if (v == null || v.isEmpty()) return;
        b.append(label).append("\n");
        for (int k = 0; k < v.length(); k += 60) b.append(v, k, Math.min(v.length(), k + 60)).append("\n");
    }

    String linkText() {
        String body = linkBody();
        if (getPackageManager().hasSystemFeature("android.hardware.touchscreen"))
            body += "\n(tap = copy for the playlist, press and hold = hide)";
        return body;
    }

    // Builds the exact playlist-ready block for the channel currently playing: any technical
    // lines it needs (#EXTVLCOPT:http-referrer=..., http-origin=..., http-user-agent=...),
    // each on its own line, followed by the actual stream address — the same format used in
    // the playlist file itself. Returns null if there's no saved stream address yet.
    String streamBlock() {
        if (current < 0 || current >= urls.size()) return null;
        String u = urls.get(current);
        if (!u.contains("#web")) {
            // Normal channel, already added with a direct link: just the plain address,
            // no technical lines (those are only needed for a freshly-resolved web channel).
            return cleanUrl(u);
        }
        String[] sf = webFound.get(pageOf(u));
        if (sf == null || sf[0] == null) return null;
        StringBuilder b = new StringBuilder();
        try {
            JSONObject sh = new JSONObject(sf.length > 2 ? sf[2] : "{}");
            String r = sh.optString("Referer", "");
            String o = sh.optString("Origin", "");
            String ua = sh.optString("User-Agent", "");
            if (!r.isEmpty()) b.append("#EXTVLCOPT:http-referrer=").append(r).append("\n");
            if (!o.isEmpty()) b.append("#EXTVLCOPT:http-origin=").append(o).append("\n");
            if (!ua.isEmpty()) b.append("#EXTVLCOPT:http-user-agent=").append(ua).append("\n");
        } catch (Throwable ignored) { }
        b.append(sf[0]);
        return b.toString();
    }

    // What a tap copies: the lines to paste into the playlist (technical lines + stream address)
    String linkCopyText() {
        String block = streamBlock();
        return block == null ? "" : block;
    }

    // Only what is needed to copy the channel into the playlist: the technical lines and the
    // stream address, in the same format as the playlist file itself.
    String linkBody() {
        StringBuilder b = new StringBuilder();
        if (current < 0 || current >= urls.size()) return "No channel";
        String name = current < names.size() ? names.get(current) : "-";
        b.append(current + 1).append("  ").append(name).append("\n\n");
        String block = streamBlock();
        if (block == null) {
            String u = urls.get(current);
            if (u.contains("#web")) b.append("No saved stream address yet.\nweb page: ").append(pageOf(u)).append("\n");
            else b.append("No stream address.\n");
            return b.toString();
        }
        for (String line : block.split("\n")) {
            for (int k = 0; k < line.length(); k += 60) b.append(line, k, Math.min(line.length(), k + 60)).append("\n");
        }
        return b.toString();
    }

    String dCut(String x, int n) {
        if (x == null) return "-";
        return x.length() > n ? "…" + x.substring(x.length() - n) : x;
    }

    String diagText() {
        String[] st = {"?", "IDLE (stopped)", "BUFFERING (loading)", "READY (playing)", "ENDED"};
        int ps = player == null ? 0 : player.getPlaybackState();
        long now = android.os.SystemClock.elapsedRealtime();
        long rx = android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid());
        if (dRxLast >= 0 && now > dRxAt) dKbps = (int) ((rx - dRxLast) * 8 / Math.max(1, now - dRxAt));
        dRxLast = rx;
        dRxAt = now;
        long frames = -1;
        try {
            androidx.media3.exoplayer.DecoderCounters dc = player.getVideoDecoderCounters();
            if (dc != null) { dc.ensureUpdated(); frames = dc.renderedOutputBufferCount; }
        } catch (Throwable ignored) { }
        String name = (current >= 0 && current < names.size()) ? names.get(current) : "-";
        String url = (current >= 0 && current < urls.size()) ? urls.get(current) : "-";
        StringBuilder b = new StringBuilder();
        b.append("TEST INFO  (send a photo of this to Mohammed Jabbar showroom 0750 343 4302; type 1990 to hide)\n");
        b.append("app v").append(myVersion()).append("  |  ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                .append("  |  Android ").append(Build.VERSION.RELEASE).append("  |  clock ")
                .append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(new java.util.Date())).append("\n");
        b.append("channel ").append(current + 1).append("  ").append(name).append("\n");
        b.append("state: ").append(st[Math.max(0, Math.min(4, ps))]).append("  |  ")
                .append((now - dTuneAt) / 1000).append(" s since opened  |  quiet restarts: ").append(dSilent).append("\n");
        if (player != null) {
            b.append("position ").append(player.getCurrentPosition()).append(" ms  |  ready ahead ")
                    .append(player.getTotalBufferedDuration()).append(" ms  |  live: ").append(player.isCurrentMediaItemLive()).append("\n");
        }
        b.append("internet now: ").append(dKbps).append(" kbit/s  |  downloads started ").append(dStarted)
                .append(", finished ").append(dDone).append(", failed ").append(dLoadErrs).append("  |  ").append(dBytes / 1024).append(" KB\n");
        b.append("ping (answer time): ").append(sigPing() < 0 ? "-" : sigPing() + " ms").append("  |  speed compared with need: ")
                .append(sigRatio < 0 ? "-" : String.format(java.util.Locale.US, "%.1f times", sigRatio))
                .append("  |  freezes counted: ").append(sigStalls.size()).append("\n");
        b.append("last download: ").append(dLoadErr == null || dLoadErr.equals("-") ? "ok" : "failed").append("\n");
        b.append("download error: ").append(dCut(dLoadErr, 110)).append("\n");
        b.append("video: ").append(dVideo).append("\n");
        b.append("video decoder: ").append(dVDec).append("  |  first picture: ")
                .append(dFirstFrame ? "yes at " + dFrameAt + " s" : "no").append("  |  pictures shown: ").append(frames).append("\n");
        b.append("BLACK-FLASH CHECK:  picture came back ").append(dFirstFrames).append(" times (1 is normal)  |  decoder started ")
                .append(dDecInits).append(", released ").append(dDecReleases).append("  |  video format changes ").append(dFmtChanges)
                .append("  |  sizes seen: ").append(dSizes).append("\n");
        b.append("   dropped pictures ").append(dDropped).append("  |  loading pauses ").append(dBufEvents)
                .append("  |  video switched off ").append(dVidOff).append(" times  |  position jumps ").append(dJumps)
                .append(" (last: ").append(dJumpWhy).append(")  |  picture-back times (s): ").append(dFrameLog).append("\n");
        b.append("audio: ").append(dAudio).append("  |  decoder: ").append(dADec).append("\n");
        b.append("decoder error: ").append(dCut(dCodecErr, 110)).append("\n");
        b.append("player error: ").append(dCut(dPlayerErr, 110)).append("\n");
        try {
            StringBuilder tr = new StringBuilder();
            for (androidx.media3.common.Tracks.Group g : player.getCurrentTracks().getGroups()) {
                tr.append(g.getType() == C.TRACK_TYPE_VIDEO ? "video" : g.getType() == C.TRACK_TYPE_AUDIO ? "audio" : "other")
                        .append(":").append(g.getTrackFormat(0).sampleMimeType)
                        .append(g.isSelected() ? " used" : " not-used").append(g.isSupported() ? "" : " NOT-SUPPORTED").append("; ");
            }
            b.append("tracks: ").append(tr.length() == 0 ? "none yet" : tr.toString()).append("\n");
        } catch (Throwable ignored) { }
        try {
            View sv = playerView.getVideoSurfaceView();
            boolean ok = sv instanceof android.view.SurfaceView
                    && ((android.view.SurfaceView) sv).getHolder().getSurface().isValid();
            b.append("screen surface: ").append(ok ? "ok" : "MISSING").append("  |  web pages opened since app start: ")
                    .append(dWebPages).append("\n");
        } catch (Throwable ignored) { }
        try {
            Thread pt = player.getPlaybackLooper().getThread();
            StackTraceElement[] stt = pt.getStackTrace();
            b.append("player thread: ").append(pt.getState());
            for (int k = 0; k < stt.length && k < 7; k++) {
                String cn = stt[k].getClassName();
                b.append("\n   ").append(cn.substring(cn.lastIndexOf('.') + 1)).append(".").append(stt[k].getMethodName())
                        .append(":").append(stt[k].getLineNumber());
            }
        } catch (Throwable ignored) { }
        try {
            if (current >= 0 && current < urls.size() && urls.get(current).contains("#web")) {
                WebGrab wg = playGrab;
                if (wg != null) b.append(wg.info("still searching"));
                else if (dWebInfo != null) b.append(dWebInfo);
                else b.append("web page: no search has run yet\n");
            }
        } catch (Throwable ignored) { }
        return b.toString();
    }

    // ---------- Signal bar (like a satellite receiver) ----------
    // Top line (gold)  "Strength": the device is connected to the internet.
    // Bottom line (green) "Quality": how well this channel is really playing (0 = no picture,
    // high = smooth, lower when it stops to load).

    static class BarView extends View {
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final android.graphics.RectF r = new android.graphics.RectF();
        float value; int color = Color.GREEN;
        BarView(android.content.Context c) { super(c); }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), hh = getHeight(), rad = hh / 2f;
            p.setColor(Color.parseColor("#3A3A3A"));
            r.set(0, 0, w, hh); c.drawRoundRect(r, rad, rad, p);
            float f = Math.max(0f, Math.min(1f, value / 100f)) * w;
            if (f > 1f) {
                c.save(); c.clipRect(0, 0, f, hh);
                p.setColor(color); r.set(0, 0, w, hh); c.drawRoundRect(r, rad, rad, p);
                c.restore();
            }
        }
    }

    // A tall rounded pill that fills from the bottom to show the current volume, with a
    // speaker glyph at the top and the percentage printed inside the fill.
    static class VolumePillView extends View {
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final android.graphics.RectF r = new android.graphics.RectF();
        final android.graphics.Path speaker = new android.graphics.Path();
        float frac; int pct;
        VolumePillView(android.content.Context c) { super(c); }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), hh = getHeight(), rad = w / 2f;
            r.set(0, 0, w, hh);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(Color.parseColor("#552D6FE0"));
            c.drawRoundRect(r, rad, rad, p);
            float fillH = Math.max(0f, Math.min(1f, frac)) * hh;
            if (fillH > 1f) {
                c.save(); c.clipRect(0, hh - fillH, w, hh);
                android.graphics.LinearGradient grad = new android.graphics.LinearGradient(
                        0, hh - fillH, 0, hh,
                        Color.parseColor("#7FB8FF"), Color.parseColor("#2D6FE0"),
                        android.graphics.Shader.TileMode.CLAMP);
                p.setShader(grad);
                c.drawRoundRect(r, rad, rad, p);
                p.setShader(null);
                c.restore();
            }
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(dp(3f));
            p.setColor(Color.parseColor("#2D6FE0"));
            c.drawRoundRect(r, rad, rad, p);
            // speaker glyph near the top
            float cx = w / 2f, cy = dp(26f);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(Color.WHITE);
            speaker.reset();
            speaker.moveTo(cx - dp(10f), cy - dp(6f));
            speaker.lineTo(cx - dp(4f), cy - dp(6f));
            speaker.lineTo(cx + dp(4f), cy - dp(13f));
            speaker.lineTo(cx + dp(4f), cy + dp(13f));
            speaker.lineTo(cx - dp(4f), cy + dp(6f));
            speaker.lineTo(cx - dp(10f), cy + dp(6f));
            speaker.close();
            c.drawPath(speaker, p);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(dp(2f));
            c.drawArc(cx + dp(6f), cy - dp(9f), cx + dp(16f), cy + dp(9f), -55, 110, false, p);
            // percentage number
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
            p.setTextSize(dp(18f));
            p.setTypeface(Typeface.DEFAULT_BOLD);
            float textY = hh - fillH - dp(10f);
            if (textY < dp(50f)) textY = Math.min(hh - dp(12f), dp(50f));
            c.drawText(String.valueOf(pct), cx, textY, p);
        }
        float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    }

    FrameLayout volumeBox;
    VolumePillView volumePill;
    final Runnable hideVolume = () -> { if (volumeBox != null) volumeBox.setVisibility(View.GONE); };

    void buildVolumeBox() {
        if (volumeBox != null || playerView == null) return;
        ViewGroup root = (ViewGroup) playerView.getParent();
        volumeBox = new FrameLayout(this);
        volumePill = new VolumePillView(this);
        volumeBox.addView(volumePill, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                (int) dp(56), (int) dp(220), Gravity.START | Gravity.CENTER_VERTICAL);
        lp.setMargins((int) dp(40), 0, 0, 0);
        root.addView(volumeBox, lp);
        volumeBox.setVisibility(View.GONE);
    }

    void showVolumeGauge(AudioManager am) {
        try {
            buildVolumeBox();
            if (volumeBox == null || volumePill == null) return;
            int level = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            volumePill.frac = max > 0 ? (level / (float) max) : 0f;
            volumePill.pct = max > 0 ? Math.round(level * 100f / max) : 0;
            volumePill.invalidate();
            volumeBox.setVisibility(View.VISIBLE);
            volumeBox.bringToFront();
            h.removeCallbacks(hideVolume);
            h.postDelayed(hideVolume, 1500);
        } catch (Throwable ignored) { }
    }

    // ---- Tuning screen: black background with the app's own logo inside a spinning
    // pink-to-blue ring, the channel name, and a "TUNING…" label. Shown while a channel is
    // loading, hidden the moment a real picture actually appears (onRenderedFirstFrame). ----
    FrameLayout tuningBox;
    ImageView tuningRing, tuningLogo;
    TextView tuningName, tuningLabel;
    android.view.animation.RotateAnimation tuningRotate;

    android.graphics.drawable.Drawable buildTuningRing(int sizePx) {
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(bmp);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setStyle(android.graphics.Paint.Style.STROKE);
        float stroke = sizePx * 0.09f;
        p.setStrokeWidth(stroke);
        p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        android.graphics.SweepGradient sg = new android.graphics.SweepGradient(sizePx / 2f, sizePx / 2f,
                new int[]{Color.parseColor("#D978C8"), Color.parseColor("#2D6FE0"),
                        Color.parseColor("#002D6FE0"), Color.parseColor("#00D978C8"), Color.parseColor("#D978C8")},
                null);
        p.setShader(sg);
        float r = sizePx / 2f - stroke / 2f - 2;
        c.drawCircle(sizePx / 2f, sizePx / 2f, r, p);
        android.graphics.drawable.BitmapDrawable d = new android.graphics.drawable.BitmapDrawable(getResources(), bmp);
        d.setBounds(0, 0, sizePx, sizePx);
        return d;
    }

    void buildTuningOverlay() {
        if (tuningBox != null) return;
        ViewGroup root = (ViewGroup) playerView.getParent();
        tuningBox = new FrameLayout(this);
        tuningBox.setBackgroundColor(Color.BLACK);
        root.addView(tuningBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        android.widget.LinearLayout col = new android.widget.LinearLayout(this);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        tuningBox.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        int ringSize = (int) dp(110);
        FrameLayout ringWrap = new FrameLayout(this);
        col.addView(ringWrap, new android.widget.LinearLayout.LayoutParams(ringSize, ringSize));

        tuningRing = new ImageView(this);
        tuningRing.setImageDrawable(buildTuningRing(ringSize));
        ringWrap.addView(tuningRing, new FrameLayout.LayoutParams(ringSize, ringSize));

        tuningLogo = new ImageView(this);
        tuningLogo.setImageResource(R.mipmap.ic_launcher);
        int logoSize = (int) dp(66);
        ringWrap.addView(tuningLogo, new FrameLayout.LayoutParams(logoSize, logoSize, Gravity.CENTER));

        tuningName = new TextView(this);
        tuningName.setTextColor(Color.WHITE);
        tuningName.setTypeface(Typeface.DEFAULT_BOLD);
        tuningName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tuningName.setGravity(Gravity.CENTER);
        tuningName.setSingleLine(true);
        tuningName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        android.widget.LinearLayout.LayoutParams nlp3 = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp3.topMargin = (int) dp(18);
        col.addView(tuningName, nlp3);

        tuningLabel = new TextView(this);
        tuningLabel.setText("TUNING…");
        tuningLabel.setTextColor(Color.parseColor("#99FFFFFF"));
        tuningLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tuningLabel.setGravity(Gravity.CENTER);
        android.widget.LinearLayout.LayoutParams tlp3 = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp3.topMargin = (int) dp(6);
        col.addView(tuningLabel, tlp3);

        tuningRotate = new android.view.animation.RotateAnimation(0f, 360f,
                android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f,
                android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f);
        tuningRotate.setDuration(1400);
        tuningRotate.setRepeatCount(android.view.animation.Animation.INFINITE);
        tuningRotate.setInterpolator(new android.view.animation.LinearInterpolator());

        tuningBox.setVisibility(View.GONE);
    }

    void showTuningOverlay() {
        try {
            buildTuningOverlay();
            String nm = (current >= 0 && current < names.size() && names.get(current) != null) ? names.get(current) : "";
            tuningName.setText(nm);
            tuningBox.setVisibility(View.VISIBLE);
            tuningBox.bringToFront();
            tuningRing.clearAnimation();
            tuningRing.startAnimation(tuningRotate);
        } catch (Throwable ignored) { }
    }

    void hideTuningOverlay() {
        try {
            if (tuningBox == null) return;
            tuningRing.clearAnimation();
            tuningBox.setVisibility(View.GONE);
        } catch (Throwable ignored) { }
    }

    android.widget.LinearLayout sigBox;
    TextView sigTitle, sigNote, sigPct1, sigPct2;
    BarView sigBar1, sigBar2;
    // New wide, two-column look: left = number/name/signal, right = date, Wi-Fi, format badges.
    TextView sigNumCircle, sigHdTag, sigLiveTag, sigTimeText, sigWifiText, sigGroupText;
    TextView badgeSD, badgeHD, badgeFHD, badge4K, badgeH264, badgeH265, badgeHDR, badgeFps, badgeAAC, badgeMP3, badgeDolby, badge51;
    // Real, per-channel values read from the player as the stream actually loads (not fixed labels).
    int fmtW = 0, fmtH = 0, fmtChannels = 0;
    boolean fmtH264 = false, fmtH265 = false, fmtHdr = false, fmtAac = false, fmtMp3 = false, fmtDolby = false;
    float fmtFps = -1;
    float sigRatio = -1, sigShow1, sigShow2;
    final ArrayList<Long> sigStalls = new ArrayList<>();
    long sigTuneAt, sigReadyAt, sigBadSince, sigPeekUntil, sigBufStart;
    boolean sigFresh;
    // Pressing 0 (alone) cycles through: nothing -> signal box -> latency checker -> nothing.
    int zeroStep = 0;
    static final int SIG_GOLD = Color.parseColor("#F2B33D"), SIG_GREEN = Color.parseColor("#2ECC71"),
            SIG_RED = Color.parseColor("#E74C3C");

    // Signal bars inside the channel list box (bottom of the same box)
    android.widget.LinearLayout guideSig;
    BarView guideBar1, guideBar2;
    TextView guidePct1, guidePct2;

    void guideSnapList() {
        try {
            if (list.getChildCount() == 0 || list.getHeight() <= 0) return;
            int div = list.getDividerHeight();
            int rowH = list.getChildAt(0).getHeight();
            if (rowH <= 0) return;
            int rh = rowH + div;
            int avail = list.getHeight();
            int n = (avail + div) / rh;
            if (n < 1) return;
            int leftover = avail + div - n * rh;
            if (list.getPaddingBottom() != leftover) list.setPadding(0, 0, 0, leftover);
            // the signal box sits right under the last whole row; the leftover space goes below the box
            if (guideSig != null) guideSig.setTranslationY(-leftover);
        } catch (Throwable ignored) { }
    }

    void guideSigBuild() {
        if (guideSig != null || guide == null) return;
        try {
            android.widget.LinearLayout g = (android.widget.LinearLayout) guide;
            guideSig = new android.widget.LinearLayout(this);
            guideSig.setOrientation(android.widget.LinearLayout.VERTICAL);
            View line = new View(this);
            line.setBackgroundColor(Color.parseColor("#22FFFFFF"));
            guideSig.addView(line, new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (int) dp(1)));
            android.widget.LinearLayout inner = new android.widget.LinearLayout(this);
            inner.setOrientation(android.widget.LinearLayout.VERTICAL);
            inner.setPadding((int) dp(20), (int) dp(16), (int) dp(20), (int) dp(14));   // space above the yellow bar (16) and below the green bar (8, see lp2)
            guideBar1 = new BarView(this); guideBar1.color = SIG_GOLD; guidePct1 = new TextView(this);
            guideBar2 = new BarView(this); guideBar2.color = SIG_GREEN; guidePct2 = new TextView(this);
            android.widget.LinearLayout.LayoutParams rp = new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            inner.addView(sigRow("Strength", guideBar1, guidePct1), rp);
            android.widget.LinearLayout.LayoutParams rp2 = new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp2.topMargin = (int) dp(8);
            inner.addView(sigRow("Quality", guideBar2, guidePct2), rp2);
            View line2 = new View(this);
            line2.setBackgroundColor(Color.parseColor("#22FFFFFF"));
            android.widget.LinearLayout.LayoutParams lp2 = new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (int) dp(1));
            lp2.topMargin = (int) dp(8);
            inner.addView(line2, lp2);
            TextView hint = new TextView(this);
            hint.setText("Hold OK to Edit Channels - Press Menu to Select Categories");
            hint.setTextColor(Color.parseColor("#C8CDD7"));
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            hint.setSingleLine(true);
            hint.setEllipsize(android.text.TextUtils.TruncateAt.END);
            android.widget.LinearLayout.LayoutParams hp = new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hp.topMargin = (int) dp(12);
            inner.addView(hint, hp);
            guideSig.addView(inner);
            // only whole channel rows are shown above the signal box (no half row at the bottom)
            list.setClipToPadding(true);
            list.setFooterDividersEnabled(false);   // no extra line under the last channel, only the signal box line
            list.addOnLayoutChangeListener((v, a1, a2, a3, a4, a5, a6, a7, a8) -> guideSnapList());
            // the list takes the free space, the signal sits at the bottom of the same box
            list.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            g.addView(guideSig, new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } catch (Throwable ignored) { }
    }

    android.widget.LinearLayout sigRow(String label, BarView bar, TextView pct) {
        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = new TextView(this);
        l.setText(label); l.setTextColor(Color.WHITE); l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        row.addView(l, new android.widget.LinearLayout.LayoutParams((int) dp(92), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(bar, new android.widget.LinearLayout.LayoutParams(0, (int) dp(13), 1f));
        pct.setTextColor(Color.WHITE); pct.setTypeface(Typeface.DEFAULT_BOLD);
        pct.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16); pct.setGravity(Gravity.END);
        row.addView(pct, new android.widget.LinearLayout.LayoutParams((int) dp(58), ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    // A small outlined pill; filled solid (gold for a resolution tier, white for everything
    // else) when that badge is the one that actually matches the channel now playing.
    TextView badge(android.widget.LinearLayout row, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding((int) dp(8), (int) dp(3), (int) dp(8), (int) dp(3));
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = (int) dp(4);
        row.addView(t, lp);
        setBadge(t, false, false);
        return t;
    }

    void setBadge(TextView t, boolean active, boolean gold) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setCornerRadius(dp(10));
        if (!active) {
            d.setStroke((int) dp(1), Color.parseColor("#99FFFFFF"));
            t.setTextColor(Color.parseColor("#99FFFFFF"));
        } else if (gold) {
            d.setColor(SIG_GOLD);
            t.setTextColor(Color.parseColor("#3A2A00"));
        } else {
            d.setColor(Color.WHITE);
            t.setTextColor(Color.parseColor("#2D6FE0"));
        }
        t.setBackground(d);
    }

    void sigBuild() {
        if (sigBox != null || playerView == null) return;
        ViewGroup root = (ViewGroup) playerView.getParent();
        sigBox = new android.widget.LinearLayout(this);
        sigBox.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        // Same pink-to-blue gradient as the channel list, instead of the old plain black box.
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#D978C8"), Color.parseColor("#2D6FE0")});
        bg.setCornerRadius(dp(14));
        sigBox.setBackground(bg);
        sigBox.setPadding((int) dp(20), (int) dp(12), (int) dp(20), (int) dp(14));

        // ---- left half: number, name, HD/LIVE tags, then the two signal bars ----
        android.widget.LinearLayout left = new android.widget.LinearLayout(this);
        left.setOrientation(android.widget.LinearLayout.VERTICAL);
        left.setPadding(0, 0, (int) dp(16), 0);
        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#4DFFFFFF"));

        android.widget.LinearLayout top = new android.widget.LinearLayout(this);
        top.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        sigNumCircle = new TextView(this);
        sigNumCircle.setTextColor(Color.parseColor("#3A2A00"));
        sigNumCircle.setTypeface(Typeface.DEFAULT_BOLD);
        sigNumCircle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        sigNumCircle.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable circleBg = new android.graphics.drawable.GradientDrawable();
        circleBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        circleBg.setColor(SIG_GOLD);
        sigNumCircle.setBackground(circleBg);
        android.widget.LinearLayout.LayoutParams clp = new android.widget.LinearLayout.LayoutParams((int) dp(30), (int) dp(30));
        clp.rightMargin = (int) dp(10);
        top.addView(sigNumCircle, clp);
        sigTitle = new TextView(this);
        sigTitle.setTextColor(Color.WHITE); sigTitle.setTypeface(Typeface.DEFAULT_BOLD);
        sigTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16); sigTitle.setSingleLine(true);
        sigTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(sigTitle, new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sigLiveTag = new TextView(this);
        sigLiveTag.setText("LIVE");
        sigLiveTag.setTextColor(Color.WHITE);
        sigLiveTag.setTypeface(Typeface.DEFAULT_BOLD);
        sigLiveTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        sigLiveTag.setPadding((int) dp(6), (int) dp(2), (int) dp(6), (int) dp(2));
        android.graphics.drawable.GradientDrawable liveBg = new android.graphics.drawable.GradientDrawable();
        liveBg.setCornerRadius(dp(4)); liveBg.setColor(SIG_RED);
        sigLiveTag.setBackground(liveBg);
        android.widget.LinearLayout.LayoutParams llp2 = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp2.leftMargin = (int) dp(8);
        top.addView(sigLiveTag, llp2);
        sigNote = new TextView(this);
        sigNote.setTextColor(SIG_RED); sigNote.setTypeface(Typeface.DEFAULT_BOLD);
        sigNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        android.widget.LinearLayout.LayoutParams nlp2 = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp2.leftMargin = (int) dp(8);
        top.addView(sigNote, nlp2);
        left.addView(top);

        sigBar1 = new BarView(this); sigBar1.color = SIG_GOLD; sigPct1 = new TextView(this);
        sigBar2 = new BarView(this); sigBar2.color = SIG_GREEN; sigPct2 = new TextView(this);
        android.widget.LinearLayout.LayoutParams rp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = (int) dp(10);
        left.addView(sigRow("Strength", sigBar1, sigPct1), rp);
        android.widget.LinearLayout.LayoutParams rp2 = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp2.topMargin = (int) dp(8);
        left.addView(sigRow("Quality", sigBar2, sigPct2), rp2);

        // ---- right half: date/time, Wi-Fi speed, and the format/codec badges ----
        android.widget.LinearLayout right = new android.widget.LinearLayout(this);
        right.setOrientation(android.widget.LinearLayout.VERTICAL);
        right.setPadding((int) dp(16), 0, 0, 0);

        android.widget.LinearLayout groupRow = new android.widget.LinearLayout(this);
        groupRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        sigGroupText = new TextView(this);
        sigGroupText.setTextColor(Color.parseColor("#3A2A00"));
        sigGroupText.setTypeface(Typeface.DEFAULT_BOLD);
        sigGroupText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        sigGroupText.setPadding((int) dp(8), (int) dp(3), (int) dp(8), (int) dp(3));
        android.graphics.drawable.GradientDrawable groupBg = new android.graphics.drawable.GradientDrawable();
        groupBg.setCornerRadius(dp(10)); groupBg.setColor(SIG_GOLD);
        sigGroupText.setBackground(groupBg);
        groupRow.addView(sigGroupText);
        right.addView(groupRow);

        android.widget.LinearLayout infoRow = new android.widget.LinearLayout(this);
        infoRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        infoRow.setGravity(Gravity.END);
        android.widget.LinearLayout.LayoutParams irlp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        irlp.topMargin = (int) dp(6);
        sigTimeText = new TextView(this);
        sigTimeText.setTextColor(Color.parseColor("#E6FFFFFF"));
        sigTimeText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        infoRow.addView(sigTimeText);
        sigWifiText = new TextView(this);
        sigWifiText.setTextColor(Color.parseColor("#E6FFFFFF"));
        sigWifiText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        android.widget.LinearLayout.LayoutParams wlp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.leftMargin = (int) dp(10);
        infoRow.addView(sigWifiText, wlp);
        right.addView(infoRow, irlp);

        android.widget.LinearLayout badgeRow1 = new android.widget.LinearLayout(this);
        badgeRow1.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        android.widget.LinearLayout.LayoutParams b1lp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b1lp.topMargin = (int) dp(8);
        right.addView(badgeRow1, b1lp);
        badgeSD = badge(badgeRow1, "SD");
        badgeHD = badge(badgeRow1, "HD");
        badgeFHD = badge(badgeRow1, "FHD 1080p");
        badge4K = badge(badgeRow1, "4K");

        android.widget.LinearLayout badgeRow2 = new android.widget.LinearLayout(this);
        badgeRow2.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        android.widget.LinearLayout.LayoutParams b2lp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b2lp.topMargin = (int) dp(6);
        right.addView(badgeRow2, b2lp);
        badgeH264 = badge(badgeRow2, "H.264");
        badgeH265 = badge(badgeRow2, "H.265");
        badgeHDR = badge(badgeRow2, "HDR");
        badgeFps = badge(badgeRow2, "fps");

        android.widget.LinearLayout badgeRow3 = new android.widget.LinearLayout(this);
        badgeRow3.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        android.widget.LinearLayout.LayoutParams b3lp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b3lp.topMargin = (int) dp(6);
        right.addView(badgeRow3, b3lp);
        badgeAAC = badge(badgeRow3, "AAC");
        badgeMP3 = badge(badgeRow3, "MP3");
        badgeDolby = badge(badgeRow3, "Dolby");
        badge51 = badge(badgeRow3, "5.1");

        sigBox.addView(left, new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sigBox.addView(divider, new android.widget.LinearLayout.LayoutParams((int) dp(1), ViewGroup.LayoutParams.MATCH_PARENT));
        sigBox.addView(right, new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // long bar reaching most of the way across the screen, not just a short corner box
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenW = Math.max(dm.widthPixels, dm.heightPixels);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                screenW - (int) dp(64), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        lp.setMargins((int) dp(32), 0, 0, (int) dp(48));
        root.addView(sigBox, lp);
        sigBox.setVisibility(View.GONE);
    }

    // Called whenever the player reports the real resolution/codec of what's actually playing,
    // so the badges reflect this channel's own stream, not a fixed label.
    void updateFormatBadges() {
        if (badgeSD == null) return;
        int res = Math.max(fmtW, fmtH);
        setBadge(badgeSD, res > 0 && res < 720, true);
        setBadge(badgeHD, res >= 720 && res < 1280, true);
        setBadge(badgeFHD, res >= 1280 && res < 3840, true);
        setBadge(badge4K, res >= 3840, true);
        setBadge(badgeH264, fmtH264, false);
        setBadge(badgeH265, fmtH265, false);
        setBadge(badgeHDR, fmtHdr, false);
        if (fmtFps > 0) badgeFps.setText(Math.round(fmtFps) + " fps"); else badgeFps.setText("fps");
        setBadge(badgeFps, fmtFps > 0, false);
        setBadge(badgeAAC, fmtAac, false);
        setBadge(badgeMP3, fmtMp3, false);
        setBadge(badgeDolby, fmtDolby, false);
        setBadge(badge51, fmtChannels >= 6, false);
    }

    void resetFormatBadges() {
        fmtW = 0; fmtH = 0; fmtChannels = 0;
        fmtH264 = false; fmtH265 = false; fmtHdr = false; fmtAac = false; fmtMp3 = false; fmtDolby = false;
        fmtFps = -1;
        updateFormatBadges();
    }

    // called when the viewer changes channel
    void sigStart() {
        try {
            sigBuild();
            if (sigBox == null) return;
            sigRatio = -1; sigStalls.clear(); sigBufStart = 0;
            sigTuneAt = android.os.SystemClock.elapsedRealtime();
            sigReadyAt = 0; sigFresh = true; sigShow2 = 0; sigPeekUntil = 0;
            int gp = viewIdx.indexOf(current); int gnum = (gp >= 0) ? gp + 1 : current + 1;
            sigNumCircle.setText(String.valueOf(gnum));
            sigTitle.setText(names.get(current));
            sigGroupText.setText(current >= 0 && current < groups.size() && groups.get(current) != null ? groups.get(current) : "");
            resetFormatBadges();
            sigPingNow();
            h.removeCallbacks(sigTick);
            h.post(sigTick);
        } catch (Throwable ignored) { }
    }

    // Ping: the time the internet needs to answer a tiny message (in milliseconds).
    // Measured in the background by timing a connection to fast public servers; smallest of the last 3 tries.
    final int[] sigPings = {-1, -1, -1};
    volatile boolean sigPinging;
    volatile long sigPingAt;
    int sigPingN;

    int sigPing() {
        int m = -1;
        for (int p : sigPings) if (p >= 0 && (m < 0 || p < m)) m = p;
        return m;
    }

    void sigPingNow() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (sigPinging || now - sigPingAt < 4000) return;
        sigPinging = true;
        sigPingAt = now;
        new Thread(() -> {
            int best = -1;
            String[] hosts = {"1.1.1.1", "8.8.8.8", "9.9.9.9"};
            for (String host : hosts) {
                java.net.Socket sk = new java.net.Socket();
                try {
                    long t0 = System.nanoTime();
                    sk.connect(new java.net.InetSocketAddress(host, 443), 1500);
                    int ms = (int) ((System.nanoTime() - t0) / 1000000L);
                    if (best < 0 || ms < best) best = ms;
                } catch (Throwable ignored) {
                } finally {
                    try { sk.close(); } catch (Throwable ignored) { }
                }
            }
            final int got = best;
            h.post(() -> {
                if (got >= 0) { sigPings[sigPingN % 3] = got; sigPingN++; }
                sigPinging = false;
            });
        }).start();
    }

    boolean sigOnline() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable t) { return true; }
    }

    final Runnable sigTick = new Runnable() {
        @Override public void run() {
            try { sigUpdate(); } catch (Throwable ignored) { }
            h.postDelayed(this, 400);
        }
    };

    // Real date/time and the real Wi-Fi link speed, not placeholder text.
    void sigUpdateClock() {
        if (sigTimeText == null) return;
        sigTimeText.setText(new java.text.SimpleDateFormat("HH:mm \u00b7 EEEE d/M", java.util.Locale.getDefault()).format(new java.util.Date()));
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            android.net.wifi.WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
            int speed = info != null ? info.getLinkSpeed() : -1;   // Mbps, or -1 if not on Wi-Fi
            sigWifiText.setText(speed > 0 ? "Wi-Fi \u00b7 " + speed + " Mbps" : "");
        } catch (Throwable ignored) { sigWifiText.setText(""); }
    }

    void sigUpdate() {
        if (sigBox == null || player == null) return;
        long now = android.os.SystemClock.elapsedRealtime();
        sigUpdateClock();
        // The signal box timed out on its own (6 seconds passed, no second press of 0):
        // start the 0-key cycle over, so a later single press shows the signal box again
        // instead of jumping straight to the latency checker.
        if (zeroStep == 1 && now >= sigPeekUntil) zeroStep = 0;
        int ps = player.getPlaybackState();
        boolean online = sigOnline();
        // the first picture is drawn a moment before the player says "ready": count it from the picture
        boolean playing = dFirstFrame && (ps == Player.STATE_READY || (!playedOk && ps == Player.STATE_BUFFERING));
        boolean audioOnly = ps == Player.STATE_READY && "-".equals(dVideo);   // radio-type channel
        if (audioOnly) playing = true;
        boolean failed = !"-".equals(dPlayerErr) || (dLoadErrs > 0 && dDone == 0);
        boolean web = current >= 0 && current < urls.size() && urls.get(current).contains("#web");
        boolean dead = !playing && !playedOk && (failed || now - sigTuneAt > (web ? 35000 : 20000));

        // Strength (gold): the device is connected to the internet
        float t1 = online ? 99 : 0;
        // Quality (green): how well the channel really plays
        float t2;
        if (!online) t2 = 0;
        else if (playing) {
            for (int k = sigStalls.size() - 1; k >= 0; k--) if (now - sigStalls.get(k) > 120000) sigStalls.remove(k);
            // Follows the real internet speed for this channel. sigRatio = how many times faster
            // than it plays the video arrives: 2x or more = 99%, just enough (1x) = 70%, slower = lower.
            if (sigRatio < 0 || sigRatio >= 2f) t2 = 99;
            else if (sigRatio >= 1f) t2 = 70 + 29 * (sigRatio - 1f);
            else t2 = 70 * sigRatio;
            // Proof against a wrong speed reading: if plenty of video is already waiting to be shown,
            // the video is clearly arriving fast enough, whatever the reading says.
            if (t2 < 70 && player.getTotalBufferedDuration() >= 8000) t2 = 70;
            // How quickly the internet answers (ping). Levels set from real tests on the shop's TV:
            // iQ line answered in 6 ms (must show 99%), Seven Net in 104 ms (must show about 75%).
            int pg = sigPing();
            float byPing = 99;
            // Seven Net measured 80-104 ms on the TV and must show 70-75%
            if (pg > 300) byPing = 50;
            else if (pg > 105) byPing = 70 - 20 * (pg - 105) / 195f;
            else if (pg > 60) byPing = 78 - 8 * (pg - 60) / 45f;
            else if (pg > 15) byPing = 99 - 21 * (pg - 15) / 45f;
            t2 = Math.min(t2, byPing);
            t2 -= 20 * sigStalls.size();
            t2 = Math.max(15, t2);
        } else if (playedOk) {
            t2 = 30 - 5 * Math.min(4, sigStalls.size());      // it was playing and now stopped to load
        } else if (dead) {
            t2 = 0;
        } else {
            t2 = 0;                                            // still opening: stays empty until the picture appears
        }
        sigShow1 = t1;                                    // no step by step: jumps straight from 0 to 99
        sigShow2 = t2;                                    // no step by step: jumps when the picture appears
        int v1 = Math.round(sigShow1), v2 = Math.round(sigShow2);
        sigBar1.value = v1; sigBar1.invalidate();
        sigBar2.value = v2; sigBar2.color = v2 < 50 ? SIG_RED : SIG_GREEN; sigBar2.invalidate();   // red below 50% = too weak for this channel
        sigPct1.setText(v1 + "%"); sigPct2.setText(v2 + "%");
        if (guideBar1 != null) {
            guideBar1.value = v1; guideBar1.invalidate();
            guideBar2.value = v2; guideBar2.color = v2 < 50 ? SIG_RED : SIG_GREEN; guideBar2.invalidate();
            guidePct1.setText(v1 + "%"); guidePct2.setText(v2 + "%");
        }
        sigNote.setText("");

        // show while the channel is opening or has a problem; hide 4 seconds after it plays well
        boolean show;
        if (playing && online) {
            if (sigReadyAt == 0) sigReadyAt = now;
            show = sigFresh && now - sigReadyAt < 4000;
            if (!show) sigFresh = false;
        } else {
            if (sigReadyAt != 0) { sigReadyAt = 0; sigBadSince = now; }
            sigFresh = true;
            // a very short pause while watching is not worth showing
            show = !(playedOk && now - sigBadSince < 1500);
        }
        if (show || now < sigPeekUntil) sigPingNow();
        if (now < sigPeekUntil) show = true;               // the viewer pressed 0 to see the signal
        if (current < 0 || urls.isEmpty() || blockedNow || guide.getVisibility() == View.VISIBLE) show = false;
        if (groupsOpen()) show = false;   // Groups screen open: no signal box yet
        sigBox.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    // ---------- Latency Checker (hidden: press 0 twice in a row on the remote) ----------

    class LatencyView extends View {
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final android.graphics.RectF r = new android.graphics.RectF();
        int ms = -1;   // -1 = still testing, -2 = no answer
        LatencyView(android.content.Context c) { super(c); }

        float pos(int v) {
            float f;
            if (v < 0) f = v == -2 ? 0.98f : 0.5f;
            else if (v <= 50) f = 0.333f * v / 50f;
            else if (v <= 150) f = 0.333f + 0.334f * (v - 50) / 100f;
            else f = 0.667f + 0.333f * Math.min(1f, (v - 150) / 150f);
            return Math.max(0.02f, Math.min(0.98f, f));
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), hh = getHeight(), pad = dp(30);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(Color.parseColor("#F0000000"));
            r.set(0, 0, w, hh); c.drawRoundRect(r, dp(20), dp(20), p);

            // title
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(SIG_GOLD); p.setTextSize(dp(26));
            c.drawText("Latency Checker", w / 2, dp(48), p);

            // number + "ms" + label
            String num = ms == -1 ? "…" : ms == -2 ? "--" : String.valueOf(ms);
            String lab; int labCol;
            if (ms == -1) { lab = "Testing"; labCol = Color.parseColor("#888888"); }
            else if (ms == -2) { lab = "No internet"; labCol = SIG_RED; }
            else if (ms <= 50) { lab = "Strong"; labCol = SIG_GREEN; }
            else if (ms <= 150) { lab = "Middle"; labCol = SIG_GOLD; }
            else { lab = "Weak"; labCol = SIG_RED; }
            p.setTextAlign(android.graphics.Paint.Align.LEFT);
            p.setTextSize(dp(66)); float wNum = p.measureText(num);
            p.setTextSize(dp(28)); float wMs = p.measureText(" ms");
            p.setTextSize(dp(24)); float wLab = p.measureText(lab);
            float pillW = wLab + dp(40), pillH = dp(40), gap = dp(26);
            float total = wNum + wMs + gap + pillW;
            float x = (w - total) / 2, base = dp(128);
            p.setColor(Color.WHITE);
            p.setTextSize(dp(66)); c.drawText(num, x, base, p); x += wNum;
            p.setTextSize(dp(28)); c.drawText(" ms", x, base, p); x += wMs + gap;
            p.setColor(labCol);
            r.set(x, base - dp(52), x + pillW, base - dp(52) + pillH);
            c.drawRoundRect(r, dp(12), dp(12), p);
            p.setColor(Color.BLACK); p.setTextSize(dp(24));
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
            c.drawText(lab, x + pillW / 2, r.centerY() + dp(8), p);

            // colour line: green / gold / red
            float bx = pad, bw = w - 2 * pad, by = dp(160), bh = dp(12);
            c.save();
            android.graphics.Path path = new android.graphics.Path();
            r.set(bx, by, bx + bw, by + bh);
            path.addRoundRect(r, bh / 2, bh / 2, android.graphics.Path.Direction.CW);
            c.clipPath(path);
            p.setColor(SIG_GREEN); c.drawRect(bx, by, bx + bw * 0.333f, by + bh, p);
            p.setColor(SIG_GOLD); c.drawRect(bx + bw * 0.333f, by, bx + bw * 0.667f, by + bh, p);
            p.setColor(SIG_RED); c.drawRect(bx + bw * 0.667f, by, bx + bw, by + bh, p);
            c.restore();

            // white arrow under the line
            float ax = bx + bw * pos(ms), ay = by + bh + dp(5);
            android.graphics.Path tri = new android.graphics.Path();
            tri.moveTo(ax, ay); tri.lineTo(ax - dp(9), ay + dp(13)); tri.lineTo(ax + dp(9), ay + dp(13)); tri.close();
            p.setColor(Color.WHITE); c.drawPath(tri, p);

            // words under the line
            float ty = by + bh + dp(44);
            p.setTypeface(Typeface.DEFAULT); p.setTextSize(dp(17));
            p.setTextAlign(android.graphics.Paint.Align.LEFT); p.setColor(SIG_GREEN); c.drawText("Strong (0\u201350)", bx, ty, p);
            p.setTextAlign(android.graphics.Paint.Align.CENTER); p.setColor(SIG_GOLD); c.drawText("Middle (50\u2013150)", bx + bw / 2, ty, p);
            p.setTextAlign(android.graphics.Paint.Align.RIGHT); p.setColor(SIG_RED); c.drawText("Weak (150\u2013300)", bx + bw, ty, p);
        }
    }

    LatencyView latView;
    final int[] latLast = {-1, -1, -1};
    int latN;
    volatile boolean latBusy;

    void openLatency() {
        try {
            if (latView == null) {
                latView = new LatencyView(this);
                ViewGroup root = (ViewGroup) playerView.getParent();
                android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                int bw = (int) Math.min(dp(500), dm.widthPixels - dp(32));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(bw, (int) dp(240), Gravity.CENTER);
                root.addView(latView, lp);
            }
            latLast[0] = latLast[1] = latLast[2] = -1; latN = 0;
            latView.ms = -1;
            latView.setVisibility(View.VISIBLE);
            latView.bringToFront();
            latView.invalidate();
            h.removeCallbacks(latTick);
            h.post(latTick);
        } catch (Throwable ignored) { }
    }

    void closeLatency() {
        h.removeCallbacks(latTick);
        if (latView != null) latView.setVisibility(View.GONE);
    }

    // tests again every 2 seconds while the box is open
    final Runnable latTick = new Runnable() {
        @Override public void run() {
            if (latView == null || latView.getVisibility() != View.VISIBLE) return;
            if (!latBusy) {
                latBusy = true;
                new Thread(() -> {
                    int best = -1;
                    for (String host : new String[]{"1.1.1.1", "8.8.8.8", "9.9.9.9"}) {
                        java.net.Socket sk = new java.net.Socket();
                        try {
                            long t0 = System.nanoTime();
                            sk.connect(new java.net.InetSocketAddress(host, 443), 1500);
                            int v = (int) ((System.nanoTime() - t0) / 1000000L);
                            if (best < 0 || v < best) best = v;
                        } catch (Throwable ignored) {
                        } finally {
                            try { sk.close(); } catch (Throwable ignored) { }
                        }
                    }
                    final int got = best;
                    h.post(() -> {
                        latBusy = false;
                        if (latView == null) return;
                        if (got < 0) { latView.ms = -2; }
                        else {
                            latLast[latN % 3] = got; latN++;
                            int m = -1;   // smallest of the last 3 tests, so one slow moment does not jump the number
                            for (int v : latLast) if (v >= 0 && (m < 0 || v < m)) m = v;
                            latView.ms = m;
                        }
                        latView.invalidate();
                    });
                }).start();
            }
            h.postDelayed(this, 2000);
        }
    };

    void showStatus(String text) {
        // No "Loading…" text: while a channel opens, the screen shows only the signal box
        if (text != null && text.startsWith("Loading")) {
            if (webWaitMsg) return;   // keep the wait message until the web channel really plays
            status.setVisibility(View.GONE);
            return;
        }
        stopWebWait();
        status.setText(text);
        status.setVisibility(View.VISIBLE);
    }

    // Wait message (countdown 30 to 1, number in yellow) for a web channel whose link is not remembered yet
    int webWaitLeft = 30;
    final Runnable webWaitTick = new Runnable() {
        @Override public void run() {
            if (!webWaitMsg) return;
            if (webWaitLeft > 1) webWaitLeft--;   // counts 30, 29 ... 1 and stays on 1 until the channel opens
            drawWebWait();
            if (webWaitLeft > 1) h.postDelayed(this, 1000);
        }
    };

    void drawWebWait() {
        String num = String.valueOf(webWaitLeft);
        String full = "This channel will open in [" + num + "] seconds.";
        int st = full.indexOf('[') + 1;
        android.text.SpannableString sp = new android.text.SpannableString(full);
        sp.setSpan(new android.text.style.ForegroundColorSpan(0xFFFAC775), st, st + num.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        status.setText(sp);
    }

    void showWebWait() {
        h.removeCallbacks(webWaitTick);
        webWaitMsg = true;
        webWaitLeft = 30;
        drawWebWait();
        status.setVisibility(View.VISIBLE);
        h.postDelayed(webWaitTick, 1000);
        h.removeCallbacks(webNoSignal);
        h.postDelayed(webNoSignal, 31000);
    }

    // after 30 seconds without a picture: "No signal"
    final Runnable webNoSignal = new Runnable() {
        @Override public void run() {
            if (!webWaitMsg) return;
            stopWebWait();
            showStatus("No signal");
        }
    };

    void stopWebWait() {
        webWaitMsg = false;
        h.removeCallbacks(webWaitTick);
        h.removeCallbacks(webNoSignal);
    }

    // ---------- Channel guide ----------

    void openGuide() {
        if (urls.isEmpty()) return;
        guideSigBuild();
        guide.setVisibility(View.VISIBLE);
        list.requestFocus();
        int pos = viewIdx.indexOf(current);
        if (pos < 0) pos = 0;
        list.setSelection(pos);
        list.setItemChecked(pos, true);
        resetGuideTimer();
    }

    void closeGuide() {
        guide.setVisibility(View.GONE);
        h.removeCallbacks(hideGuide);
        h.removeCallbacks(peekStart);
        stopPeek();
        hideSystemUi();
    }

    void resetGuideTimer() {
        h.removeCallbacks(hideGuide);
        if (guide.getVisibility() == View.VISIBLE) h.postDelayed(hideGuide, 12000);
    }

    // ---------- Remote control ----------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (crashScreen) return super.dispatchKeyEvent(e);
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (blockedNow && k != KeyEvent.KEYCODE_BACK && k != KeyEvent.KEYCODE_HOME) return true;

        if (licView != null && licView.getVisibility() == View.VISIBLE) return super.dispatchKeyEvent(e);
        if (act.getVisibility() == View.VISIBLE) {
            if (k >= KeyEvent.KEYCODE_0 && k <= KeyEvent.KEYCODE_9) {
                if (down) press(String.valueOf(k - KeyEvent.KEYCODE_0));
                return true;
            }
            if (k >= KeyEvent.KEYCODE_NUMPAD_0 && k <= KeyEvent.KEYCODE_NUMPAD_9) {
                if (down) press(String.valueOf(k - KeyEvent.KEYCODE_NUMPAD_0));
                return true;
            }
            if (k == KeyEvent.KEYCODE_DEL) {
                if (down) press("del");
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        boolean center = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (swallowCenterUp && center && !down) {
            swallowCenterUp = false;
            return true;
        }

        // Latency Checker open: Back closes it
        if (latView != null && latView.getVisibility() == View.VISIBLE
                && (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE)) {
            if (!down) { closeLatency(); zeroStep = 0; }
            return true;
        }

        // Groups screen open: Up/Down choose, OK opens that group, Back/Right returns to the list
        if (groupsOpen()) {
            if (down && !groupNames.isEmpty()) {
                int sz = groupNames.size();
                if (k == KeyEvent.KEYCODE_DPAD_UP) { groupSel = (groupSel - 1 + sz) % sz; renderGroupRows(); }
                else if (k == KeyEvent.KEYCODE_DPAD_DOWN) { groupSel = (groupSel + 1) % sz; renderGroupRows(); }
                else if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                        || k == KeyEvent.KEYCODE_NUMPAD_ENTER) applyGroupSelection();
                else if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE
                        || k == KeyEvent.KEYCODE_DPAD_RIGHT) closeGroups();
            }
            return true;
        }

        // Menu button: opens the Groups (categories) screen, while watching or in the list
        if (k == KeyEvent.KEYCODE_MENU) {
            if (down && e.getRepeatCount() == 0) openGroups();
            return true;
        }

        if (guide.getVisibility() == View.VISIBLE) {
            resetGuideTimer();
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (down) closeGuide();
                return true;
            }
            // In the channel list the highlight moves normally. Only:
            // Up on the first channel -> last, Down on the last -> first,
            // Left/Right (and CH-/CH+) jump 10 channels. The list never jumps around.
            int n = list.getCount();
            int pos = list.getSelectedItemPosition();
            if (pos < 0) pos = Math.max(current, 0);
            boolean jump = k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT
                    || k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_CHANNEL_DOWN
                    || k == KeyEvent.KEYCODE_PAGE_UP || k == KeyEvent.KEYCODE_PAGE_DOWN;
            boolean wrapUp = k == KeyEvent.KEYCODE_DPAD_UP && pos == 0;
            boolean wrapDown = k == KeyEvent.KEYCODE_DPAD_DOWN && pos == n - 1;
            if (n > 0 && (jump || wrapUp || wrapDown)) {
                if (!down) return true;
                int target;
                if (wrapUp) target = n - 1;
                else if (wrapDown) target = 0;
                else {
                    int step = (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_CHANNEL_DOWN
                            || k == KeyEvent.KEYCODE_PAGE_UP) ? -10 : 10;
                    target = pos + step;
                    if (target < 0) target = (pos == 0) ? n - 1 : 0;
                    else if (target > n - 1) target = (pos == n - 1) ? 0 : n - 1;
                }
                View first = list.getChildAt(0);
                int itemH = first != null ? first.getHeight() : 0;
                int top;
                if (jump) top = 0;                                          // Left/Right: channel at the top of the list
                else if (wrapUp) top = Math.max(0, list.getHeight() - itemH); // last channel shown at the bottom
                else top = 0;
                list.requestFocus();
                list.setSelectionFromTop(target, top);
                return true;
            }
            return super.dispatchKeyEvent(e);
        }

        // Volume: Right = louder, Left = quieter (holding the button keeps changing it)
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (down) {
                AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
                if (am != null) {
                    // 0 for the system flag: we draw our own gauge instead of the default popup.
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                            k == KeyEvent.KEYCODE_DPAD_RIGHT ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER,
                            0);
                    showVolumeGauge(am);
                }
            }
            return true;
        }

        // Number buttons: type the channel number, like a satellite receiver
        int digit = -1;
        if (k >= KeyEvent.KEYCODE_0 && k <= KeyEvent.KEYCODE_9) digit = k - KeyEvent.KEYCODE_0;
        else if (k >= KeyEvent.KEYCODE_NUMPAD_0 && k <= KeyEvent.KEYCODE_NUMPAD_9) digit = k - KeyEvent.KEYCODE_NUMPAD_0;
        if (digit >= 0) {
            if (down && e.getRepeatCount() == 0) {
                // 0 alone (not part of a channel number) cycles through 3 steps:
                // 1st press: show the signal box. 2nd press: hide it, show the latency checker
                // instead. 3rd press: close the latency checker, back to nothing. Then it starts
                // over from the signal box on the next press.
                if (digit == 0 && numBuf.isEmpty()) {
                    long nowMs = android.os.SystemClock.elapsedRealtime();
                    if (zeroStep == 0) {
                        sigPeekUntil = nowMs + 6000;
                        zeroStep = 1;
                        try { sigUpdate(); } catch (Throwable ignored) { }
                    } else if (zeroStep == 1) {
                        sigPeekUntil = 0;
                        zeroStep = 2;
                        try { sigUpdate(); } catch (Throwable ignored) { }
                        openLatency();
                    } else {
                        zeroStep = 0;
                        closeLatency();
                    }
                } else typeDigit(digit);
            }
            return true;
        }

        boolean next = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_CHANNEL_UP || k == KeyEvent.KEYCODE_PAGE_UP;
        boolean prev = k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_CHANNEL_DOWN || k == KeyEvent.KEYCODE_PAGE_DOWN;
        if (center) {
            if (down && e.getRepeatCount() == 0) {
                h.removeCallbacks(zapCommit);
                zapIdx = -1;
                swallowCenterUp = true;
                openGuide();
            }
            return true;
        }
        if (next || prev) {
            // While watching: holding Up/Down moves only a small number+name quickly;
            // the channel opens when you let go.
            if (down) zapStep(next ? 1 : -1);
            else zapRelease();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    void typeDigit(int d) {
        if (urls.isEmpty()) return;
        if (numBuf.length() >= 4) numBuf = "";
        numBuf += d;
        // hidden code 5339: shows only the stream link of the channel that is playing (on/off)
        if (numBuf.equals("5339")) {
            numBuf = "";
            h.removeCallbacks(numGo);
            osd.setVisibility(View.GONE);
            toggleLink();
            return;
        }
        // hidden code 1990: opens / closes the test screen (video, decoder, web page search info)
        if (numBuf.equals("1990")) {
            numBuf = "";
            h.removeCallbacks(numGo);
            osd.setVisibility(View.GONE);
            toggleDiag();
            return;
        }
        osd.setText(numBuf + " _");
        osd.setVisibility(View.VISIBLE);
            if (logoBox != null) logoBox.setAlpha(0f);
        h.removeCallbacks(hideOsd);
        h.removeCallbacks(numGo);
        // Enough digits for the highest channel number: open now, otherwise wait 2 seconds
        // (while the digits could still become one of the other hidden codes, wait so it can be finished)
        boolean maybeCode = "5339".startsWith(numBuf) || "1990".startsWith(numBuf);
        if (numBuf.length() >= String.valueOf(urls.size()).length() && !maybeCode) h.postDelayed(numGo, 300);
        else h.postDelayed(numGo, 2000);
    }

    void goNumber() {
        String b = numBuf;
        numBuf = "";
        if (b.isEmpty()) return;
        int n;
        try { n = Integer.parseInt(b); } catch (Exception ex) { return; }
        if (n >= 1 && n <= viewIdx.size()) {
            tune(viewIdx.get(n - 1));
        } else {
            osd.setText(b + "   No channel");
            osd.setVisibility(View.VISIBLE);
            if (logoBox != null) logoBox.setAlpha(0f);
            h.removeCallbacks(hideOsd);
            h.postDelayed(hideOsd, 2000);
        }
    }

    // ---------- Automatic update from GitHub Releases ----------

    int myVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception ex) {
            return Integer.MAX_VALUE;
        }
    }

    void checkUpdate() {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(RELEASE_API).openConnection();
                c.setRequestProperty("User-Agent", "MohammedTV");
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                if (c.getResponseCode() != 200) return;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                }
                JSONObject rel = new JSONObject(sb.toString());
                int latest = Integer.parseInt(rel.optString("tag_name", "v0").replaceAll("[^0-9]", "0").replaceFirst("^0+(?=.)", ""));
                if (latest <= myVersion()) return;
                String apkUrl = null;
                JSONArray assets = rel.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.getJSONObject(i);
                        if (a.optString("name").toLowerCase().endsWith(".apk")) {
                            apkUrl = a.optString("browser_download_url");
                            break;
                        }
                    }
                }
                if (apkUrl == null) return;
                final String u = apkUrl;
                runOnUiThread(() -> askUpdate(u));
            } catch (Exception ignored) {
            }
        }).start();
    }

    void askUpdate(String apkUrl) {
        if (isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("New update available")
                .setMessage("A new version of Mohammed TV is ready. Update now?")
                .setPositiveButton("Update", (d, w) -> downloadUpdate(apkUrl))
                .setNegativeButton("Later", null)
                .show();
    }

    void downloadUpdate(String apkUrl) {
        AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("Updating Mohammed TV")
                .setMessage("Downloading… 0%")
                .setCancelable(false)
                .show();
        new Thread(() -> {
            File dir = getExternalCacheDir() != null ? getExternalCacheDir() : getCacheDir();
            File f = new File(dir, "MohammedTV-update.apk");
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(apkUrl).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "MohammedTV");
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                int total = c.getContentLength();
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[16384];
                    long got = 0;
                    int n, lastPct = -1;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        got += n;
                        if (total > 0) {
                            int pct = (int) (got * 100 / total);
                            if (pct != lastPct) {
                                lastPct = pct;
                                runOnUiThread(() -> progress.setMessage("Downloading… " + pct + "%"));
                            }
                        }
                    }
                }
                runOnUiThread(() -> {
                    progress.dismiss();
                    installApk(f);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    progress.dismiss();
                    new AlertDialog.Builder(this)
                            .setMessage("The update couldn't be downloaded. Check your internet and try again later.")
                            .setPositiveButton("OK", null)
                            .show();
                });
            }
        }).start();
    }

    boolean canInstall() {
        return Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls();
    }

    void installApk(File f) {
        if (!canInstall()) {
            // Android 8+: the user must allow this app to install updates (only once)
            pendingApk = f;
            new AlertDialog.Builder(this)
                    .setTitle("One-time permission")
                    .setMessage("To install the update, turn on \"Allow from this source\" for Mohammed TV on the next screen, then come back.")
                    .setPositiveButton("OK", (d, w) -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception ex) {
                            try { startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); } catch (Exception ignored) { }
                        }
                    })
                    .show();
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            Uri uri;
            if (Build.VERSION.SDK_INT >= 24) {
                uri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                uri = Uri.fromFile(f);
            }
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ex) {
            new AlertDialog.Builder(this)
                    .setMessage("The update couldn't be opened on this device.")
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    // ---------- Protection: no VPN, no proxy, no sniffing apps ----------

    // True when the app is running inside a computer emulator (NoxPlayer, BlueStacks, LDPlayer, etc.)
    boolean isEmulator() {
        try {
            String fp = (Build.FINGERPRINT == null ? "" : Build.FINGERPRINT).toLowerCase();
            String model = (Build.MODEL == null ? "" : Build.MODEL).toLowerCase();
            String prod = (Build.PRODUCT == null ? "" : Build.PRODUCT).toLowerCase();
            String brand = (Build.BRAND == null ? "" : Build.BRAND).toLowerCase();
            String device = (Build.DEVICE == null ? "" : Build.DEVICE).toLowerCase();
            String manuf = (Build.MANUFACTURER == null ? "" : Build.MANUFACTURER).toLowerCase();
            String hw = (Build.HARDWARE == null ? "" : Build.HARDWARE).toLowerCase();
            String board = (Build.BOARD == null ? "" : Build.BOARD).toLowerCase();
            String all = fp + " " + model + " " + prod + " " + brand + " " + device + " " + manuf + " " + hw + " " + board;
            String[] marks = {"nox", "bluestacks", "bstk", "ldplayer", "ldmnq", "memu", "mumu", "andy",
                    "genymotion", "vbox", "virtualbox", "ttvm", "droid4x", "windroy", "koplayer", "smartgaga", "x86"};
            for (String m : marks) if (all.contains(m)) return true;
            if (fp.startsWith("generic") || fp.contains("vbox") || fp.contains("test-keys") && hw.contains("ranchu")) return true;
            if (hw.contains("goldfish") || hw.contains("ranchu") || hw.contains("vbox")) return true;
            if (manuf.contains("genymotion") || brand.startsWith("generic") && device.startsWith("generic")) return true;
            // these two files exist only inside emulators
            if (new java.io.File("/system/bin/nox-prop").exists()
                    || new java.io.File("/system/lib/libc_malloc_debug_qemu.so").exists()
                    || new java.io.File("/system/bin/ldinit").exists()
                    || new java.io.File("/system/bin/microvirtd").exists()) return true;
        } catch (Throwable ignored) { }
        return false;
    }

    String securityProblem() {
        if (isEmulator()) {
            return "Mohammed TV works on TVs and phones only.";
        }
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm != null && Build.VERSION.SDK_INT >= 23) {
                for (Network n : cm.getAllNetworks()) {
                    NetworkCapabilities c = cm.getNetworkCapabilities(n);
                    if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        return "Please turn off your VPN to watch Mohammed TV.";
                    }
                }
            }
        } catch (Exception ignored) { }
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String name = ni.getName();
                if (ni.isUp() && (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("tap"))) {
                    return "Please turn off your VPN to watch Mohammed TV.";
                }
            }
        } catch (Exception ignored) { }
        String proxy = System.getProperty("http.proxyHost");
        if (proxy != null && !proxy.trim().isEmpty()) {
            return "Please turn off the proxy in your Wi-Fi settings to watch Mohammed TV.";
        }
        PackageManager pm = getPackageManager();
        for (String pkg : SNIFFERS) {
            try {
                pm.getPackageInfo(pkg, 0);
                return "A capture, cloning or hacking app is installed on this device.\nUninstall it to watch Mohammed TV.";
            } catch (Exception ignored) { }
        }
        return null;
    }

    volatile boolean guardRunning = false;

    void guard() {
        if (guardRunning) return;
        guardRunning = true;
        new Thread(() -> {
            String problem = null;
            try { problem = securityProblem(); } catch (Throwable ignored) { }
            final String p = problem;
            runOnUiThread(() -> {
                guardRunning = false;
                if (!isFinishing()) applyGuard(p);
            });
        }).start();
    }

    void applyGuard(String problem) {
        if (problem != null) {
            stopVlc();
        if (player != null) player.stop();
            blocker.setText(problem);
            blocker.setVisibility(View.VISIBLE);
            blockedNow = true;
        } else if (blockedNow) {
            blockedNow = false;
            blocker.setVisibility(View.GONE);
            if (urls.isEmpty()) start();
            else tune(Math.max(current, 0));
        }
    }

    // ---------- Screen / lifecycle ----------

    void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (crashScreen) return;
        applyScreenFill();
        if (!urls.isEmpty()) schedulePrefetch(1000);
        h.removeCallbacks(guardLoop);
        h.postDelayed(guardLoop, 4000);
        h.removeCallbacks(freezeWatch);
        h.postDelayed(freezeWatch, 2000);
        guard();
        if (pendingApk != null && canInstall()) {
            File f = pendingApk;
            pendingApk = null;
            installApk(f);
        }
        if (licStarted) licenseGate();   // ask the server again when the app comes back
        if (player != null && current >= 0 && !blockedNow && licOk) {
            HlsInfo info = (current < urls.size() && isOwnHls(urls.get(current)))
                    ? hlsInfo.get(cleanUrl(urls.get(current))) : null;
            if (current != 0 && info != null) player.seekTo(liveStart(info)); // live (not channel 1)
            else player.seekToDefaultPosition();
            player.prepare();
            player.play();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (crashScreen) return;
        stopGrabber();
        stopPrefetch();
        h.removeCallbacks(guardLoop);
        h.removeCallbacks(freezeWatch);
        h.removeCallbacks(startCheck);
        if (player != null) player.stop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacks(sigTick);
        h.removeCallbacks(latTick);
        h.removeCallbacksAndMessages(null);
        try { stopVlc(); } catch (Throwable ignored) { }
        if (player != null) {
            player.release();
            player = null;
        }
        if (mediaCache != null) {
            try { mediaCache.release(); } catch (Throwable ignored) { }
            mediaCache = null;
        }
        if (sharedHiddenWv != null) {
            try {
                ViewGroup pr = (ViewGroup) sharedHiddenWv.getParent();
                if (pr != null) pr.removeView(sharedHiddenWv);
                sharedHiddenWv.destroy();
            } catch (Throwable ignored) { }
            sharedHiddenWv = null;
        }
    }

    int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
