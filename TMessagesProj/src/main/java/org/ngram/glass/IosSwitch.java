/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import androidx.core.graphics.ColorUtils;

/** The switch of iOS 26: a wide thumb that swells into a drop of glass on its way to the other side. */
public final class IosSwitch {

    private static final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF rect = new RectF();

    private IosSwitch() {
    }

    public static void draw(Canvas canvas, int viewWidth, int viewHeight, float progress, int off, int on, Drawable icon, float iconAlpha) {
        final float part = Math.max(0f, Math.min(1f, progress));
        final float cx = viewWidth / 2f, cy = viewHeight / 2f;
        final float width = dpf2(44), height = dpf2(22), edge = dpf2(2);
        rect.set(cx - width / 2f, cy - height / 2f, cx + width / 2f, cy + height / 2f);
        paint.setColor(ColorUtils.blendARGB(off, on, part));
        canvas.drawRoundRect(rect, height / 2f, height / 2f, paint);

        final float way = IosStyle.moves() ? (float) Math.sin(Math.PI * part) : 0f;
        final float thumbWidth = dpf2(26), thumbHeight = height - edge * 2f;
        final float from = rect.left + edge + thumbWidth / 2f, to = rect.right - edge - thumbWidth / 2f;
        final float tx = from + (to - from) * Math.max(-0.08f, Math.min(1.08f, progress));
        final float w = thumbWidth / 2f + dpf2(5) * way, h = thumbHeight / 2f + dpf2(4) * way;
        rect.set(tx - w, cy - h, tx + w, cy + h);
        paint.setColor(0x1e000000);
        canvas.drawRoundRect(rect.left - dpf2(.5f), rect.top, rect.right + dpf2(.5f), rect.bottom + dpf2(1), h, h, paint);
        // clear glass on the way, white at rest
        paint.setColor(ColorUtils.setAlphaComponent(0xffffffff, (int) (255 * (1f - .35f * way))));
        canvas.drawRoundRect(rect, h, h, paint);

        if (icon != null && iconAlpha > 0f) {
            final int half = dp(6);
            icon.setBounds((int) tx - half, (int) cy - half, (int) tx + half, (int) cy + half);
            icon.setAlpha((int) (255 * iconAlpha));
            icon.draw(canvas);
        }
    }
}
