package com.yumi.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** 极简版背景：深色底 + 两团极光，不依赖图片和 RenderScript。 */
public class LiteBackdrop extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int accent;

    public LiteBackdrop(Context c) {
        super(c);
        accent = LiteKit.ACCENT;
        setWillNotDraw(false);
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        paint.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF0A0E14, 0xFF07090C, 0xFF05070A},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, paint);

        paint.setShader(new RadialGradient(w * 0.12f, -h * 0.05f, Math.max(w, h) * 0.62f,
                new int[]{LiteKit.blend(accent, 30), LiteKit.blend(accent, 8), Color.TRANSPARENT},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, paint);

        paint.setShader(new RadialGradient(w * 1.02f, h * 1.08f, Math.max(w, h) * 0.56f,
                new int[]{0x1A5A78FF, 0x0A5A78FF, Color.TRANSPARENT},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, paint);

        paint.setShader(null);
        paint.setColor(0x08FFFFFF);
        paint.setStrokeWidth(1f);
        for (int y = 0; y < h; y += 4) cv.drawLine(0, y, w, y, paint);
    }
}
