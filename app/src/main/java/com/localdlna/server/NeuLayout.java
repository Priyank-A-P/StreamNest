package com.localdlna.server;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.widget.LinearLayout;

import androidx.core.content.ContextCompat;

/** LinearLayout with a soft-UI background. Padding set in XML is the inner padding; shadow room is added automatically. */
public class NeuLayout extends LinearLayout {
    private int style = Neu.RAISED;
    private float radius;
    private float padAttr = -1;
    private boolean accent;
    private int appliedPad;

    public NeuLayout(Context c) { this(c, null); }

    public NeuLayout(Context c, AttributeSet a) {
        super(c, a);
        radius = Neu.dp(c, 20);
        if (a != null) {
            TypedArray t = c.obtainStyledAttributes(a, R.styleable.Neu);
            style = t.getInt(R.styleable.Neu_neuStyle, Neu.RAISED);
            radius = t.getDimension(R.styleable.Neu_neuRadius, radius);
            padAttr = t.getDimension(R.styleable.Neu_neuPad, -1);
            accent = t.getBoolean(R.styleable.Neu_neuAccent, false);
            t.recycle();
        }
        apply();
    }

    public NeuLayout(Context c, int style, float radiusDp) {
        super(c);
        this.style = style;
        this.radius = Neu.dp(c, radiusDp);
        apply();
    }

    public void setNeuStyle(int s) {
        if (s == style) return;
        style = s;
        apply();
    }

    private void apply() {
        int np = Neu.padFor(getContext(), style, padAttr);
        int d = np - appliedPad;
        if (d != 0) setPadding(getPaddingLeft() + d, getPaddingTop() + d, getPaddingRight() + d, getPaddingBottom() + d);
        appliedPad = np;
        int fill = accent ? ContextCompat.getColor(getContext(), R.color.accent) : 0;
        setBackground(Neu.build(getContext(), style, radius, np, fill));
        if (style == Neu.BUTTON) {
            setClickable(true);
            setFocusable(true);
        }
    }
}
