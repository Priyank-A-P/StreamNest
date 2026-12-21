package com.localdlna.server;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.Gravity;
import android.util.TypedValue;

import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.content.ContextCompat;

/** Text button that sits raised and sinks in when pressed. Set neuAccent="true" for the filled primary look. */
public class NeuButton extends AppCompatTextView {
    public NeuButton(Context c) { this(c, null); }

    public NeuButton(Context c, AttributeSet a) {
        super(c, a);
        float radius = Neu.dp(c, 16);
        float padAttr = -1;
        boolean accent = false;
        if (a != null) {
            TypedArray t = c.obtainStyledAttributes(a, R.styleable.Neu);
            radius = t.getDimension(R.styleable.Neu_neuRadius, radius);
            padAttr = t.getDimension(R.styleable.Neu_neuPad, -1);
            accent = t.getBoolean(R.styleable.Neu_neuAccent, false);
            t.recycle();
        }
        int pad = Neu.padFor(c, Neu.BUTTON, padAttr < 0 ? Neu.dp(c, 6) : padAttr);
        int fill = accent ? ContextCompat.getColor(c, R.color.accent) : 0;
        setBackground(Neu.build(c, Neu.BUTTON, radius, pad, fill));
        setGravity(Gravity.CENTER);
        setClickable(true);
        setFocusable(true);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        setTypeface(getTypeface(), Typeface.BOLD);
        setTextColor(ContextCompat.getColor(c, accent ? R.color.on_accent : R.color.text_primary));
        int h = Math.round(Neu.dp(c, 16));
        int v = Math.round(Neu.dp(c, 8));
        setPadding(h + pad, v + pad, h + pad, v + pad);
        setMinHeight(Math.round(Neu.dp(c, 40)) + 2 * pad);
        setSingleLine(true);
    }

    @Override
    public void setEnabled(boolean e) {
        super.setEnabled(e);
        setAlpha(e ? 1f : 0.45f);
    }
}
