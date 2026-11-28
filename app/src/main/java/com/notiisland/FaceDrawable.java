package com.notiisland;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

/**
 * 얼굴 인식 아이콘 (직접 그림).
 * SCAN: 얼굴 윤곽 + 회전하는 호, OK: 원 + 체크 표시가 그려짐, FAIL: 빨간 얼굴.
 */
final class FaceDrawable extends Drawable {
    static final int SCAN = 0, OK = 1, FAIL = 2;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float stroke;
    private int state = SCAN;
    private int okColor;
    private float spin;      // 0..1 회전
    private float morph = 1; // 상태 전환 진행 0..1
    private ValueAnimator spinAnim, morphAnim;

    FaceDrawable(float density, int okColor) {
        this.stroke = 1.8f * density;
        this.okColor = okColor;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        spinAnim = ValueAnimator.ofFloat(0f, 1f);
        spinAnim.setDuration(1100);
        spinAnim.setRepeatCount(ValueAnimator.INFINITE);
        spinAnim.setInterpolator(new LinearInterpolator());
        spinAnim.addUpdateListener(a -> {
            spin = (float) a.getAnimatedValue();
            invalidateSelf();
        });
        spinAnim.start();
    }

    int state() {
        return state;
    }

    void setState(int s) {
        if (s == state) return;
        state = s;
        if (s == SCAN) {
            if (!spinAnim.isStarted()) spinAnim.start();
        } else {
            spinAnim.cancel();
        }
        if (morphAnim != null) morphAnim.cancel();
        morph = 0;
        morphAnim = ValueAnimator.ofFloat(0f, 1f);
        morphAnim.setDuration(380);
        morphAnim.setInterpolator(new DecelerateInterpolator());
        morphAnim.addUpdateListener(a -> {
            morph = (float) a.getAnimatedValue();
            invalidateSelf();
        });
        morphAnim.start();
    }

    void stop() {
        spinAnim.cancel();
        if (morphAnim != null) morphAnim.cancel();
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float size = Math.min(b.width(), b.height());
        float cx = b.exactCenterX(), cy = b.exactCenterY();
        float r = size / 2f - stroke;
        p.setStrokeWidth(stroke);

        if (state == OK) {
            p.setColor(okColor);
            p.setAlpha(255);
            RectF o = new RectF(cx - r, cy - r, cx + r, cy + r);
            c.drawArc(o, -90, 360 * Math.min(1f, morph * 1.4f), false, p);
            Path check = new Path();
            check.moveTo(cx - r * 0.45f, cy + r * 0.02f);
            check.lineTo(cx - r * 0.1f, cy + r * 0.36f);
            check.lineTo(cx + r * 0.5f, cy - r * 0.32f);
            PathMeasure pm = new PathMeasure(check, false);
            Path part = new Path();
            pm.getSegment(0, pm.getLength() * Math.max(0f, morph * 1.6f - 0.6f), part, true);
            p.setStrokeWidth(stroke * 1.2f);
            c.drawPath(part, p);
            return;
        }

        int color = state == FAIL ? 0xFFFF453A : 0xFFFFFFFF;
        p.setColor(color);
        // 얼굴 인식 틀(네 귀퉁이)
        float f = r * 0.86f, k = f * 0.42f;
        Path corners = new Path();
        corners.moveTo(cx - f, cy - f + k); corners.lineTo(cx - f, cy - f); corners.lineTo(cx - f + k, cy - f);
        corners.moveTo(cx + f - k, cy - f); corners.lineTo(cx + f, cy - f); corners.lineTo(cx + f, cy - f + k);
        corners.moveTo(cx + f, cy + f - k); corners.lineTo(cx + f, cy + f); corners.lineTo(cx + f - k, cy + f);
        corners.moveTo(cx - f + k, cy + f); corners.lineTo(cx - f, cy + f); corners.lineTo(cx - f, cy + f - k);
        c.drawPath(corners, p);
        // 눈, 입
        p.setStyle(Paint.Style.FILL);
        float eye = stroke * 0.85f;
        c.drawCircle(cx - r * 0.3f, cy - r * 0.18f, eye, p);
        c.drawCircle(cx + r * 0.3f, cy - r * 0.18f, eye, p);
        p.setStyle(Paint.Style.STROKE);
        RectF mouth = new RectF(cx - r * 0.32f, cy - r * 0.05f, cx + r * 0.32f, cy + r * 0.38f);
        if (state == FAIL) {
            c.drawLine(cx - r * 0.25f, cy + r * 0.3f, cx + r * 0.25f, cy + r * 0.3f, p);
        } else {
            c.drawArc(mouth, 20, 140, false, p);
            // 회전하는 스캔 호
            p.setColor(0xFF64D2FF);
            p.setAlpha(230);
            RectF o = new RectF(cx - r - stroke * 0.2f, cy - r - stroke * 0.2f,
                    cx + r + stroke * 0.2f, cy + r + stroke * 0.2f);
            c.drawArc(o, spin * 360f, 80, false, p);
            p.setAlpha(255);
        }
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
