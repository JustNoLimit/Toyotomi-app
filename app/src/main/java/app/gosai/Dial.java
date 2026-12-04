package app.gosai;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.util.function.IntConsumer;

/** 270° sıcaklık kadranı: sürükle ya da yaya dokun; bırakınca onSet çağrılır. */
final class Dial extends View {
    static final int MIN = 16, MAX = 30;
    static final float START = 135, SWEEP = 270;

    int value = 24, color = 0xFF3B82F6, track = 0x22FFFFFF, fg = Color.WHITE, sub = 0xFF8A93A3;
    boolean on = true, known;
    String top = "HEDEF", bottom = "";
    IntConsumer onSet = v -> { };

    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG), knob = new Paint(Paint.ANTI_ALIAS_FLAG),
            big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    boolean dragging;

    Dial(Context c) {
        super(c);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        big.setTextAlign(Paint.Align.CENTER);
        big.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        small.setTextAlign(Paint.Align.CENTER);
        small.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        small.setLetterSpacing(0.12f);
        setContentDescription("Sıcaklık kadranı");
    }

    @Override protected void onMeasure(int w, int h) {
        int s = MeasureSpec.getSize(w);
        setMeasuredDimension(s, s);
    }

    @Override protected void onDraw(Canvas c) {
        float s = getWidth(), cx = s / 2, cy = s / 2, stroke = s * 0.075f, rad = s / 2 - stroke;
        r.set(cx - rad, cy - rad, cx + rad, cy + rad);
        arc.setStrokeWidth(stroke);
        arc.setShader(null);
        arc.setColor(track);
        c.drawArc(r, START, SWEEP, false, arc);

        float frac = (value - MIN) / (float) (MAX - MIN), sweep = Math.max(0.5f, SWEEP * frac);
        int col = on ? color : sub;
        SweepGradient g = new SweepGradient(cx, cy, new int[]{(col & 0x00FFFFFF) | 0x55000000, col, col},
                new float[]{0, SWEEP / 360f, 1});
        Matrix m = new Matrix();
        m.setRotate(START, cx, cy);
        g.setLocalMatrix(m);
        arc.setShader(g);
        c.drawArc(r, START, sweep, false, arc);

        // tutamak
        double a = Math.toRadians(START + sweep);
        float kx = cx + (float) (rad * Math.cos(a)), ky = cy + (float) (rad * Math.sin(a));
        knob.setColor(0x33000000);
        c.drawCircle(kx, ky + stroke * 0.08f, stroke * 0.72f, knob);
        knob.setColor(Color.WHITE);
        c.drawCircle(kx, ky, stroke * 0.68f, knob);
        knob.setColor(col);
        c.drawCircle(kx, ky, stroke * 0.36f, knob);

        // metin
        small.setTextSize(s * 0.042f);
        small.setColor(sub);
        c.drawText(top, cx, cy - s * 0.17f, small);
        big.setTextSize(s * 0.27f);
        big.setColor(on ? fg : sub);
        String t = known ? String.valueOf(value) : "--";
        c.drawText(t, cx, cy + s * 0.09f, big);
        float tw = big.measureText(t);
        big.setTextSize(s * 0.09f);
        c.drawText("°", cx + tw / 2 + s * 0.03f, cy - s * 0.04f, big);
        small.setTextSize(s * 0.05f);
        small.setColor(on ? col : sub);
        c.drawText(bottom, cx, cy + s * 0.2f, small);
        small.setTextSize(s * 0.04f);
        small.setColor(sub);
        c.drawText(MIN + "°", cx - rad * 0.62f, cy + rad * 0.86f, small);
        c.drawText(MAX + "°", cx + rad * 0.62f, cy + rad * 0.86f, small);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, dx = e.getX() - cx, dy = e.getY() - cy;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // yalnız halkaya yakın dokunuş sürükler; ortaya dokunmak kaydırmayı bozmaz
                if (Math.hypot(dx, dy) < getWidth() * 0.28) return false;
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                float rel = (float) ((Math.toDegrees(Math.atan2(dy, dx)) - START + 720) % 360);
                if (rel > SWEEP) rel = rel > SWEEP + (360 - SWEEP) / 2 ? 0 : SWEEP;
                int v = MIN + Math.round(rel / SWEEP * (MAX - MIN));
                if (v != value) {
                    value = v;
                    known = true;
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) onSet.accept(value);
                dragging = false;
                return true;
        }
        return false;
    }
}
