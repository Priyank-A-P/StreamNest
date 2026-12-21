package com.localdlna.server;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

/**
 * Soft-UI (neumorphic) shape. The shadows are rendered once into a tiny bitmap and drawn as a 9-slice,
 * so any size costs only nine drawBitmap calls and a few KB of memory: very light on low-end phones.
 */
public class NeuDrawable extends Drawable {
    public static final int RAISED = 0, INSET = 1;

    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(3 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    private final int mode, bg, hi, lo, fill;
    private final float radius, pad;
    private Bitmap bmp;
    private int cs;               // corner size when sliced, 0 when drawn 1:1
    private final Rect src = new Rect(), dst = new Rect();

    public NeuDrawable(Context c, int mode, float radiusPx, float padPx, int fill) {
        this.mode = mode;
        this.radius = radiusPx;
        this.pad = padPx;
        bg = ContextCompat.getColor(c, R.color.neu_bg);
        hi = ContextCompat.getColor(c, R.color.neu_hi);
        lo = ContextCompat.getColor(c, R.color.neu_lo);
        this.fill = fill == 0 ? bg : fill;
    }

    @Override
    protected void onBoundsChange(@NonNull Rect b) { bmp = null; }

    private float effRadius(int w, int h) { return Math.max(0, Math.min(radius, Math.min(w, h) / 2f - pad)); }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect b = getBounds();
        int w = b.width(), h = b.height();
        if (w <= 0 || h <= 0) return;
        if (bmp == null) prepare(w, h);
        if (cs == 0) {
            canvas.drawBitmap(bmp, b.left, b.top, null);
            return;
        }
        int s = bmp.getWidth();
        int[] sx = {0, cs, s - cs, s};
        int[] dx = {b.left, b.left + cs, b.right - cs, b.right};
        int[] dy = {b.top, b.top + cs, b.bottom - cs, b.bottom};
        for (int j = 0; j < 3; j++) {
            for (int i = 0; i < 3; i++) {
                src.set(sx[i], sx[j], sx[i + 1], sx[j + 1]);
                dst.set(dx[i], dy[j], dx[i + 1], dy[j + 1]);
                canvas.drawBitmap(bmp, src, dst, null);
            }
        }
    }

    private void prepare(int w, int h) {
        float r = effRadius(w, h);
        float off = pad * 0.4f;
        int c = (int) Math.ceil(pad + r + off + 2);
        String base = mode + ":" + (int) r + ":" + (int) pad + ":" + bg + ":" + hi + ":" + lo + ":" + fill;
        if (w >= 2 * c + 2 && h >= 2 * c + 2) {
            cs = c;
            int s = 2 * c + 2;
            bmp = cached(base + ":s" + s, s, s, r);
        } else {
            cs = 0;
            bmp = cached(base + ":" + w + "x" + h, w, h, r);
        }
    }

    private Bitmap cached(String key, int w, int h, float r) {
        Bitmap b = CACHE.get(key);
        if (b == null) {
            b = render(w, h, r);
            CACHE.put(key, b);
        }
        return b;
    }

    private Bitmap render(int w, int h, float r) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float off = pad * 0.4f, blur = Math.max(1f, pad * 0.9f);
        RectF rect = new RectF(pad, pad, w - pad, h - pad);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(fill);
        if (mode == RAISED) {
            p.setShadowLayer(blur, -off, -off, hi);
            c.drawRoundRect(rect, r, r, p);
            p.setShadowLayer(blur, off, off, lo);
            c.drawRoundRect(rect, r, r, p);
            p.clearShadowLayer();
            c.drawRoundRect(rect, r, r, p);
        } else {
            Path rr = new Path();
            rr.addRoundRect(rect, r, r, Path.Direction.CW);
            c.drawPath(rr, p);
            c.save();
            c.clipPath(rr);
            Path frame = new Path();
            frame.setFillType(Path.FillType.EVEN_ODD);
            float m = Math.max(blur, off) * 4 + 8;
            frame.addRect(rect.left - m, rect.top - m, rect.right + m, rect.bottom + m, Path.Direction.CW);
            frame.addPath(rr);
            Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
            sp.setColor(fill);
            sp.setShadowLayer(blur, off, off, lo);
            c.drawPath(frame, sp);
            sp.setShadowLayer(blur, -off, -off, hi);
            c.drawPath(frame, sp);
            c.restore();
        }
        return b;
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(@Nullable ColorFilter cf) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
