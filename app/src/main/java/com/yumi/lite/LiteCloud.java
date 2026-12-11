package com.yumi.lite;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.yumi.lite.model.Song;
import com.yumi.lite.store.FavoritesStore;
import com.yumi.lite.store.RecentlyStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 云同步薄封装：复用 YUMI 的 8 位账号与加密快照，只处理收藏/歌单/最近。 */
public final class LiteCloud {
    public interface Callback {
        void done(boolean ok, String message);
    }

    private static final String PREFS = "yumi_lite_cloud";
    private static final String KEY_ID = "id";
    private static final String KEY_PWD = "pwd";
    private static final String KEY_NICK = "nick";
    private static final Handler UI = new Handler(Looper.getMainLooper());

    private LiteCloud() { }

    public static String id(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ID, "");
    }

    public static String nick(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_NICK, "");
    }

    public static boolean loggedIn(Context c) {
        return id(c).length() > 0;
    }

    public static void logout(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply();
    }

    private static void saveSession(Context c, String id, String pwd, String nick) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_ID, id).putString(KEY_PWD, pwd)
                .putString(KEY_NICK, nick).apply();
    }

    public static void login(final Context ctx, final String id, final String pwd,
                             final Callback cb) {
        new Thread(new Runnable() {
            public void run() {
                CloudAccount.attach(ctx);
                CloudAccount.Result r = CloudAccount.login(ctx, id, pwd);
                if (!r.isOk()) {
                    done(cb, false, r.message.length() == 0 ? "登录失败" : r.message);
                    return;
                }
                saveSession(ctx, r.id, pwd, r.nick);
                String msg = doSync(ctx, r.id, pwd);
                done(cb, true, msg);
            }
        }).start();
    }

    public static void register(final Context ctx, final String nick, final String pwd,
                                final Callback cb) {
        new Thread(new Runnable() {
            public void run() {
                CloudAccount.attach(ctx);
                JSONObject snap = CloudAccount.localSnapshot(ctx, "");
                CloudAccount.Result r = CloudAccount.register(ctx, nick, pwd, snap);
                if (!r.isOk()) {
                    done(cb, false, r.message.length() == 0 ? "注册失败" : r.message);
                    return;
                }
                saveSession(ctx, r.id, pwd, r.nick);
                done(cb, true, "已创建云账号，ID " + r.id);
            }
        }).start();
    }

    public static void sync(final Context ctx, final Callback cb) {
        final String id = id(ctx);
        final String pwd = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PWD, "");
        if (id.length() == 0 || pwd.length() == 0) {
            done(cb, false, "请先登录云账号");
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                String msg = doSync(ctx, id, pwd);
                done(cb, !msg.startsWith("同步失败"), msg);
            }
        }).start();
    }

    private static String doSync(Context ctx, String id, String pwd) {
        try {
            CloudAccount.attach(ctx);
            CloudAccount.Result pull = CloudAccount.pull(id, pwd);
            if (!pull.isOk()) {
                return "同步失败：" + (pull.message.length() == 0 ? pull.status : pull.message);
            }
            JSONObject local = CloudAccount.localSnapshot(ctx, id);
            JSONObject merged = CloudAccount.mergeSnapshots(local, pull.account);
            apply(ctx, merged);
            CloudAccount.Result push = CloudAccount.push(id, pwd, merged);
            if (!push.isOk()) {
                return "同步失败：" + (push.message.length() == 0 ? push.status : push.message);
            }
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            sp.edit().putString(KEY_NICK, merged.optString("nick", sp.getString(KEY_NICK, ""))).apply();
            return "云同步完成";
        } catch (Throwable t) {
            return "同步失败：" + t.getClass().getSimpleName();
        }
    }

    public static void apply(Context ctx, JSONObject snap) {
        if (snap == null) return;
        new FavoritesStore(ctx).replaceAll(parseSongs(snap.optString("fav", "")));
        new RecentlyStore(ctx).replaceAll(parseSongs(snap.optString("recent", "")));
        CloudAccount.applyPlaylistPayload(ctx,
                snap.optString("playlists", ""),
                snap.optString("plData", "{}"),
                snap.optString("plCovers", "{}"));
        String id = snap.optString("id", id(ctx));
        if (id.length() > 0) {
            ctx.getSharedPreferences("yumi_acct_" + id, Context.MODE_PRIVATE).edit()
                    .putString("nick", snap.optString("nick", ""))
                    .putString("avatar", snap.optString("avatar", ""))
                    .apply();
        }
    }

    private static List<Song> parseSongs(String raw) {
        List<Song> out = new ArrayList<Song>();
        if (raw == null || raw.trim().length() == 0) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Song s = new Song();
                s.id = o.optLong("id");
                s.source = o.optString("source", "netease");
                s.sid = o.optString("sid", "");
                s.name = o.optString("name", "");
                s.artist = o.optString("artist", "");
                s.album = o.optString("album", "");
                s.picUrl = o.optString("picUrl", "");
                s.durationMs = o.optLong("dt", 0);
                s.localPath = o.optString("local", "");
                s.forceUnlock = o.optBoolean("force", false);
                s.addedAt = o.optLong("at", 0);
                out.add(s);
            }
        } catch (Throwable ignored) { }
        return out;
    }

    private static void done(final Callback cb, final boolean ok, final String msg) {
        UI.post(new Runnable() {
            public void run() { if (cb != null) cb.done(ok, msg); }
        });
    }
}
