package com.vitara.launcher;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

/** Mide su hijo a 1024x600 dp y lo escala para llenar la pantalla, sin importar la densidad. */
public class FitLayout extends FrameLayout {
    public FitLayout(Context c, AttributeSet a) { super(c, a); }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
        if (getChildCount() == 0) return;
        float d = getResources().getDisplayMetrics().density;
        getChildAt(0).measure(
                MeasureSpec.makeMeasureSpec(Math.round(1024 * d), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.round(600 * d), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (getChildCount() == 0) return;
        View c = getChildAt(0);
        int w = r - l, h = b - t, cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
        c.layout(0, 0, cw, ch);
        float s = Math.min(w / (float) cw, h / (float) ch);
        c.setPivotX(0);
        c.setPivotY(0);
        c.setScaleX(s);
        c.setScaleY(s);
        c.setTranslationX((w - cw * s) / 2f);
        c.setTranslationY((h - ch * s) / 2f);
    }
}
