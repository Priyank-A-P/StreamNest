package com.localdlna.server;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;

public final class Neu {
    public static final int RAISED = 0, INSET = 1, BUTTON = 2, FLAT = 3;

    private Neu() { }

    public static float dp(Context c, float v) { return v * c.getResources().getDisplayMetrics().density; }

    public static int padFor(Context c, int style, float padPx) {
        if (style == FLAT) return 0;
        if (padPx >= 0) return Math.round(padPx);
        return Math.round(dp(c, style == INSET ? 5 : 8));
    }

    public static Drawable build(Context c, int style, float radiusPx, int padPx, int fill) {
        switch (style) {
            case RAISED:
                return new NeuDrawable(c, NeuDrawable.RAISED, radiusPx, padPx, fill);
            case INSET:
                return new NeuDrawable(c, NeuDrawable.INSET, radiusPx, padPx, fill);
            case BUTTON:
                StateListDrawable s = new StateListDrawable();
                s.addState(new int[]{android.R.attr.state_pressed}, new NeuDrawable(c, NeuDrawable.INSET, radiusPx, padPx, fill));
                s.addState(new int[]{}, new NeuDrawable(c, NeuDrawable.RAISED, radiusPx, padPx, fill));
                return s;
            default:
                return null;
        }
    }
}
