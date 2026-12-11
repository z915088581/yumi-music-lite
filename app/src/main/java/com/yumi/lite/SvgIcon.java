package com.yumi.lite;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 运行时 SVG 图标渲染：读 assets 下的 .svg，按 SVG 规范解析 viewBox / fill / stroke /
 * stroke-width / fill-rule，再用 Canvas 矢量绘制成位图。
 *
 * 支持三种常见写法：
 *  1) 根元素 fill="none" + stroke + stroke-width（Lucide / Heroicons / Tabler 线描）
 *  2) 根元素 fill="currentColor" / 具体色（Phosphor / Material 实心）
 *  3) path 自带 fill / stroke 覆盖根元素
 * 不依赖 VectorDrawable，compileSdk 17 也能跑。
 */
public class SvgIcon {

    public static class Spec {
        public String d;
        public boolean fill;
        public boolean stroke;
        public boolean evenOdd;
        public float strokeWidth;
    }

    private static class Parsed {
        float x, y, w, h;
        List<Spec> list;
    }

    private static final Map<String, Parsed> PARSED = new HashMap<String, Parsed>();
    private static final Map<String, Bitmap> CACHE = new HashMap<String, Bitmap>();
    private static final int CACHE_MAX = 48;

    private static final Pattern SVG_TAG = Pattern.compile("<svg([^>]*)>");
    private static final Pattern PATH_TAG = Pattern.compile("<path([^>]*)/?>");
    private static final Pattern ATTR_D = Pattern.compile("d\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern ATTR_FILL = Pattern.compile("\\bfill\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern ATTR_STROKE = Pattern.compile("\\bstroke\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern ATTR_STROKE_W = Pattern.compile("\\bstroke-width\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern ATTR_RULE = Pattern.compile("\\bfill-rule\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern ATTR_VB = Pattern.compile("\\bviewBox\\s*=\\s*\"([^\"]*)\"");

    private static String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
        in.close();
        return sb.toString();
    }

    private static String attr(String attrs, Pattern p) {
        if (attrs == null) return null;
        Matcher m = p.matcher(attrs);
        return m.find() ? m.group(1).trim() : null;
    }

    /** 取字符串开头的数字（兼容 "2px" / "2.5" / "-960"） */
    private static float num(String v, float def) {
        if (v == null) return def;
        int i = 0, len = v.length();
        while (i < len && !(v.charAt(i) >= '0' && v.charAt(i) <= '9') && v.charAt(i) != '-' && v.charAt(i) != '.') i++;
        int st = i;
        if (i < len && (v.charAt(i) == '-' || v.charAt(i) == '+')) i++;
        while (i < len) {
            char c = v.charAt(i);
            if ((c >= '0' && c <= '9') || c == '.') i++;
            else break;
        }
        if (i <= st) return def;
        try {
            return Float.parseFloat(v.substring(st, i));
        } catch (Throwable t) {
            return def;
        }
    }

    private static boolean on(String color) {
        return color != null && !"none".equalsIgnoreCase(color) && color.length() > 0;
    }

    /** 解析整个 SVG（含 viewBox 与每条 path 的描边/填充语义） */
    public static synchronized Parsed load(Context c, String asset) {
        Parsed hit = PARSED.get(asset);
        if (hit != null) return hit;
        Parsed out = new Parsed();
        out.x = 0; out.y = 0; out.w = 24; out.h = 24;
        out.list = new ArrayList<Spec>();
        try {
            String xml = readAll(c.getAssets().open(asset));

            String rootAttrs = "";
            Matcher mt = SVG_TAG.matcher(xml);
            if (mt.find()) rootAttrs = mt.group(1);

            String vbs = attr(rootAttrs, ATTR_VB);
            if (vbs != null) {
                String[] t = vbs.trim().split("[\\s,]+");
                if (t.length == 4) {
                    out.x = num(t[0], 0f);
                    out.y = num(t[1], 0f);
                    out.w = num(t[2], 24f);
                    out.h = num(t[3], 24f);
                    if (out.w <= 0) out.w = 24;
                    if (out.h <= 0) out.h = 24;
                }
            }

            String rootFill = attr(rootAttrs, ATTR_FILL);
            String rootStroke = attr(rootAttrs, ATTR_STROKE);
            float rootSW = num(attr(rootAttrs, ATTR_STROKE_W), 0f);

            Matcher m = PATH_TAG.matcher(xml);
            while (m.find()) {
                String a = m.group(1);
                String d = attr(a, ATTR_D);
                if (d == null || d.length() < 2) continue;

                String f = attr(a, ATTR_FILL);
                if (f == null) f = rootFill;
                String st = attr(a, ATTR_STROKE);
                if (st == null) st = rootStroke;
                float sw = num(attr(a, ATTR_STROKE_W), 0f);
                if (sw <= 0) sw = rootSW;

                Spec s = new Spec();
                s.d = d;
                if (f == null && st == null) {
                    s.fill = true;              // SVG 默认：黑色实心
                    s.stroke = false;
                } else {
                    s.fill = on(f);
                    s.stroke = on(st);
                }
                if (!s.fill && !s.stroke) s.fill = true;   // 兜底：别画成空白
                if (s.stroke && sw <= 0) sw = 1f;
                s.strokeWidth = sw;
                Matcher mr = ATTR_RULE.matcher(a);
                s.evenOdd = mr.find() && mr.group(1).toLowerCase().contains("evenodd");
                out.list.add(s);
            }
        } catch (Throwable t) {
            out.list.clear();
        }
        PARSED.put(asset, out);
        return out;
    }

    /** 把 SVG 渲染成指定尺寸的单色位图；无有效 path 时返回 null */
    public static synchronized Bitmap render(Context c, String asset, int color, int sizePx) {
        String key = asset + "|" + (color & 0xFFFFFFFFL) + "|" + sizePx;
        Bitmap hit = CACHE.get(key);
        if (hit != null) return hit;
        Parsed pd = load(c, asset);
        if (pd == null || pd.list == null || pd.list.isEmpty()) return null;
        if (sizePx < 1) sizePx = 1;

        // 4x 超采样：先在大图上矢量绘制，再等比缩回，边缘才不会有锯齿硬边
        final int SS = 4;
        int hi = sizePx * SS;
        Bitmap big = Bitmap.createBitmap(hi, hi, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(big);

        float k = hi / Math.max(pd.w, pd.h);
        float dx = (hi - pd.w * k) / 2f;
        float dy = (hi - pd.h * k) / 2f;
        Matrix m = new Matrix();
        m.setScale(k, k);
        m.postTranslate(dx - pd.x * k, dy - pd.y * k);

        Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setColor(color);
        fillPaint.setStyle(Paint.Style.FILL);

        Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        strokePaint.setColor(color);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        for (int i = 0; i < pd.list.size(); i++) {
            Spec s = pd.list.get(i);
            Path p = new Path();
            try {
                LiteIcons.parse(s.d, p);
            } catch (Throwable t) {
                continue;
            }
            p.transform(m);
            if (s.fill) {
                if (s.evenOdd) p.setFillType(Path.FillType.EVEN_ODD);
                canvas.drawPath(p, fillPaint);
            }
            if (s.stroke) {
                strokePaint.setStrokeWidth(Math.max(0.8f, s.strokeWidth * k));
                canvas.drawPath(p, strokePaint);
            }
        }
        Bitmap bmp = Bitmap.createScaledBitmap(big, sizePx, sizePx, true);
        big.recycle();
        if (CACHE.size() > CACHE_MAX) CACHE.clear();
        CACHE.put(key, bmp);
        return bmp;
    }
}
