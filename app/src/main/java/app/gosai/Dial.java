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

    int value = 24, color = 0xFFEE8A2C, light = 0xFFF6C044;
    int glow; // 0 değilse kürenin altında ikinci renk parıltı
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
        boolean dark = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        int col = on ? color : dark ? 0xFF3E4248 : 0xFFB7BEC8, lig = on ? light : dark ? 0xFF6A6E74 : 0xFFE4E7EB;

        // dış hale
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy, orb * 1.45f, new int[]{(col & 0xFFFFFF) | 0x66000000, col & 0xFFFFFF},
                new float[]{0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, orb * 1.45f, p);
        if (glow != 0) {
            float gy = cy + orb * 0.75f;
            p.setShader(new RadialGradient(cx, gy, orb * 0.9f, new int[]{(glow & 0xFFFFFF) | 0x99000000, glow & 0xFFFFFF},
                    null, Shader.TileMode.CLAMP));
            c.drawCircle(cx, gy, orb * 0.9f, p);
        }
        // küre: sol üstten aydınlık
        p.setShader(new RadialGradient(cx - orb * 0.35f, cy - orb * 0.45f, orb * 1.9f, new int[]{lig, col, col},
                new float[]{0f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, orb, p);
        if (on && glow != 0) {
            p.setShader(new RadialGradient(cx, cy + orb, orb * 0.8f, new int[]{(glow & 0xFFFFFF) | 0xAA000000, glow & 0xFFFFFF},
                    null, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, orb, p);
        }
        if (on) swirl(c, cx, cy, orb, col, lig);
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

    private final android.graphics.Path clip = new android.graphics.Path();

    /** EWPE'deki gibi kürenin içinde yavaşça dönen ışık bulutları ve ince parlak çizgiler. */
    private void swirl(Canvas c, float cx, float cy, float orb, int col, int lig) {
        float ph = (android.os.SystemClock.uptimeMillis() % 14000) / 14000f * 360f;
        c.save();
        clip.reset();
        clip.addCircle(cx, cy, orb, android.graphics.Path.Direction.CW);
        c.clipPath(clip);
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians((i % 2 == 0 ? ph : -ph * 0.7) + i * 90);
            float r = orb * (0.55f + 0.1f * i % 3), d = orb * (0.35f + 0.08f * i);
            float bx = cx + (float) (d * Math.cos(a)), by = cy + (float) (d * Math.sin(a));
            int tone = i % 2 == 0 ? lig : Color.rgb(Color.red(col) * 4 / 5, Color.green(col) * 3 / 5, Color.blue(col) * 3 / 5);
            p.setShader(new RadialGradient(bx, by, r, new int[]{(tone & 0xFFFFFF) | 0x80000000, tone & 0xFFFFFF},
                    null, Shader.TileMode.CLAMP));
            c.drawCircle(bx, by, r, p);
        }
        p.setShader(null);
        // akış çizgileri
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 3; i++) {
            float rr = orb * (0.55f + 0.17f * i);
            r.set(cx - rr, cy - rr * 0.8f, cx + rr, cy + rr * 0.8f);
            p.setStrokeWidth(orb * (0.05f - 0.012f * i));
            p.setColor(0x26FFFFFF);
            c.drawArc(r, ph * (i == 1 ? -1.3f : 1f) + i * 110, 70 + 25 * i, false, p);
        }
        p.setStyle(Paint.Style.FILL);
        c.restore();
        // kenar parlaması
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(orb * 0.03f);
        p.setColor(0x33FFFFFF);
        c.drawCircle(cx, cy, orb * 0.985f, p);
        p.setStyle(Paint.Style.FILL);
        postInvalidateOnAnimation(); // görünürken döner; ekran kapalı/arka planda çizim olmadığından durur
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
