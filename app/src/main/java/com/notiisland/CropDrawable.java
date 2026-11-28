package com.notiisland;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 * 안쪽 이미지를 비율을 유지한 채 영역을 꽉 채우도록(가운데 자르기) 그리는 래퍼.
 * GIF(AnimatedImageDrawable)의 다음 프레임 요청도 그대로 전달한다.
 */
final class CropDrawable extends Drawable implements Drawable.Callback {
    private final Drawable inner;

    CropDrawable(Drawable inner) {
        this.inner = inner;
        inner.setCallback(this);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        int iw = inner.getIntrinsicWidth(), ih = inner.getIntrinsicHeight();
        if (iw <= 0 || ih <= 0 || b.isEmpty()) {
            inner.setBounds(b);
            inner.draw(c);
            return;
        }
        float scale = Math.max(b.width() / (float) iw, b.height() / (float) ih);
        float dw = iw * scale, dh = ih * scale;
        int save = c.save();
        c.clipRect(b);
        c.translate(b.left + (b.width() - dw) / 2f, b.top + (b.height() - dh) / 2f);
        c.scale(scale, scale);
        inner.setBounds(0, 0, iw, ih);
        inner.draw(c);
        c.restoreToCount(save);
    }

    @Override
    public void setAlpha(int alpha) {
        inner.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        inner.setColorFilter(cf);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public void invalidateDrawable(Drawable who) {
        invalidateSelf();
    }

    @Override
    public void scheduleDrawable(Drawable who, Runnable what, long when) {
        scheduleSelf(what, when);
    }

    @Override
    public void unscheduleDrawable(Drawable who, Runnable what) {
        unscheduleSelf(what);
    }
}
