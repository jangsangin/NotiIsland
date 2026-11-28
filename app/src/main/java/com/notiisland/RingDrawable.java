package com.notiisland;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** 알약 테두리를 따라 위쪽 가운데에서 시계 방향으로 진행률을 그리는 링 */
final class RingDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path full = new Path(), seg = new Path();
    private final PathMeasure pm = new PathMeasure();
    private float progress;
    private final float stroke;

    RingDrawable(float strokePx, int color) {
        stroke = strokePx;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(strokePx);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(color);
    }

    void setProgress(float p) {
        p = Math.max(0f, Math.min(1f, p));
        if (Math.abs(p - progress) < 0.001f) return;
        progress = p;
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(Rect b) {
        RectF r = new RectF(b);
        r.inset(stroke / 2f, stroke / 2f);
        float rad = r.height() / 2f;
        float cx = r.centerX();
        full.reset();
        full.moveTo(cx, r.top);
        full.lineTo(r.right - rad, r.top);
        full.arcTo(new RectF(r.right - 2 * rad, r.top, r.right, r.bottom), -90, 180);
        full.lineTo(r.left + rad, r.bottom);
        full.arcTo(new RectF(r.left, r.top, r.left + 2 * rad, r.bottom), 90, 180);
        full.lineTo(cx, r.top);
        pm.setPath(full, false);
    }

    @Override
    public void draw(Canvas c) {
        if (progress <= 0f) return;
        seg.reset();
        pm.getSegment(0, pm.getLength() * progress, seg, true);
        c.drawPath(seg, paint);
    }

    @Override
    public void setAlpha(int a) {
        paint.setAlpha(a);
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        paint.setColorFilter(cf);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
