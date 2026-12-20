package org.voyager.radio;

import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.Gravity;
import android.widget.*;

// Palette and geometry from the GitHub Pages flasher in index.html.
final class VoyagerTheme {
    static final int NAVY = 0xff0a0e27, GREEN = 0xff00ff88, CYAN = 0xff00ccff;
    static final int WHITE = 0xffe5faff, AMBER = 0xffffcc00;
    private final float density;

    VoyagerTheme(float density) { this.density = density; }

    GradientDrawable panel(int fill, int edge, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(radius*density);
        shape.setColor(fill);
        shape.setStroke(Math.round(density),edge);
        return shape;
    }

    Drawable grid() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{NAVY,0xff1a1a2e,0xff16213e}) {
            final Paint paint = new Paint();
            @Override public void draw(Canvas canvas) {
                super.draw(canvas);
                Rect r = getBounds();
                paint.setColor(0x1900ff88);
                paint.setStrokeWidth(1);
                float step = 50*density;
                for (float x=r.left; x<r.right; x+=step)
                    canvas.drawLine(x,r.top,x,r.bottom,paint);
                for (float y=r.top; y<r.bottom; y+=step)
                    canvas.drawLine(r.left,y,r.right,y,paint);
            }
        };
    }

    Drawable header() {
        return new GradientDrawable() {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            {
                setColor(0xe60a0e27);
                setCornerRadius(14*density);
                setStroke(Math.round(density),0x9900ff88);
            }
            @Override public void draw(Canvas canvas) {
                super.draw(canvas);
                Rect r = getBounds();
                paint.setColor(GREEN);
                paint.setStrokeWidth(1.5f*density);
                for (int i=-1; i<=1; i+=2) {
                    float x = i==1 ? r.left+8*density : r.right-8*density;
                    for (int j=-1; j<=1; j+=2) {
                        float y = j==1 ? r.top+8*density : r.bottom-8*density;
                        canvas.drawLine(x,y,x+i*10*density,y,paint);
                        canvas.drawLine(x,y,x,y+j*10*density,paint);
                    }
                }
            }
        };
    }

    void button(Button b, boolean primary) {
        b.setGravity(Gravity.CENTER);
        b.setAllCaps(primary);
        b.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
        b.setTextSize(14);
        b.setLetterSpacing(primary ? 0.07f : 0);
        b.setMinHeight(Math.round(48*density));
        b.setMinWidth(Math.round(72*density));
        b.setBackgroundTintList(null);
        b.setStateListAnimator(null);
        GradientDrawable active = panel(0xe60b2736,GREEN,9);
        if (primary) {
            active = new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{GREEN,CYAN});
            active.setCornerRadius(10*density);
        }
        int[] disabled = {-android.R.attr.state_enabled};
        StateListDrawable states = new StateListDrawable();
        states.addState(disabled,panel(0xff192b42,0xff39536a,9));
        states.addState(new int[0],active);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x60ffffff),states,null));
        b.setTextColor(new ColorStateList(new int[][]{disabled,{}},
            new int[]{0xffa7bccf,primary ? NAVY : GREEN}));
        int pad = Math.round(12*density);
        b.setPadding(pad,pad/2,pad,pad/2);
    }
}
