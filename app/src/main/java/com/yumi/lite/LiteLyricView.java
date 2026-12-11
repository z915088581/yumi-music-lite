package com.yumi.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** 极简歌词视图：当前行放大高亮，上下各两行，翻译跟随。 */
public class LiteLyricView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint measure = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final List<LiteLyric.Line> lines = new ArrayList<LiteLyric.Line>();
    private int position;
    private int lastIndex = -2;
    private String empty = "暂无歌词";

    public LiteLyricView(Context c) {
        super(c);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        paint.setTextAlign(Paint.Align.CENTER);
        measure.setTextSize(sp(18));
    }

    private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }
    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    public void setLines(List<LiteLyric.Line> list) {
        lines.clear();
        if (list != null) lines.addAll(list);
        lastIndex = -2;
        invalidate();
    }

    public void setEmptyText(String s) { empty = s == null ? "暂无歌词" : s; invalidate(); }

    public void setPosition(int ms) {
        position = ms;
        int idx = LiteLyric.indexAt(lines, ms);
        if (idx != lastIndex) {
            lastIndex = idx;
            invalidate();
        }
    }

    public String currentText() {
        int idx = LiteLyric.indexAt(lines, position);
        if (idx < 0 || idx >= lines.size()) return "";
        return lines.get(idx).text;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (lines.isEmpty()) {
            paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            paint.setTextSize(sp(13));
            paint.setColor(0x66FFFFFF);
            canvas.drawText(empty, w / 2f, h / 2f, paint);
            return;
        }
        int idx = LiteLyric.indexAt(lines, position);
        if (idx < 0) idx = 0;
        float center = h / 2f;
        float gap = dp(38);
        for (int offset = -2; offset <= 2; offset++) {
            int i = idx + offset;
            if (i < 0 || i >= lines.size()) continue;
            LiteLyric.Line line = lines.get(i);
            boolean on = offset == 0;
            paint.setTypeface(Typeface.create("sans-serif", on ? Typeface.BOLD : Typeface.NORMAL));
            paint.setTextSize(sp(on ? 20 : 13));
            paint.setColor(on ? LiteKit.ACCENT : (offset == -1 || offset == 1 ? 0x99FFFFFF : 0x55FFFFFF));
            String text = fit(line.text, w - dp(40), paint);
            canvas.drawText(text, w / 2f, center + offset * gap, paint);
            if (on && line.trans != null && line.trans.length() > 0) {
                paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
                paint.setTextSize(sp(12));
                paint.setColor(0x99FFFFFF);
                String tr = fit(line.trans, w - dp(40), paint);
                canvas.drawText(tr, w / 2f, center + offset * gap + dp(21), paint);
            }
        }
    }

    private String fit(String text, float max, Paint p) {
        if (text == null) return "";
        if (p.measureText(text) <= max) return text;
        TextPaint tp = new TextPaint(p);
        return TextUtils.ellipsize(text, tp, max, TextUtils.TruncateAt.END).toString();
    }
}
