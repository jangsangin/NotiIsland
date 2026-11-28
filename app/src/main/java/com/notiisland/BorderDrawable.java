package com.notiisland;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;

/**
 * 아일랜드/카드 테두리 효과.
 * basic: 얇은 은은한 테두리, bright: 고정 밝은 테두리, flow: 테두리를 따라 도는 흐르는 빛
 */
final class BorderDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String type;
    private final float radius, stroke;
    private final RectF rect = new RectF();
    private SweepGradient sweep;
    private final Matrix m = new Matrix();

    /** type이 none이면 null을 돌려준다 */
    static BorderDrawable of(String type, float radius, float density) {
        if (type == null || "none".equals(type)) return null;
        return new BorderDrawable(type, radius, density);
    }

    private BorderDrawable(String type, float radius, float density) {
        this.type = type;
        this.radius = radius;
        paint.setStyle(Paint.Style.STROKE);
        switch (type) {
            case "bright":
                stroke = 1.6f * density;
                paint.setColor(0xCCFFFFFF);
                break;
            case "flow":
                stroke = 1.8f * density;
                break;
            default:
                stroke = 1f * density;
                paint.setColor(0x38FFFFFF);
        }
        paint.setStrokeWidth(stroke);
    }

    @Override
    protected void onBoundsChange(Rect b) {
        rect.set(b);
        rect.inset(stroke / 2f, stroke / 2f);
        if ("flow".equals(type)) {
            sweep = new SweepGradient(rect.centerX(), rect.centerY(),
                    new int[]{0x00FFFFFF, 0x00FFFFFF, 0xFF8AE3FF, 0xFFFFFFFF, 0xFFE08AFF, 0x00FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.35f, 0.45f, 0.5f, 0.55f, 0.65f, 1f});
            paint.setShader(sweep);
        }
    }

    @Override
    public void draw(Canvas c) {
        float r = Math.min(radius, Math.min(rect.width(), rect.height()) / 2f);
        if (sweep != null) {
            float deg = (SystemClock.uptimeMillis() % 2600) / 2600f * 360f;
            m.setRotate(deg, rect.centerX(), rect.centerY());
            sweep.setLocalMatrix(m);
            c.drawRoundRect(rect, r, r, paint);
            invalidateSelf(); // 계속 회전
        } else {
            c.drawRoundRect(rect, r, r, paint);
        }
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
