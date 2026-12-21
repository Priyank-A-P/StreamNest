package com.localdlna.server;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Checkable;

import androidx.core.content.ContextCompat;

/** Tiny soft-UI toggle: sunken track, raised thumb that turns accent-coloured when on. */
public class NeuSwitch extends View implements Checkable {
    public interface OnChange { void onChange(NeuSwitch s, boolean checked); }

    private boolean checked;
    private float t;           // 0 = off, 1 = on
    private OnChange listener;
    private ValueAnimator anim;
    private final Drawable track;
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int bg, accent, lo, hi, off;
    private final float w, h, r;

    public NeuSwitch(Context c) { this(c, null); }

    public NeuSwitch(Context c, AttributeSet a) {
        super(c, a);
        w = Neu.dp(c, 54);
        h = Neu.dp(c, 30);
        r = Neu.dp(c, 11);
        bg = ContextCompat.getColor(c, R.color.neu_bg);
        accent = ContextCompat.getColor(c, R.color.accent);
        lo = ContextCompat.getColor(c, R.color.neu_lo);
        hi = ContextCompat.getColor(c, R.color.neu_hi);
        off = ContextCompat.getColor(c, R.color.off);
        track = new NeuDrawable(c, NeuDrawable.INSET, h / 2, Neu.dp(c, 3), 0);
        setClickable(true);
        setFocusable(true);
        setOnClickListener(v -> {
            setCheckedAnimated(!checked);
            if (listener != null) listener.onChange(this, checked);
        });
    }

    public void setOnChange(OnChange l) { listener = l; }

    @Override protected void onMeasure(int wm, int hm) { setMeasuredDimension((int) w, (int) h); }

    @Override public void setChecked(boolean c) {
        if (anim != null) anim.cancel();
        checked = c;
        t = c ? 1f : 0f;
        invalidate();
    }

    private void setCheckedAnimated(boolean c) {
        checked = c;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(t, c ? 1f : 0f);
        anim.setDuration(140);
        anim.addUpdateListener(a -> { t = (float) a.getAnimatedValue(); invalidate(); });
        anim.start();
    }

    @Override public boolean isChecked() { return checked; }
    @Override public void toggle() { setCheckedAnimated(!checked); }

    @Override
    public void setEnabled(boolean e) {
        super.setEnabled(e);
        setAlpha(e ? 1f : 0.4f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        track.setBounds(0, 0, getWidth(), getHeight());
        track.draw(canvas);
        float pad = Neu.dp(getContext(), 4);
        float cx = pad + r + (getWidth() - 2 * pad - 2 * r) * t;
        float cy = getHeight() / 2f;
        thumb.setShadowLayer(Neu.dp(getContext(), 3), Neu.dp(getContext(), 1.2f), Neu.dp(getContext(), 1.2f), lo);
        thumb.setColor(blend(off, accent, t));
        canvas.drawCircle(cx, cy, r, thumb);
        thumb.clearShadowLayer();
        thumb.setColor(blend(bg, accent, t));
        thumb.setAlpha(60);
        canvas.drawCircle(cx - r * 0.25f, cy - r * 0.25f, r * 0.55f, thumb);
    }

    private static int blend(int a, int b, float f) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bgc = (b >> 8) & 255, bb = b & 255;
        return 0xFF000000 | ((int) (ar + (br - ar) * f) << 16) | ((int) (ag + (bgc - ag) * f) << 8) | (int) (ab + (bb - ab) * f);
    }
}
