/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A damped spring, solved exactly: it moves the same way at 60 and at 120 frames a second. */
class Spring(private var stiffness: Float, private var damping: Float, private val rest: Float = 0.001f) {

    @JvmField var value = 0f
    @JvmField var velocity = 0f
    @JvmField var target = 0f

    val still get() = value == target && velocity == 0f

    fun tune(stiffness: Float, damping: Float) {
        this.stiffness = stiffness
        this.damping = damping
    }

    fun snap(to: Float) {
        value = to
        target = to
        velocity = 0f
    }

    /** False when it has come to rest. */
    fun step(seconds: Float): Boolean {
        if (still) return false
        val t = min(seconds, 0.1f)
        val from = value - target
        val own = sqrt(stiffness)
        val ratio = damping / (2f * own)
        if (ratio < 0.999f) {
            val rate = own * sqrt(1f - ratio * ratio)
            val fade = exp(-ratio * own * t)
            val s = sin(rate * t)
            val c = cos(rate * t)
            value = target + fade * (from * c + (velocity + ratio * own * from) / rate * s)
            velocity = fade * (velocity * c - (ratio * own * velocity + stiffness * from) / rate * s)
        } else {
            val fade = exp(-own * t)
            val push = velocity + own * from
            value = target + (from + push * t) * fade
            velocity = (velocity - push * own * t) * fade
        }
        if (abs(value - target) < rest && abs(velocity) < rest * 10f) {
            snap(target)
            return false
        }
        return true
    }
}
