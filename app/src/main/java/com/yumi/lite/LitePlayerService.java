package com.yumi.lite;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;

import com.yumi.lite.model.Song;
import com.yumi.lite.store.RecentlyStore;

import java.io.File;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** 极简播放服务：队列、在线解析、本地缓存、通知栏媒体键。 */
public class LitePlayerService extends Service {
    public static final String ACTION_TOGGLE = "com.yumi.lite.TOGGLE";
    public static final String ACTION_NEXT = "com.yumi.lite.NEXT";
    public static final String ACTION_PREV = "com.yumi.lite.PREV";

    public static final int MODE_LIST = 0;
    public static final int MODE_SINGLE = 1;
    public static final int MODE_SHUFFLE = 2;

    public interface Listener {
        void onPlayerState();
    }

    private final IBinder binder = new LocalBinder();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Song> queue = new ArrayList<Song>();
    private final Random random = new Random();
    private SysPlayer player;
    private int index = -1;
    private int mode = MODE_LIST;
    private boolean loading;
    private volatile boolean resolving;
    private int session;
    private boolean prepared;
    private boolean playing;
    private int lastError;
    private String errorText = "";
    private Listener listener;
    private AudioManager audioManager;
    private boolean foreground;
    private int effectMode;

    public class LocalBinder extends Binder {
        public LitePlayerService getService() { return LitePlayerService.this; }
    }

    public void setListener(Listener l) {
        listener = l;
        notifyState();
    }

    public void playQueue(List<Song> songs, int start) {
        if (songs == null || songs.isEmpty()) return;
        queue.clear();
        queue.addAll(songs);
        if (start < 0 || start >= queue.size()) start = 0;
        playAt(start);
    }

    public void playAt(int i) {
        if (i < 0 || i >= queue.size()) return;
        index = i;
        final int my = i;
        final int mySession = ++session;
        resolving = true;
        loading = true;
        prepared = false;
        playing = false;
        lastError = 0;
        errorText = "";
        notifyState();
        releasePlayer();
        final Song song = queue.get(i);
        main.postDelayed(new Runnable() {
            public void run() {
                if (index == my && mySession == session && resolving) {
                    session++;
                    resolving = false;
                    loading = false;
                    prepared = false;
                    playing = false;
                    lastError = 3;
                    errorText = "该曲目在官方接口不可用（VIP/版权受限）";
                    notifyState();
                    updateNotification();
                }
            }
        }, 12000);
        new Thread(new Runnable() {
            public void run() {
                try {
                    String url;
                    File cache;
                    if (song.localPath != null && song.localPath.length() > 0) {
                        File local = new File(song.localPath);
                        if (!local.exists()) throw new Exception("本地文件不存在");
                        cache = local;
                        url = "";
                    } else {
                        url = SourceHub.play(song, 0);
                        if (url == null || url.length() == 0) throw new Exception("没有拿到播放地址");
                        cache = cacheFile(song);
                    }
                    resolving = false;
                    final String finalUrl = url;
                    final File finalCache = cache;
                    main.post(new Runnable() {
                        public void run() {
                            if (index != my || mySession != session) return;
                            player = new SysPlayer();
                            player.setEffect(effectMode);
                            player.setDurationHint(song.durationMs > 0 ? (int) song.durationMs : 0);
                            player.setListener(new SysPlayer.Listener() {
                                public void onPrepared() {
                                    loading = false;
                                    prepared = true;
                                    playing = true;
                                    notifyState();
                                    updateNotification();
                                    try { new RecentlyStore(LitePlayerService.this).record(song); } catch (Throwable ignored) { }
                                }
                                public void onCompletion() {
                                    playing = false;
                                    notifyState();
                                    if (mode == MODE_SINGLE) {
                                        seekTo(0);
                                        start();
                                    } else {
                                        next(true);
                                    }
                                }
                                public void onError() {
                                    loading = false;
                                    prepared = false;
                                    playing = false;
                                    lastError = 1;
                                    errorText = "这首歌暂时播不了";
                                    notifyState();
                                    updateNotification();
                                }
                            });
                            player.setSource(finalUrl, finalCache);
                            player.prepareAsync();
                        }
                    });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        public void run() {
                            if (index != my || mySession != session) return;
                            resolving = false;
                            loading = false;
                            prepared = false;
                            playing = false;
                            lastError = 2;
                            errorText = e.getMessage() == null ? "网络异常" : e.getMessage();
                            notifyState();
                        }
                    });
                }
            }
        }).start();
        ensureForeground();
    }

    private File cacheFile(Song s) throws Exception {
        File dir = new File(getCacheDir(), "stream");
        if (!dir.exists()) dir.mkdirs();
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] d = md.digest((s.source + "_" + s.playId()).getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return new File(dir, sb.toString() + ".mp3");
    }

    private void releasePlayer() {
        try { if (player != null) player.release(); } catch (Throwable ignored) { }
        player = null;
    }

    public void toggle() {
        if (player == null) {
            if (!queue.isEmpty()) playAt(index < 0 ? 0 : index);
            return;
        }
        if (playing) pause(); else start();
    }

    public void start() {
        if (player == null) return;
        player.start();
        playing = true;
        notifyState();
        updateNotification();
    }

    public void pause() {
        if (player == null) return;
        player.pause();
        playing = false;
        notifyState();
        updateNotification();
    }

    public void next(boolean auto) {
        if (queue.isEmpty()) return;
        if (mode == MODE_SHUFFLE && queue.size() > 1) {
            int n = index;
            while (n == index) n = random.nextInt(queue.size());
            playAt(n);
        } else {
            int n = index + 1;
            if (n >= queue.size()) n = 0;
            playAt(n);
        }
    }

    public void prev() {
        if (queue.isEmpty()) return;
        if (getPosition() > 3000) {
            seekTo(0);
            return;
        }
        int n = index - 1;
        if (n < 0) n = queue.size() - 1;
        playAt(n);
    }

    public void seekTo(int ms) {
        if (player != null) player.seekTo(Math.max(0, ms));
    }

    public int getPosition() {
        try { return player == null ? 0 : player.getCurrentPosition(); } catch (Throwable t) { return 0; }
    }

    public int getDuration() {
        try {
            int d = player == null ? 0 : player.getDuration();
            if (d <= 0 && getCurrent() != null) d = (int) getCurrent().durationMs;
            return Math.max(0, d);
        } catch (Throwable t) { return 0; }
    }

    public boolean isPlaying() { return playing; }
    public boolean isLoading() { return loading; }
    public boolean isResolving() { return resolving; }
    public boolean isPrepared() { return prepared; }
    public int getError() { return lastError; }
    public String getErrorText() { return errorText; }
    public int getMode() { return mode; }
    public int getIndex() { return index; }
    public int getEffect() { return effectMode; }

    public void setEffect(int n) {
        if (n < 0 || n > 7) n = 0;
        effectMode = n;
        if (player != null) {
            try { player.setEffect(n); } catch (Throwable ignored) { }
        }
        notifyState();
    }

    public Song getCurrent() { return index >= 0 && index < queue.size() ? queue.get(index) : null; }

    public List<Song> getQueue() { return new ArrayList<Song>(queue); }

    public void cycleMode() {
        mode = (mode + 1) % 3;
        notifyState();
        updateNotification();
    }

    public String modeName() {
        return mode == MODE_SINGLE ? "单曲循环" : mode == MODE_SHUFFLE ? "随机播放" : "列表循环";
    }

    private void notifyState() {
        final Listener l = listener;
        if (l == null) return;
        main.post(new Runnable() {
            public void run() { try { l.onPlayerState(); } catch (Throwable ignored) { } }
        });
    }

    @Override
    public void onCreate() {
        super.onCreate();
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        try {
            audioManager.registerMediaButtonEventReceiver(
                    new ComponentName(this, MediaButtonReceiver.class));
        } catch (Throwable ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        if (ACTION_TOGGLE.equals(a)) toggle();
        else if (ACTION_NEXT.equals(a)) next(false);
        else if (ACTION_PREV.equals(a)) prev();
        return START_STICKY;
    }

    private void ensureForeground() {
        if (foreground) {
            updateNotification();
            return;
        }
        try {
            startForeground(1001, buildNotification());
            foreground = true;
        } catch (Throwable ignored) { }
    }

    private void updateNotification() {
        if (!foreground) return;
        try {
            Notification n = buildNotification();
            ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                    .notify(1001, n);
        } catch (Throwable ignored) { }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, LiteActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder b = new Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_stat_note)
                .setContentTitle(getCurrent() == null ? "YUMI Lite" : safe(getCurrent().name))
                .setContentText(getCurrent() == null ? "轻一点，听得更久" : safe(getCurrent().artist))
                .setContentIntent(pi)
                .setOngoing(playing)
                .setOnlyAlertOnce(true);

        PendingIntent prev = PendingIntent.getService(this, 11,
                new Intent(this, LitePlayerService.class).setAction(ACTION_PREV), 0);
        PendingIntent next = PendingIntent.getService(this, 12,
                new Intent(this, LitePlayerService.class).setAction(ACTION_NEXT), 0);
        PendingIntent toggle = PendingIntent.getService(this, 13,
                new Intent(this, LitePlayerService.class).setAction(ACTION_TOGGLE), 0);
        b.addAction(android.R.drawable.ic_media_previous, "上一首", prev);
        b.addAction(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                playing ? "暂停" : "播放", toggle);
        b.addAction(android.R.drawable.ic_media_next, "下一首", next);
        return b.build();
    }

    private String safe(String s) { return s == null ? "" : s; }

    @Override
    public IBinder onBind(Intent intent) { return binder; }

    @Override
    public void onDestroy() {
        try {
            if (audioManager != null) audioManager.registerMediaButtonEventReceiver((ComponentName) null);
        } catch (Throwable ignored) { }
        releasePlayer();
        if (foreground) {
            try { stopForeground(true); } catch (Throwable ignored) { }
        }
        super.onDestroy();
    }
}
