package com.notiisland;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;

/**
 * 가사 부드러운 스크롤.
 * 글자가 칸보다 길면 일정한 속도로 왼쪽으로 흘러가고, 끝까지 가면 처음부터 이어서 흐른다.
 * 줄이 바뀌면 새 줄이 아래에서 올라오며 바뀌고, 처음 0.6초는 멈춰서 시작 부분을 읽을 수 있게 한다.
 * 양 끝은 부드럽게 흐려진다.
 */
final class SmoothText extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String text = "", oldText = "";
    private float textW, oldW;
    private float offset;
    private float speedPx;
    private long lastFrame, startAt, changeAt;
    private final float gapPx, fadePx;
    private static final long HOLD_MS = 600, CHANGE_MS = 260;

    SmoothText(Context c, float sizeSp, float speedDp) {
        super(c);
        paint.setColor(Color.WHITE);
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp,
                c.getResources().getDisplayMetrics()));
        float dp = c.getResources().getDisplayMetrics().density;
        speedPx = speedDp * dp;
        gapPx = 36 * dp;
        fadePx = 10 * dp;
        maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    }

    void setSpeedDp(float speedDp) {
        speedPx = speedDp * getResources().getDisplayMetrics().density;
    }

    void setColor(int color) {
        if (paint.getColor() != color) {
            paint.setColor(color);
            invalidate();
        }
    }

    float measure(CharSequence cs) {
        return paint.measureText(cs == null ? "" : cs.toString().replace('\n', ' '));
    }

    void setBold(boolean bold) {
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    void setText(CharSequence cs) {
        String t = cs == null ? "" : cs.toString().replace('\n', ' ');
        if (t.equals(text)) return;
        oldText = text;
        oldW = textW;
        text = t;
        textW = paint.measureText(t);
        offset = 0;
        long now = SystemClock.uptimeMillis();
        changeAt = oldText.isEmpty() ? 0 : now;
        startAt = now;
        lastFrame = 0;
        invalidate();
    }

    CharSequence getText() {
        return text;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w > 0) {
            maskPaint.setShader(new LinearGradient(0, 0, w, 0,
                    new int[]{0x00000000, 0xFF000000, 0xFF000000, 0x00000000},
                    new float[]{0f, fadePx / w, 1f - fadePx / w, 1f}, Shader.TileMode.CLAMP));
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        long now = SystemClock.uptimeMillis();
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseY = h / 2f - (fm.ascent + fm.descent) / 2f;
        boolean scrolls = textW > w;
        boolean animating = false;

        int layer = c.saveLayer(0, 0, w, h, null);

        // 줄 바뀜 전환: 이전 줄은 위로, 새 줄은 아래에서
        float t = 1f;
        if (changeAt > 0) {
            t = Math.min(1f, (now - changeAt) / (float) CHANGE_MS);
            t = 1f - (1f - t) * (1f - t);
            if (t < 1f) {
                animating = true;
                int a = paint.getAlpha();
                paint.setAlpha((int) (a * (1f - t)));
                c.drawText(oldText, 0, baseY - h * 0.6f * t, paint);
                paint.setAlpha(a);
            } else {
                changeAt = 0;
            }
        }
        float dy = h * 0.6f * (1f - t);

        if (scrolls && now - startAt > HOLD_MS) {
            if (lastFrame > 0) {
                offset += speedPx * (now - lastFrame) / 1000f;
                float loop = textW + gapPx;
                if (offset >= loop) offset -= loop;
            }
            lastFrame = now;
            animating = true;
        } else if (scrolls) {
            animating = true;
        }
        c.drawText(text, -offset, baseY + dy, paint);
        if (scrolls) c.drawText(text, -offset + textW + gapPx, baseY + dy, paint);

        if (scrolls || changeAt > 0) c.drawRect(0, 0, w, h, maskPaint);
        c.restoreToCount(layer);

        if (animating) postInvalidateOnAnimation();
    }
}
