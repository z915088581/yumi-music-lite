package com.yumi.lite;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 小封面加载器：内存 + 磁盘缓存，失败时永远给音符占位，不出现纯黑块。 */
public final class LiteArt {
    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(48) {
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler UI = new Handler(Looper.getMainLooper());

    private LiteArt() { }

    public static void load(final ImageView iv, final String url, final int sizePx, final int radiusPx) {
        final String key = (url == null ? "" : url) + "@" + sizePx + "r" + radiusPx;
        iv.setTag(key);
        Bitmap cached = MEM.get(key);
        if (cached != null) {
            iv.setImageBitmap(cached);
            return;
        }
        iv.setImageBitmap(LiteKit.placeholder(iv.getContext(), sizePx));
        if (url == null || url.length() == 0) return;
        POOL.execute(new Runnable() {
            public void run() {
                Bitmap bm = null;
                try {
                    File f = cacheFile(iv.getContext(), url + "@" + sizePx);
                    if (f.exists() && f.length() > 1024) {
                        bm = BitmapFactory.decodeFile(f.getAbsolutePath());
                    }
                    if (bm == null) {
                        bm = download(url, sizePx);
                        if (bm != null) write(f, bm);
                    }
                } catch (Throwable ignored) { }
                if (bm == null) return;
                final Bitmap out = radiusPx > 0 ? LiteKit.roundedBitmap(bm, radiusPx) : bm;
                MEM.put(key, out);
                UI.post(new Runnable() {
                    public void run() {
                        if (key.equals(iv.getTag())) iv.setImageBitmap(out);
                    }
                });
            }
        });
    }

    private static Bitmap download(String url, int size) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(20000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 4.2; YUMI Lite)");
        InputStream in = conn.getInputStream();
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeStream(in, null, o);
        in.close();
        conn.disconnect();
        int sample = 1;
        while (o.outWidth / (sample * 2) >= size && o.outHeight / (sample * 2) >= size) sample *= 2;
        conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(20000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 4.2; YUMI Lite)");
        in = conn.getInputStream();
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        o2.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap bm = BitmapFactory.decodeStream(in, null, o2);
        in.close();
        conn.disconnect();
        return bm;
    }

    private static File cacheFile(Context c, String key) throws Exception {
        File dir = new File(c.getCacheDir(), "art");
        if (!dir.exists()) dir.mkdirs();
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] d = md.digest(key.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return new File(dir, sb.toString());
    }

    private static void write(File f, Bitmap bm) {
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(f);
            bm.compress(Bitmap.CompressFormat.JPEG, 88, out);
        } catch (Throwable ignored) {
        } finally {
            try { if (out != null) out.close(); } catch (Throwable ignored) { }
        }
    }
}
