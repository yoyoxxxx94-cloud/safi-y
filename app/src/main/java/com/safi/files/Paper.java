package com.safi.files;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** خلفية الصفحات: تدرج سماوي هادئ وندف ثلج خفيفة. */
final class Paper extends Drawable {
    private static final int[] SKY = {0xFFEEF4FB, 0xFFF4F1F8, 0xFFD6E6F5, 0xFFB9D5EE};
    private static final float[] STOPS = {0f, .4f, .8f, 1f};
    /** موضع كل ندفة (نسبة من العرض والارتفاع) وحجمها. */
    private static final float[][] FLAKES = {{.11f, .06f, 14}, {.56f, .04f, 9}, {.39f, .11f, 9}, {.08f, .78f, 20}, {.90f, .55f, 12}};

    private final Paint sky = new Paint(), snow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    Paper(float density) {
        this.density = density;
        snow.setColor(0xFF9CC0E6);
        snow.setTextAlign(Paint.Align.CENTER);
    }

    @Override protected void onBoundsChange(Rect b) {
        sky.setShader(new LinearGradient(0, b.top, 0, b.bottom, SKY, STOPS, Shader.TileMode.CLAMP));
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        c.drawRect(b, sky);
        for (float[] f : FLAKES) {
            snow.setTextSize(f[2] * density);
            c.drawText("❄", b.width() * f[0], b.height() * f[1], snow);
        }
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter filter) { }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
