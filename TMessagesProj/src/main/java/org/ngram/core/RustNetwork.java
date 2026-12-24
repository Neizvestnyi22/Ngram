/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.core;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;

/** The user's switch for Telegram's own network engine in Rust. Telegram turns it on by itself only in its beta versions. */
public final class RustNetwork {

    private static final int FAILED_STARTS = 3;
    private static final int STARTED_AFTER = 20000;
    private static Boolean on;

    private RustNetwork() {
    }

    private static SharedPreferences store() {
        return ApplicationLoader.applicationContext.getSharedPreferences("ngram_network", Context.MODE_PRIVATE);
    }

    public static boolean chosen() {
        return store().getBoolean("rust", false);
    }

    public static void choose(boolean value) {
        store().edit().putBoolean("rust", value).putInt("starts", 0).apply();
    }

    /** Read once in a start, before the first account connects. Several starts in a row that end at once switch the engine off. */
    @SuppressLint("ApplySharedPref")
    public static synchronized boolean atStart() {
        if (on == null) {
            on = chosen();
            if (on) {
                final int starts = store().getInt("starts", 0);
                if (starts >= FAILED_STARTS) {
                    choose(false);
                    on = false;
                } else {
                    store().edit().putInt("starts", starts + 1).commit();   // a crash would not wait for apply()
                    AndroidUtilities.runOnUIThread(() -> store().edit().putInt("starts", 0).apply(), STARTED_AFTER);
                }
            }
        }
        return on;
    }
}
