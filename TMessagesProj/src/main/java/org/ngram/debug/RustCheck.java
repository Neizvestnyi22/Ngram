/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.debug;

import android.graphics.Bitmap;
import android.util.Log;

import org.ngram.core.NgramCore;
import org.telegram.messenger.Utilities;

import java.nio.ByteBuffer;
import java.util.Random;

/** Compares ngram-core with the C++ code it stands in for: the pictures and the time. Debug builds only, the result is in logcat under "RustCheck". */
final class RustCheck {

    private interface Draw {
        void run(Bitmap bitmap);
    }

    /** Reads one picture and fills another. */
    private interface Copy {
        void run(Bitmap from, Bitmap to);
    }

    private interface Fill {
        void run(ByteBuffer from, ByteBuffer to);
    }

    static void run() {
        for (int[] c : new int[][]{{60, 80, 3}, {180, 320, 7}, {400, 400, 20}, {1080, 600, 15}}) {
            compare("blur " + c[0] + "x" + c[1] + " r" + c[2], c[0], c[1],
                b -> Utilities.nativeStackBlurBitmap(b, c[2]), b -> NgramCore.blur(b, c[2]));
        }
        int[] four = {0xffdbddbb, 0xff6ba587, 0xffd5d88d, 0xff88b884}, three = {0xffdbddbb, 0xff6ba587, 0xffd5d88d, 0};
        for (int phase = 0; phase < 8; phase++) {
            int p = phase;
            compare("gradient four, phase " + p, 60, 80, b -> Utilities.nativeGenerateGradient(b, p, .3f, four), b -> NgramCore.gradient(b, p, .3f, four));
        }
        compare("gradient three", 60, 80, b -> Utilities.nativeGenerateGradient(b, 2, .7f, three), b -> NgramCore.gradient(b, 2, .7f, three));
        compare("gradient big", 360, 640, b -> Utilities.nativeGenerateGradient(b, 2, .7f, four), b -> NgramCore.gradient(b, 2, .7f, four));

        for (int radius : new int[]{3, 7, 12}) {
            compare("quick blur r" + radius, 90, 160, b -> Utilities.nativeBlurBitmap(b, radius), b -> NgramCore.quickBlur(b, radius));
        }
        int[] two = {0xff102030, 0xffe0c0a0};
        // both add random noise, so the old one differs from itself as well
        compare("dither, old twice", 320, 320, b -> Utilities.nativeDrawDitheredGradient(b, two, 0, 0, 0, 320), b -> Utilities.nativeDrawDitheredGradient(b, two, 0, 0, 0, 320));
        compare("dither down", 320, 320, b -> Utilities.nativeDrawDitheredGradient(b, two, 0, 0, 0, 320), b -> NgramCore.dither(b, two, 0, 0, 0, 320));
        compare("dither across", 320, 320, b -> Utilities.nativeDrawDitheredGradient(b, two, 0, 0, 320, 320), b -> NgramCore.dither(b, two, 0, 0, 320, 320));
        compare("reply line", 12, 60, b -> Utilities.nativeDrawReplyLinePattern(b, 0xffffffff, 0xff4080c0, 0xffc08040, 20, true), b -> NgramCore.replyLine(b, 0xffffffff, 0xff4080c0, 0xffc08040, 20, true));
        compare("reply line of two", 12, 40, b -> Utilities.nativeDrawReplyLinePattern(b, 0x80ffffff, 0xff4080c0, 0, 20, false), b -> NgramCore.replyLine(b, 0x80ffffff, 0xff4080c0, 0, 20, false));
        int[] stops = {0xff8060ff, 0xff4030a0, 0xff100830};
        for (float kind : new float[]{0, 1}) {
            float[] shape = kind == 1 ? new float[]{1, 540, 900, 0, 0, 1 / 1400f, .5f} : new float[]{0, 0, 0, .6f, .8f, 1 / 2000f, .5f};
            compare(kind == 1 ? "backdrop round" : "backdrop straight", 110, 190, b -> Utilities.nativeGenerateQrBackdrop(b, null, 10, 1, shape, stops, null), b -> NgramCore.qrBackdrop(b, null, 10, 1, shape, stops, null));
        }

        Bitmap.Config full = Bitmap.Config.ARGB_8888, mask = Bitmap.Config.ALPHA_8;
        compare("copy", full, Utilities::nativeCopyBitmaps, NgramCore::copy);
        compare("extract alpha", mask, Utilities::nativeExtractAlpha, NgramCore::extractAlpha);
        compare("alpha invert", mask, (a, b) -> Utilities.nativeApplyAlphaInvert(a, b, 255), (a, b) -> NgramCore.alphaInvert(a, b, 255));
        compare("alpha invert, weak", mask, (a, b) -> Utilities.nativeApplyAlphaInvert(a, b, 90), (a, b) -> NgramCore.alphaInvert(a, b, 90));
        compare("multiply", full, (a, b) -> Utilities.nativeApplyMultiply(a, b, .43f), (a, b) -> NgramCore.multiply(a, b, .43f));
        compare("soft light", full, (a, b) -> Utilities.nativeApplySoftLight(a, b, 0x80406080), (a, b) -> NgramCore.softLight(a, b, 0x80406080));

        for (long seed = 1; seed <= 6; seed++) {
            Bitmap b = noise(300, 200, (int) (seed * 40), seed);
            if (seed > 3) b.eraseColor(0xff000000 | 0x2b2b2b * (int) seed);
            int oldColor = Utilities.nativeAverageBitmapColor(b, 10, 5, 290, 180), newColor = (int) NgramCore.average(b, 10, 5, 290, 180);
            int oldInvert = Utilities.nativeNeedInvert(b), newInvert = NgramCore.needsInvert(b);
            Log.i("RustCheck", "average " + Integer.toHexString(oldColor) + " " + Integer.toHexString(newColor) + ", invert " + oldInvert + " " + newInvert
                + (oldColor == newColor && oldInvert == newInvert ? ", same" : ", DIFFERENT"));
            b.recycle();
        }

        ByteBuffer hsv = ByteBuffer.allocateDirect(640 * 480 * 4), calc = ByteBuffer.allocateDirect(4 * 4 * 2 * 4 * 257);
        Random random = new Random(3);
        for (int i = 0; i < hsv.capacity(); i++) hsv.put(i, (byte) (random.nextInt(256) * random.nextInt(256) / 256));
        fill("enhance", hsv, 4 * 4 * 256 * 4, (a, b) -> Utilities.nativeCalcCDT(a, 640, 480, b, calc), (a, b) -> NgramCore.enhance(a, 640, 480, b));
        Log.i("RustCheck", "done");
    }

    private static Bitmap noise(int width, int height, int brightest, long seed) {
        Random random = new Random(seed);
        int[] colors = new int[width * height];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = brightest == 0 ? random.nextInt() : 0xff000000 | random.nextInt(brightest) << 16 | random.nextInt(brightest) << 8 | random.nextInt(brightest);
        }
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(colors, 0, width, 0, 0, width, height);
        return bitmap;
    }

    private static byte[] pixels(Bitmap bitmap) {
        ByteBuffer buffer = ByteBuffer.allocate(bitmap.getByteCount());
        bitmap.copyPixelsToBuffer(buffer);
        return buffer.array();
    }

    private static void compare(String name, int width, int height, Draw old, Draw now) {
        Bitmap source = noise(width, height, 256, 7);
        long[] time = new long[2];
        byte[][] pixels = new byte[2][];
        for (int side = 0; side < 2; side++) {
            Draw draw = side == 0 ? old : now;
            time[side] = Long.MAX_VALUE;
            for (int i = 0; i < 25; i++) {
                Bitmap bitmap = source.copy(Bitmap.Config.ARGB_8888, true);
                long start = System.nanoTime();
                draw.run(bitmap);
                time[side] = Math.min(time[side], System.nanoTime() - start);
                if (i == 0) pixels[side] = pixels(bitmap);
                bitmap.recycle();
            }
        }
        report(name, time, pixels);
    }

    private static void compare(String name, Bitmap.Config result, Copy old, Copy now) {
        Bitmap source = noise(400, 300, 0, 11);
        long[] time = new long[2];
        byte[][] pixels = new byte[2][];
        for (int side = 0; side < 2; side++) {
            time[side] = Long.MAX_VALUE;
            Bitmap out = Bitmap.createBitmap(400, 300, result);
            for (int i = 0; i < 25; i++) {
                long start = System.nanoTime();
                (side == 0 ? old : now).run(source, out);
                time[side] = Math.min(time[side], System.nanoTime() - start);
            }
            pixels[side] = pixels(out);
        }
        report(name, time, pixels);
    }

    private static void fill(String name, ByteBuffer from, int size, Fill old, Fill now) {
        long[] time = new long[2];
        byte[][] bytes = new byte[2][size];
        for (int side = 0; side < 2; side++) {
            time[side] = Long.MAX_VALUE;
            ByteBuffer to = ByteBuffer.allocateDirect(size);
            for (int i = 0; i < 25; i++) {
                long start = System.nanoTime();
                (side == 0 ? old : now).run(from, to);
                time[side] = Math.min(time[side], System.nanoTime() - start);
            }
            to.position(0);
            to.get(bytes[side]);
        }
        report(name, time, bytes);
    }

    private static void report(String name, long[] time, byte[][] pixels) {
        int different = 0, most = 0, painted = 0;
        for (int i = 0; i < pixels[0].length; i++) {
            int gap = Math.abs((pixels[0][i] & 0xff) - (pixels[1][i] & 0xff));
            if (gap != 0) different++;
            if (pixels[0][i] != 0) painted++;
            most = Math.max(most, gap);
        }
        Log.i("RustCheck", name + ": old " + time[0] / 1000 + " us, new " + time[1] / 1000 + " us, different bytes " + different + " of " + pixels[0].length + ", at most " + most
            + (painted == 0 ? ", EMPTY" : ""));
    }
}
