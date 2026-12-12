package com.yumi.lite;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Lite 自己的更新器：读仓库里的 update.json，下载 APK 并调系统安装器。
 * 不依赖完整版的更新清单，避免把 Lite 更新成 yumi.music。
 */
public final class LiteUpdate {

    public static final String MANIFEST =
            "https://cdn.jsdelivr.net/gh/z915088581/yumi-music-lite@master/stable.json";
    public static final String MANIFEST_ALT =
            "https://raw.githubusercontent.com/z915088581/yumi-music-lite/master/stable.json";
    public static final String MANIFEST_GITHUB =
            "https://github.com/z915088581/yumi-music-lite/raw/master/stable.json";
    private static final String APK_NAME = "yumi-lite-update.apk";

    public interface CheckCallback {
        void onResult(Info info, String error);
    }

    public interface DownloadCallback {
        void onProgress(int percent, long done, long total);
        void onDone(File apk);
        void onError(String message);
    }

    public static class Info {
        public int versionCode;
        public String versionName = "";
        public String url = "";
        public long size = -1;
        public String md5 = "";
        public String notes = "";
    }

    private LiteUpdate() { }

    public static String currentLabel() { return BuildConfig.VERSION_NAME; }

    public static boolean isNewer(Info info) {
        return info != null && info.versionCode > BuildConfig.VERSION_CODE;
    }

    public static void check(final CheckCallback cb) {
        new Thread(new Runnable() {
            public void run() {
                Info best = null;
                String err = null;
                String[] urls = {MANIFEST_GITHUB, MANIFEST_ALT, MANIFEST};
                String bust = "?t=" + System.currentTimeMillis();
                for (int i = 0; i < urls.length; i++) {
                    try {
                        String text = Http.getStringFast(urls[i] + bust, 7000);
                        Info info = parse(text);
                        if (info != null && info.url.length() > 0
                                && (best == null || info.versionCode > best.versionCode)) {
                            best = info;
                        }
                    } catch (Throwable t) {
                        err = t.getClass().getSimpleName();
                    }
                }
                if (best == null) {
                    cb.onResult(null, err == null ? "更新清单没有内容" : err);
                } else {
                    cb.onResult(best, null);
                }
            }
        }, "yumi-lite-update-check").start();
    }

    private static Info parse(String text) throws Exception {
        JSONObject o = new JSONObject(text);
        Info info = new Info();
        info.versionCode = o.optInt("versionCode", 0);
        info.versionName = o.optString("versionName", "");
        info.url = o.optString("url", "");
        info.size = o.optLong("size", -1);
        info.md5 = o.optString("md5", "");
        info.notes = o.optString("notes", "");
        if (info.url.startsWith("http://")) info.url = "https://" + info.url.substring(7);
        return info;
    }

    public static File apkFile(Context c) {
        File dir = c.getExternalFilesDir("update");
        if (dir == null) dir = c.getFilesDir();
        if (dir != null && !dir.exists()) dir.mkdirs();
        return new File(dir, APK_NAME);
    }

    public static void download(final Context ctx, final Info info, final DownloadCallback cb) {
        new Thread(new Runnable() {
            public void run() {
                File out = apkFile(ctx);
                HttpURLConnection conn = null;
                InputStream in = null;
                FileOutputStream fos = null;
                try {
                    if (out.exists() && !out.delete()) {
                        out = new File(out.getParentFile(), "yumi-lite-update-tmp.apk");
                    }
                    conn = (HttpURLConnection) new URL(info.url).openConnection();
                    Http.applyTls(conn);
                    conn.setConnectTimeout(12000);
                    conn.setReadTimeout(20000);
                    conn.setInstanceFollowRedirects(true);
                    int code = conn.getResponseCode();
                    if (code != 200) throw new Exception("下载失败，HTTP " + code);
                    long total = info.size > 0 ? info.size : conn.getContentLength();
                    in = conn.getInputStream();
                    fos = new FileOutputStream(out);
                    byte[] buf = new byte[8192];
                    long done = 0;
                    int n, last = -1;
                    while ((n = in.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                        done += n;
                        int pct = total > 0 ? (int) (done * 100 / total) : -1;
                        if (pct != last) {
                            last = pct;
                            cb.onProgress(pct, done, total);
                        }
                    }
                    fos.flush();
                    fos.close();
                    fos = null;
                    if (total > 0 && done < total - 4096) {
                        throw new Exception("下载不完整 " + done + "/" + total);
                    }
                    if (out.length() <= 0) throw new Exception("下载到 0 字节");
                    if (info.md5 != null && info.md5.length() == 32 && !info.md5.equalsIgnoreCase(md5(out))) {
                        throw new Exception("MD5 校验失败");
                    }
                    out.setReadable(true, false);
                    cb.onDone(out);
                } catch (Throwable t) {
                    if (fos != null) try { fos.close(); } catch (Throwable ig) { }
                    if (out.exists() && out.length() > 0) out.delete();
                    cb.onError(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                } finally {
                    if (in != null) try { in.close(); } catch (Throwable ig) { }
                    if (conn != null) conn.disconnect();
                }
            }
        }, "yumi-lite-update-download").start();
    }

    private static String md5(File f) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
            in.close();
            StringBuilder sb = new StringBuilder();
            byte[] d = md.digest();
            for (int i = 0; i < d.length; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    public static String verifyApk(Context ctx, File apk) {
        try {
            if (apk == null || !apk.exists() || apk.length() <= 0) return "安装包不存在或为空";
            PackageManager pm = ctx.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                    PackageManager.GET_SIGNATURES);
            if (pi == null) return "安装包解析失败";
            if (!ctx.getPackageName().equals(pi.packageName)) {
                return "包名不匹配：" + pi.packageName;
            }
            PackageInfo self = pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_SIGNATURES);
            if (self.signatures != null && pi.signatures != null
                    && self.signatures.length > 0 && pi.signatures.length > 0) {
                String a = self.signatures[0].toCharsString();
                String b = pi.signatures[0].toCharsString();
                if (a != null && b != null && !a.equals(b)) return "签名不一致，已阻止安装";
            }
            return null;
        } catch (Throwable t) {
            return "安装包校验失败：" + t.getClass().getSimpleName();
        }
    }

    public static String install(Activity a, File apk) {
        if (apk == null || !apk.exists()) return "安装包不存在";
        if (Build.VERSION.SDK_INT < 24) return installLegacy(a, apk);

        Uri uri = LiteApkProvider.uriFor(apk);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        try { i.setClipData(android.content.ClipData.newRawUri("", uri)); } catch (Throwable ig) { }
        try {
            java.util.List<android.content.pm.ResolveInfo> list =
                    a.getPackageManager().queryIntentActivities(i, 0);
            if (list != null) {
                for (int k = 0; k < list.size(); k++) {
                    try {
                        a.grantUriPermission(list.get(k).activityInfo.packageName, uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (Throwable ig) { }
                }
            }
        } catch (Throwable ig) { }
        try {
            a.startActivity(i);
            return null;
        } catch (Throwable t) {
            return t.getClass().getSimpleName();
        }
    }

    private static String installLegacy(Activity a, File apk) {
        File use = apk;
        String pub = copyToDownloads(a, apk, APK_NAME);
        if (pub != null) use = new File(pub);
        else try { use.setReadable(true, false); } catch (Throwable ig) { }
        Intent i = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.setDataAndType(Uri.fromFile(use), "application/vnd.android.package-archive");
        try {
            a.startActivity(i);
            return null;
        } catch (Throwable t) {
            return t.getClass().getSimpleName();
        }
    }

    public static String copyToDownloads(Context ctx, File src, String name) {
        java.io.FileInputStream in = null;
        FileOutputStream out = null;
        try {
            File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) return null;
            if (!dir.exists() && !dir.mkdirs()) return null;
            File dst = new File(dir, name);
            in = new java.io.FileInputStream(src);
            out = new FileOutputStream(dst);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            out.flush();
            dst.setReadable(true, false);
            return dst.getAbsolutePath();
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ig) { }
            if (out != null) try { out.close(); } catch (Throwable ig) { }
        }
    }

    public static void openInstallSettings(Activity a) {
        try {
            Intent i = new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES");
            i.setData(Uri.parse("package:" + a.getPackageName()));
            a.startActivity(i);
        } catch (Throwable t) {
            try { a.startActivity(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)); }
            catch (Throwable ig) { }
        }
    }
}
