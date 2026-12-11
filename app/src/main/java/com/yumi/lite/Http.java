package com.yumi.lite;
import com.yumi.lite.model.*;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URL;
import java.security.cert.X509Certificate;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;

/**
 * 纯 HttpURLConnection 封装（无第三方库），兼容 Android 4.2。
 * 关键：Android 4.2 默认只启用 TLSv1.0/1.1，连 Cloudflare（要求 TLS1.2）会握手失败，
 * 这里显式启用 TLSv1.2（OpenSSL 1.0.1 支持，仅默认未开）。
 */
public class Http {

    private static final String UA = "Mozilla/5.0 (Linux; Android 4.2; YumiMusic) AppleWebKit/537.36 Chrome/130 Mobile";

    private static SSLSocketFactory tls12Factory;
    private static boolean tls12Failed = false;

    private static final X509TrustManager TRUST_ALL = new X509TrustManager() {
        public void checkClientTrusted(X509Certificate[] c, String a) {}
        public void checkServerTrusted(X509Certificate[] c, String a) {}
        public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    };

    private static synchronized SSLSocketFactory tls12() {
        if (tls12Factory != null) return tls12Factory;
        if (tls12Failed) return null;
        try {
            // 安卓 4.2 (API 17) 不一定支持 SSLContext.getInstance("TLSv1.2")，
            // 优先 TLSv1.2 context，失败再退回默认 TLS；两种都在 socket 层显式开协议。
            SSLContext sc;
            try {
                sc = SSLContext.getInstance("TLSv1.2");
            } catch (Exception e) {
                sc = SSLContext.getInstance("TLS");
            }
            sc.init(null, new X509TrustManager[]{TRUST_ALL},
                    new java.security.SecureRandom());
            final SSLSocketFactory base = sc.getSocketFactory();
            tls12Factory = new SSLSocketFactory() {
                private SSLSocket cfg(SSLSocket s) {
                    // 老 ROM 默认只启用部分套件；先把系统支持的全部打开，避免服务端只给
                    // ECDHE-ECDSA-GCM 时握手失败（云账号 SSLHandshakeException 的根因之一）。
                    try {
                        s.setEnabledCipherSuites(s.getSupportedCipherSuites());
                    } catch (Exception e) { }
                    try {
                        s.setEnabledProtocols(new String[]{"TLSv1.2", "TLSv1.1", "TLSv1"});
                    } catch (Exception e) { }
                    return s;
                }
                public Socket createSocket(Socket s, String h, int p, boolean a)
                        throws java.io.IOException {
                    return cfg((SSLSocket) base.createSocket(s, h, p, a));
                }
                public Socket createSocket(String h, int p) throws java.io.IOException {
                    return cfg((SSLSocket) base.createSocket(h, p));
                }
                public Socket createSocket(String h, int p, java.net.InetAddress lh, int lp)
                        throws java.io.IOException {
                    return cfg((SSLSocket) base.createSocket(h, p, lh, lp));
                }
                public Socket createSocket(java.net.InetAddress h, int p)
                        throws java.io.IOException {
                    return cfg((SSLSocket) base.createSocket(h, p));
                }
                public Socket createSocket(java.net.InetAddress h, int p,
                        java.net.InetAddress lh, int lp) throws java.io.IOException {
                    return cfg((SSLSocket) base.createSocket(h, p, lh, lp));
                }
                public String[] getDefaultCipherSuites() { return base.getDefaultCipherSuites(); }
                public String[] getSupportedCipherSuites() { return base.getSupportedCipherSuites(); }
            };
        } catch (Exception e) {
            tls12Failed = true;
            tls12Factory = null;
        }
        return tls12Factory;
    }

    static void applyTls(HttpURLConnection conn) {
        if (!(conn instanceof HttpsURLConnection)) return;
        HttpsURLConnection h = (HttpsURLConnection) conn;
        // 优先 TLSv1.2 + 信任所有证书（部分官方 CDN 仍用自签证书，
        // 安卓 4.2 默认只开 TLS1.0 且系统 CA 旧，必须显式开启并放宽证书）
        SSLSocketFactory f = tls12();
        if (f != null) {
            h.setSSLSocketFactory(f);
            h.setHostnameVerifier(new HostnameVerifier() {
                public boolean verify(String host, SSLSession session) {
                    return true;
                }
            });
            return;
        }
        // 极老设备无 TLSv1.2 → 回退默认 TLS + 信任所有
        try {
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, new X509TrustManager[]{TRUST_ALL},
                    new java.security.SecureRandom());
            h.setSSLSocketFactory(sc.getSocketFactory());
            h.setHostnameVerifier(new HostnameVerifier() {
                public boolean verify(String host, SSLSession session) {
                    return true;
                }
            });
        } catch (Exception e) {
        }
    }

    public static String getString(String urlStr) throws Exception {
        return request(urlStr, "GET", null, false, null);
    }

    /** v387：带 Referer 的 GET（QQ 音乐歌单接口需要 y.qq.com 来源头）。 */
    public static String getWithReferer(String urlStr, String referer) throws Exception {
        return request(urlStr, "GET", null, false, referer);
    }

    /** 官方接口 GET（带 music.163.com 来源头，绕过风控） */
    public static String getOfficial(String urlStr) throws Exception {
        return request(urlStr, "GET", null, true, null);
    }

    /** 官方接口 POST（表单体，网易云音源/搜索用） */
    public static String postOfficial(String urlStr, String formBody) throws Exception {
        return request(urlStr, "POST", formBody, true, null);
    }

    /** v393：播放取链专用的短超时单次 POST。官方接口在弱网/风控下会拖 25 秒×2，
     *  首点 VIP 歌不能等这么久；这里只给 4.5 秒连接 + 5.5 秒读取，失败立刻跨源回退。 */
    public static String postOfficialFast(String urlStr, String formBody, int timeoutMs)
            throws Exception {
        return requestOnce(urlStr, "POST", formBody, true, null, timeoutMs, timeoutMs + 1000);
    }

    /** v400：短超时官方 GET（多源搜索并发用，避免单源拖死整次搜索） */
    public static String getOfficialFast(String urlStr, int timeoutMs) throws Exception {
        return requestOnce(urlStr, "GET", null, true, null, timeoutMs, timeoutMs);
    }

    /** v400：短超时带来源头 GET（酷我/QQ/酷狗公开接口） */
    public static String getFastWithReferer(String urlStr, String referer, int timeoutMs)
            throws Exception {
        return requestOnce(urlStr, "GET", null, false, referer, timeoutMs, timeoutMs);
    }

    /** v400：短超时 JSON POST（QQ vkey） */
    public static String postFastJson(String urlStr, String body, String referer, int timeoutMs)
            throws Exception {
        return requestOnce(urlStr, "POST", body, false, referer, timeoutMs, timeoutMs);
    }

    /** v354：JSON PUT（云账号/主题目录写回） */
    public static String putJson(String urlStr, String jsonBody) throws Exception {
        return request(urlStr, "PUT", jsonBody, false, null);
    }

    /** v363：JSON POST（MIYO 资料/广场/好友/私信） */
    public static String postJson(String urlStr, String jsonBody) throws Exception {
        return request(urlStr, "POST", jsonBody, false, null);
    }

    /** v391：短超时单次 GET。官方接口不能拖住播放线程，失败就快速换下一源。 */
    public static String getStringFast(String urlStr, int timeoutMs) throws Exception {
        return requestOnce(urlStr, "GET", null, false, null,
                timeoutMs, timeoutMs);
    }

    /** 通用请求：失败自动重试一次（车机 WiFi 弱/首次握手慢时，重试能救回大半请求） */
    private static String request(String urlStr, String method, String body, boolean official)
            throws Exception {
        return request(urlStr, method, body, official, null);
    }

    private static String request(String urlStr, String method, String body, boolean official,
                                  String referer) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return requestOnce(urlStr, method, body, official, referer);
            } catch (Exception e) {
                last = e;
                YLog.log("请求失败(" + (attempt + 1) + "/2) " + e.getClass().getSimpleName()
                        + " " + (urlStr != null && urlStr.length() > 80
                        ? urlStr.substring(0, 80) : urlStr));
                if (attempt == 0) {
                    try { Thread.sleep(600); } catch (InterruptedException ig) { }
                }
            }
        }
        throw last != null ? last : new Exception("request failed");
    }

    private static String requestOnce(String urlStr, String method, String body, boolean official)
            throws Exception {
        return requestOnce(urlStr, method, body, official, null);
    }

    private static String requestOnce(String urlStr, String method, String body, boolean official,
                                      String referer) throws Exception {
        return requestOnce(urlStr, method, body, official, referer, 15000, 25000);
    }

    private static String requestOnce(String urlStr, String method, String body, boolean official,
                                      String referer, int connectMs, int readMs) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setRequestMethod(method);
            conn.setUseCaches(false);
            conn.setRequestProperty("User-Agent", UA);
            if (referer != null && referer.length() > 0)
                conn.setRequestProperty("Referer", referer);
            conn.setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate");
            conn.setRequestProperty("Pragma", "no-cache");
            if (official) {
                // 网易云官方接口：完整浏览器头降低风控（列表类接口对无头请求更敏感）
                conn.setRequestProperty("Referer", "https://music.163.com/");
                conn.setRequestProperty("Accept", "application/json, text/plain, */*");
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.8,en;q=0.6");
                conn.setRequestProperty("X-Requested-With", "XMLHttpRequest");
                conn.setRequestProperty("Cookie", "NMTID=00O0000000000000000000000000000000; os=pc; appver=2.9.7");
            }
            conn.setInstanceFollowRedirects(true);
            applyTls(conn);
            if (("POST".equals(method) || "PUT".equals(method)) && body != null) {
                conn.setDoOutput(true);
                String ct = (body.trim().startsWith("{") || "PUT".equals(method))
                        ? "application/json; charset=utf-8"
                        : "application/x-www-form-urlencoded";
                conn.setRequestProperty("Content-Type", ct);
                java.io.OutputStream os = conn.getOutputStream();
                os.write(body.getBytes("UTF-8"));
                os.flush();
                os.close();
            }
            InputStream is = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            is.close();
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 测速：连接并读取首个字节耗时（毫秒），失败返回 -1 */
    public static long pingMs(String urlStr, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", UA);
            conn.setInstanceFollowRedirects(true);
            applyTls(conn);
            long t0 = System.currentTimeMillis();
            InputStream is = conn.getInputStream();
            int b = is.read();
            is.close();
            return (b == -1) ? -1 : (System.currentTimeMillis() - t0);
        } catch (Exception e) {
            return -1;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static Bitmap getBitmap(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", UA);
            conn.setInstanceFollowRedirects(true);
            applyTls(conn);

            InputStream is = conn.getInputStream();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            is.close();
            byte[] data = bos.toByteArray();
            if (data.length == 0) return null;

            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            // v163 封面降采样；v274 从 320 提到 640：大播放页圆盘封面实际显示到 240dp，
            // 在 3x 屏上需要约 720px，320px 被放大后会明显发糊。
            int maxSide = Math.max(o.outWidth, o.outHeight);
            int sample = 1;
            while (maxSide > 0 && (maxSide / sample) > 640) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
