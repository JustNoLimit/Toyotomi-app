package app.gosai;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.util.function.IntConsumer;

/** Işıklı küre + ince yay. Yaydaki tutamak sürüklenir; bırakınca onSet. */
final class Dial extends View {
    static final int MIN = 16, MAX = 30;
    static final float START = 135, SWEEP = 270;

    int value = 24, color = 0xFFF58A5E, light = 0xFFFBD3A2;
    boolean on = true, known, dragging;
    String label = "";
    IntConsumer onSet = v -> { };

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    Dial(Context c) {
        super(c);
        t.setTextAlign(Paint.Align.CENTER);
        t.setColor(Color.WHITE);
        setContentDescription("Sıcaklık");
    }

    @Override protected void onMeasure(int w, int h) {
        int s = MeasureSpec.getSize(w);
        setMeasuredDimension(s, s);
    }

    @Override protected void onDraw(Canvas c) {
        float s = getWidth(), cx = s / 2, cy = s / 2, orb = s * 0.31f, arc = s * 0.45f;
        int col = on ? color : 0xFFB7BEC8, lig = on ? light : 0xFFE4E7EB;

        // dış hale
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy, orb * 1.45f, new int[]{(col & 0xFFFFFF) | 0x66000000, col & 0xFFFFFF},
                new float[]{0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, orb * 1.45f, p);
        // küre: sol üstten aydınlık
        p.setShader(new RadialGradient(cx - orb * 0.35f, cy - orb * 0.45f, orb * 1.9f, new int[]{lig, col, col},
                new float[]{0f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, orb, p);
        p.setShader(null);

        // yay
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(s * 0.008f);
        p.setColor(0xE6FFFFFF);
        r.set(cx - arc, cy - arc, cx + arc, cy + arc);
        c.drawArc(r, START, SWEEP, false, p);
        double a = Math.toRadians(START + SWEEP * (value - MIN) / (MAX - MIN));
        float kx = cx + (float) (arc * Math.cos(a)), ky = cy + (float) (arc * Math.sin(a));
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x80FFFFFF);
        c.drawCircle(kx, ky, s * 0.05f, p);
        p.setColor(Color.WHITE);
        c.drawCircle(kx, ky, s * 0.032f, p);

        // metin
        t.setTypeface(Typeface.DEFAULT);
        t.setTextSize(s * 0.05f);
        t.setAlpha(235);
        c.drawText(label, cx, cy - orb * 0.42f, t);
        t.setAlpha(255);
        t.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        t.setTextSize(s * 0.24f);
        String v = known ? String.valueOf(value) : "--";
        c.drawText(v, cx, cy + s * 0.1f, t);
        float w = t.measureText(v);
        t.setTextSize(s * 0.07f);
        c.drawText("℃", cx + w / 2 + s * 0.045f, cy - s * 0.045f, t);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, dx = e.getX() - cx, dy = e.getY() - cy;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // yalnız yaya yakın dokunuş sürükler; küreye dokunmak kaydırmayı bozmaz
                if (!on || Math.hypot(dx, dy) < getWidth() * 0.36) return false;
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
