/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass;

import android.view.animation.Interpolator;

/** A spring let go: past the end, back, and still. How far it swings is the strength of the motion in the settings. */
public final class SpringBack implements Interpolator {
    public static final SpringBack INSTANCE = new SpringBack();
    public static final int DURATION = 620;

    private SpringBack() {
    }

    @Override
    public float getInterpolation(float t) {
        if (t >= 1f) {
            return 1f;
        }
        // from nearly no swing at the start of the slider to that of Glisse at its end
        final double ratio = 0.85 - 0.48 * IosStyle.force();
        final double own = 15.8 * DURATION / 1000.0;
        final double rate = own * Math.sqrt(1 - ratio * ratio);
        final double swing = Math.exp(-ratio * own * t) * (Math.cos(rate * t) + ratio * own / rate * Math.sin(rate * t));
        // what is left of the swing at the end goes without a jump
        return (float) (1 - swing * (1 - t * t * t));
    }
}
