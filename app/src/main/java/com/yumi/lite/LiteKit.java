package com.yumi.lite;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 极简版设计基元：统一的字号、圆角、玻璃层和点压反馈。 */
public final class LiteKit {
    public static final int BG = 0xFF07090C;
    public static final int SURFACE = 0xFF11161D;
    public static final int SURFACE_2 = 0xFF171D25;
    public static final int TEXT = 0xFFF2F6F8;
    public static final int DIM = 0xFF8C99A6;
    public static final int WEAK = 0xFF5E6A76;
    public static final int ACCENT = 0xFFD8FF57;
    public static final int ACCENT_DARK = 0xFF11150A;
    public static final int ICE = 0xFF7CE7FF;

    private LiteKit() { }

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static int sp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v,
                c.getResources().getDisplayMetrics());
    }

    public static TextView text(Context c, CharSequence s, float size, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(c, 2), 1f);
        return t;
    }

    public static TextView bold(Context c, CharSequence s, float size, int color) {
        TextView t = text(c, s, size, color);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    public static GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    public static GradientDrawable glass(Context c, int alpha, int radius) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{blend(0xFFFFFFFF, alpha), blend(0xFFFFFFFF, Math.max(0, alpha - 5)),
                        blend(0xFF000000, Math.max(0, alpha - 2))});
        d.setCornerRadius(radius);
        d.setStroke(dp(c, 1), 0x1FFFFFFF);
        return d;
    }

    public static GradientDrawable glassSoft(Context c, int radius) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x14FFFFFF, 0x0AFFFFFF});
        d.setCornerRadius(radius);
        d.setStroke(dp(c, 1), 0x12FFFFFF);
        return d;
    }

    public static int blend(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    public static void spacing(TextView t, float v) {
        if (t == null) return;
        if (Build.VERSION.SDK_INT >= 21) t.setLetterSpacing(v);
    }

    public static void press(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View view, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start();
                } else if (e.getAction() == MotionEvent.ACTION_UP
                        || e.getAction() == MotionEvent.ACTION_CANCEL) {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                }
                return false;
            }
        });
    }

    public static ImageView icon(Context c, int type, int color, float sizeDp) {
        ImageView iv = new ImageView(c);
        int px = Math.max(1, dp(c, sizeDp));
        Bitmap bm = LiteIcons.icon(type, color, px);
        iv.setImageBitmap(bm);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return iv;
    }

    public static Drawable iconDrawable(Context c, int type, int color, float sizeDp) {
        int px = Math.max(1, dp(c, sizeDp));
        return new BitmapDrawable(c.getResources(), LiteIcons.icon(type, color, px));
    }

    public static View spacer(Context c, int wDp, int hDp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, wDp), dp(c, hDp)));
        return v;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static void margins(View v, Context c, float l, float t, float r, float b) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        if (p instanceof ViewGroup.MarginLayoutParams) {
            ((ViewGroup.MarginLayoutParams) p).setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        }
    }

    /** 低配机器也能用的柔和占位封面。 */
    public static Bitmap placeholder(Context c, int sizePx) {
        int s = Math.max(1, sizePx);
        Bitmap bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int[] colors = {0xFF1C242D, 0xFF131A22, 0xFF0A0E13};
        for (int i = 0; i < s; i++) {
            float f = i / (float) s;
            p.setColor(colors[Math.min(colors.length - 1, (int) (f * colors.length))]);
            cv.drawRect(0, i, s, i + 1, p);
        }
        p.setColor(0x1FFFFFFF);
        cv.drawCircle(s * 0.22f, s * 0.18f, s * 0.38f, p);
        p.setColor(0x14FFFFFF);
        cv.drawCircle(s * 0.82f, s * 0.9f, s * 0.55f, p);
        // 中心音符
        p.setColor(0x99FFFFFF);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, s * 0.028f));
        p.setStrokeCap(Paint.Cap.ROUND);
        float cx = s * 0.52f, cy = s * 0.5f;
        cv.drawCircle(cx - s * 0.07f, cy + s * 0.12f, s * 0.065f, p);
        cv.drawLine(cx + s * 0.0f, cy - s * 0.12f, cx + s * 0.0f, cy + s * 0.12f, p);
        cv.drawLine(cx + s * 0.0f, cy - s * 0.12f, cx + s * 0.15f, cy - s * 0.16f, p);
        cv.drawLine(cx + s * 0.15f, cy - s * 0.16f, cx + s * 0.15f, cy + s * 0.06f, p);
        cv.drawCircle(cx + s * 0.08f, cy + s * 0.06f, s * 0.055f, p);
        return bm;
    }

    public static Bitmap roundedBitmap(Bitmap src, int radiusPx) {
        if (src == null) return null;
        Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        RectF r = new RectF(0, 0, src.getWidth(), src.getHeight());
        cv.drawRoundRect(r, radiusPx, radiusPx, p);
        p.setXfermode(new android.graphics.PorterDuffXfermode(
                android.graphics.PorterDuff.Mode.SRC_IN));
        cv.drawBitmap(src, 0, 0, p);
        return out;
    }


    public static void styleSeek(android.widget.SeekBar bar, int color) {
        if (bar == null) return;
        Context c = bar.getContext();
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x2EFFFFFF);
        bg.setCornerRadius(dp(c, 2));
        GradientDrawable fg = new GradientDrawable();
        fg.setColor(color);
        fg.setCornerRadius(dp(c, 2));
        android.graphics.drawable.ClipDrawable clip =
                new android.graphics.drawable.ClipDrawable(fg, Gravity.LEFT,
                        android.graphics.drawable.ClipDrawable.HORIZONTAL);
        android.graphics.drawable.LayerDrawable layers =
                new android.graphics.drawable.LayerDrawable(new Drawable[]{bg, clip});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        bar.setProgressDrawable(layers);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(color);
        thumb.setStroke(dp(c, 2), 0xCCFFFFFF);
        thumb.setSize(dp(c, 13), dp(c, 13));
        bar.setThumb(thumb);
        bar.setThumbOffset(dp(c, 6));
        bar.setMinimumHeight(dp(c, 22));
    }

    public static int statusBarHeight(Context c) {
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? c.getResources().getDimensionPixelSize(id) : dp(c, 24);
    }
}
