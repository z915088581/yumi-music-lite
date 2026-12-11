package com.yumi.lite;

import android.os.Environment;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 运行日志（崩溃日志 + 同步检测记录）。
 * v163：优先写 App 私有目录（getFilesDir，任何车机都可写），外部目录作为副本。
 * 安卓4.4 车机上外部存储常不可写，原实现会导致日志全部丢失、无从诊断。
 */
public class YLog {

    private static final Object LOCK = new Object();
    private static String path;
    private static File internalFile;

    /** 启动时初始化（写内部私有目录，必成功） */
    public static void init(android.content.Context ctx) {
        try {
            internalFile = new File(ctx.getFilesDir(), "yumi_log.txt");
        } catch (Throwable t) {
        }
    }

    private static File logFile() {
        if (internalFile != null) return internalFile;
        if (path == null) {
            try {
                File dir = new File(Environment.getExternalStorageDirectory(), "YumiMusic");
                if (!dir.exists()) dir.mkdirs();
                path = new File(dir, "yumi_log.txt").getAbsolutePath();
            } catch (Exception e) {
                path = "/sdcard/YumiMusic/yumi_log.txt";
            }
        }
        return new File(path);
    }

    private static String filePath() {
        return logFile().getAbsolutePath();
    }

    /** 追加一行日志（带时间戳） */
    public static void log(String msg) {
        try {
            synchronized (LOCK) {
                SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
                String line = "[" + f.format(new Date()) + "] " + msg + "\n";
                FileOutputStream fos = new FileOutputStream(filePath(), true);
                OutputStreamWriter w = new OutputStreamWriter(fos, "UTF-8");
                w.write(line);
                w.flush();
                w.close();
                fos.close();
            }
        } catch (Exception e) { /* 日志失败不影响主流程 */ }
    }

    /** 读取日志全文（供设置页显示），超长截断 */
    public static String read() {
        try {
            File f = new File(filePath());
            if (!f.exists()) return "（暂无日志）";
            // v393：文件超过 30K 时读“最后 30K”，不再从头读到 30K 就停。
            // 旧逻辑把最新日志整段丢掉，诊断包里永远只能看到前一晚的记录。
            if (f.length() > 30000) {
                java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r");
                long start = f.length() - 30000;
                raf.seek(start);
                if (start > 0) raf.readLine(); // 丢掉被截断的半行
                byte[] buf = new byte[(int) (f.length() - raf.getFilePointer())];
                raf.readFully(buf);
                raf.close();
                String tail = new String(buf, "UTF-8");
                return "……（仅显示最近 30K 日志）\n" + tail;
            }
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(
                            new java.io.FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append("\n");
                if (sb.length() > 30000) {
                    sb.append("……（日志过长已截断）\n");
                    break;
                }
            }
            r.close();
            return sb.length() == 0 ? "（暂无日志）" : sb.toString();
        } catch (Exception e) {
            return "读取日志失败: " + e;
        }
    }

    /** 清空日志 */
    public static void clear() {
        try {
            synchronized (LOCK) {
                FileOutputStream fos = new FileOutputStream(filePath(), false);
                fos.write(("[" + new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date())
                        + "] 日志已清空\n").getBytes("UTF-8"));
                fos.close();
            }
        } catch (Exception e) { }
    }
}
