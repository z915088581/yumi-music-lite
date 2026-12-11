package com.yumi.lite;

import com.yumi.lite.model.Song;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * 推荐页数据：只取网易云公开歌单/榜单，不依赖登录。
 * 网络失败时由页面显示重试入口，不把整页推荐区做成空白。
 */
public final class LiteRecommend {

    public static final String OFFICIAL = "https://music.163.com";
    public static final String FALLBACK = "https://splayer-music.pages.dev";

    public static class Catalog {
        public long id;
        public String name = "";
        public String desc = "";
        public String picUrl = "";
        public int trackCount;
    }

    private LiteRecommend() { }

    public static List<Catalog> hotPlaylists(int limit) throws Exception {
        Exception last = null;
        try {
            String json = Http.getOfficialFast(OFFICIAL + "/api/playlist/list?order=hot&limit=" + limit, 9000);
            List<Catalog> list = parseCatalog(json);
            if (!list.isEmpty()) return list;
        } catch (Exception e) {
            last = e;
        }
        try {
            String json = Http.getStringFast(FALLBACK + "/api/netease/top/playlist?order=hot&limit=" + limit, 9000);
            List<Catalog> list = parseCatalog(json);
            if (!list.isEmpty()) return list;
        } catch (Exception e) {
            last = e;
        }
        throw last == null ? new Exception("推荐没有返回内容") : last;
    }

    public static List<Song> playlistSongs(long id) throws Exception {
        Exception last = null;
        try {
            String json = Http.getOfficialFast(OFFICIAL + "/api/v6/playlist/detail?id=" + id + "&n=1000", 10000);
            List<Song> list = parseSongs(json);
            if (!list.isEmpty()) return list;
        } catch (Exception e) {
            last = e;
        }
        try {
            String json = Http.getStringFast(FALLBACK + "/api/netease/playlist/detail?id=" + id, 10000);
            List<Song> list = parseSongs(json);
            if (!list.isEmpty()) return list;
        } catch (Exception e) {
            last = e;
        }
        throw last == null ? new Exception("歌单没有歌曲") : last;
    }

    public static List<Song> topSongs() throws Exception {
        return playlistSongs(3778678L);
    }

    private static List<Catalog> parseCatalog(String text) throws Exception {
        List<Catalog> out = new ArrayList<Catalog>();
        JSONObject root = new JSONObject(text);
        JSONArray arr = root.optJSONArray("playlists");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Catalog c = new Catalog();
            c.id = o.optLong("id");
            c.name = o.optString("name", "");
            JSONObject creator = o.optJSONObject("creator");
            String nick = creator == null ? "" : creator.optString("nickname", "");
            c.trackCount = o.optInt("trackCount", 0);
            c.desc = nick.length() == 0 ? (c.trackCount + " 首")
                    : (nick + " · " + c.trackCount + " 首");
            c.picUrl = https(o.optString("coverImgUrl", ""));
            if (c.id != 0 && c.name.length() > 0) out.add(c);
        }
        return out;
    }

    private static List<Song> parseSongs(String text) throws Exception {
        List<Song> out = new ArrayList<Song>();
        JSONObject root = new JSONObject(text);
        JSONObject pl = root.optJSONObject("playlist");
        JSONArray tracks = pl == null ? null : pl.optJSONArray("tracks");
        if (tracks == null) return out;
        for (int i = 0; i < tracks.length(); i++) {
            JSONObject o = tracks.optJSONObject(i);
            if (o == null) continue;
            long id = o.optLong("id");
            if (id == 0) continue;
            Song s = new Song();
            s.source = "netease";
            s.id = id;
            s.sid = String.valueOf(id);
            s.name = o.optString("name", "");
            s.artist = artists(o.optJSONArray("ar"));
            JSONObject al = o.optJSONObject("al");
            if (al == null) al = o.optJSONObject("album");
            if (al != null) {
                s.album = al.optString("name", "");
                s.picUrl = https(al.optString("picUrl", ""));
            }
            s.durationMs = o.optLong("dt", 0);
            if (s.durationMs <= 0) s.durationMs = o.optLong("duration", 0);
            if (s.name.length() > 0) out.add(s);
        }
        return out;
    }

    private static String artists(JSONArray arr) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String n = o.optString("name", "");
            if (n.length() == 0) continue;
            if (sb.length() > 0) sb.append(" / ");
            sb.append(n);
        }
        return sb.toString();
    }

    private static String https(String u) {
        if (u == null) return "";
        if (u.startsWith("http://")) return "https://" + u.substring(7);
        return u;
    }

    public static String enc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, "UTF-8"); }
        catch (Exception e) { return ""; }
    }
}
