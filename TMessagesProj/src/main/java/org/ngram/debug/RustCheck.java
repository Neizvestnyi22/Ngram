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
        Log.i("RustCheck", "done");
    }

    private static void compare(String name, int width, int height, Draw old, Draw now) {
        Bitmap source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int[] colors = new int[width * height];
        Random random = new Random(7);
        for (int i = 0; i < colors.length; i++) {
            colors[i] = 0xff000000 | random.nextInt(0x1000000);
        }
        source.setPixels(colors, 0, width, 0, 0, width, height);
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
                if (i == 0) {
                    ByteBuffer buffer = ByteBuffer.allocate(bitmap.getByteCount());
                    bitmap.copyPixelsToBuffer(buffer);
                    pixels[side] = buffer.array();
                }
                bitmap.recycle();
            }
        }
        int different = 0, most = 0;
        for (int i = 0; i < pixels[0].length; i++) {
            int gap = Math.abs((pixels[0][i] & 0xff) - (pixels[1][i] & 0xff));
            if (gap != 0) different++;
            most = Math.max(most, gap);
        }
        Log.i("RustCheck", name + ": old " + time[0] / 1000 + " us, new " + time[1] / 1000 + " us, different bytes " + different + " of " + pixels[0].length + ", at most by " + most);
    }
}
