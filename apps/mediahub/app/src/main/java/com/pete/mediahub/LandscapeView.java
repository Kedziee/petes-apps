package com.pete.mediahub;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * Soft evening landscape: hazy sky, low sun glow, and layered rolling hills fading
 * into the distance, with a gentle dark wash so text stays readable.
 * Drawn once per size into a bitmap.
 */
public class LandscapeView extends View {

    private Bitmap cache;

    public LandscapeView(Context c) {
        super(c);
        setFocusable(false);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        cache = null;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        if (cache == null) {
            cache = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            paint(new Canvas(cache), w, h);
        }
        canvas.drawBitmap(cache, 0, 0, null);
    }

    private static void paint(Canvas c, int w, int h) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

        // Sky: deep teal at the top easing into a warm hazy horizon.
        p.setShader(new LinearGradient(0, 0, 0, h * 0.62f,
                new int[]{0xFF1C3B3F, 0xFF46706A, 0xFF9DB39A, 0xFFE3D3AE},
                new float[]{0f, 0.45f, 0.82f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);

        // Low sun glow.
        float sx = w * 0.72f, sy = h * 0.50f, sr = h * 0.42f;
        p.setShader(new RadialGradient(sx, sy, sr,
                new int[]{0x88FFF1C8, 0x33FFE2A8, 0x00FFE2A8},
                new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(sx, sy, sr, p);
        p.setShader(null);

        // Hills, far to near: lighter and hazier in the back, deeper greens in front.
        hill(c, p, w, h, 0.50f, 0.045f, 1.3f, 0.2f, 0xFF8FA98E, 0xFF7E9A80);
        hill(c, p, w, h, 0.56f, 0.060f, 1.9f, 1.4f, 0xFF6F8F72, 0xFF5E7F63);
        hill(c, p, w, h, 0.64f, 0.070f, 1.5f, 2.6f, 0xFF4F7556, 0xFF3F6347);
        hill(c, p, w, h, 0.74f, 0.080f, 1.1f, 4.1f, 0xFF35573D, 0xFF2A4831);
        hill(c, p, w, h, 0.86f, 0.070f, 1.7f, 5.3f, 0xFF223D29, 0xFF1A3020);

        // Soft dark wash for legibility (heavier toward the bottom where rows sit).
        p.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0x66101C14, 0x55101C14, 0x99101C14},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
    }

    /** A smooth rolling ridge at baseline (fraction of height), filled to the bottom. */
    private static void hill(Canvas c, Paint p, int w, int h, float base, float amp,
                             float waves, float phase, int top, int bottom) {
        Path path = new Path();
        float y0 = h * base;
        int steps = 64;
        path.moveTo(0, h);
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            double a = t * Math.PI * 2 * waves + phase;
            float y = y0 - (float) (h * amp * (0.65 * Math.sin(a) + 0.35 * Math.sin(a * 2.3 + phase)));
            path.lineTo(t * w, y);
        }
        path.lineTo(w, h);
        path.close();
        p.setShader(new LinearGradient(0, y0 - h * amp, 0, h, top, bottom, Shader.TileMode.CLAMP));
        c.drawPath(path, p);
        p.setShader(null);
    }
}
