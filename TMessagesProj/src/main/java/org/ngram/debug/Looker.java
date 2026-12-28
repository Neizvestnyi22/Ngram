/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.debug;

import android.graphics.Rect;
import android.text.Layout;
import android.text.TextPaint;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;

/** In the demo it looks at what is on the screen and tells in the log which words are cut and which lie on each other. */
final class Looker {
    private static final String TAG = "NgramLook";
    private static final HashSet<String> told = new HashSet<>();

    private static final class Words {
        final Rect place = new Rect();
        final View view;
        final String text;

        Words(View view, String text) {
            this.view = view;
            this.text = text;
        }
    }

    static void start() {
        AndroidUtilities.runOnUIThread(new Runnable() {
            @Override
            public void run() {
                try {
                    look();
                } catch (Exception e) {
                    Log.i(TAG, "failed " + e);
                }
                AndroidUtilities.runOnUIThread(this, 300);
            }
        }, 1500);
    }

    @SuppressWarnings("unchecked")
    private static void look() throws Exception {
        final Class<?> global = Class.forName("android.view.WindowManagerGlobal");
        final Method instance = global.getMethod("getInstance");
        final Field field = global.getDeclaredField("mViews");
        field.setAccessible(true);
        final ArrayList<View> windows = new ArrayList<>((ArrayList<View>) field.get(instance.invoke(null)));
        final BaseFragment screen = LaunchActivity.getSafeLastFragment();
        final String name = screen == null ? "-" : screen.getClass().getSimpleName();
        final StringBuilder page = new StringBuilder();
        for (View window : windows) {
            if (!window.isShown() || window.getWidth() == 0) continue;
            final ArrayList<Words> all = new ArrayList<>();
            gather(window, all, name);
            final int[] at = new int[2];
            window.getLocationOnScreen(at);
            page.append("#window|").append(name).append('|').append(window.getClass().getSimpleName()).append('\n');
            for (Words one : all) {
                page.append(one.place.left + at[0]).append('|').append(one.place.top + at[1]).append('|').append(one.place.right + at[0]).append('|').append(one.place.bottom + at[1]).append('|')
                    .append(one.text.replace('\n', '/')).append('\n');
            }
            for (int i = 0; i < all.size(); i++) {
                for (int j = i + 1; j < all.size(); j++) {
                    final Words a = all.get(i), b = all.get(j);
                    final Rect both = new Rect(a.place);
                    if (!(a.view instanceof ImageView) && !(b.view instanceof ImageView) && a.view.getParent() == b.view.getParent() && both.intersect(b.place) && both.width() > AndroidUtilities.dp(3) && both.height() > AndroidUtilities.dp(4)) {
                        tell("OVER", name, a.text + " <> " + b.text, a.view);
                    }
                }
            }
        }
        final String now = page.toString();
        if (!now.equals(written)) {
            written = now;
            final File file = new File(ApplicationLoader.applicationContext.getExternalFilesDir(null), "look.txt"), half = new File(file.getPath() + "~");
            try (FileOutputStream out = new FileOutputStream(half)) {
                out.write(now.getBytes(StandardCharsets.UTF_8));
            }
            half.renameTo(file);
        }
    }

    private static String written;

    private static void tell(String what, String screen, String text, View view) {
        final String line = what + "|" + screen + "|" + text.replace('\n', '/') + "|" + (view.getParent() == null ? "" : view.getParent().getClass().getSimpleName());
        if (told.add(line)) {
            Log.i(TAG, line);
        }
    }

    private static void gather(View view, ArrayList<Words> all, String screen) {
        if (view == null || view.getVisibility() != View.VISIBLE || view.getAlpha() < .1f || !view.isShown()) {
            return;
        }
        final Rect seen = new Rect();
        if (!view.getGlobalVisibleRect(seen)) {
            return;
        }
        if (view instanceof TextView && !(view instanceof EditText)) {
            final TextView text = (TextView) view;
            final Layout layout = text.getLayout();
            if (layout == null || text.length() == 0) return;
            float left = Float.MAX_VALUE, right = 0;
            boolean cut = false;
            for (int i = 0; i < layout.getLineCount(); i++) {
                left = Math.min(left, layout.getLineLeft(i));
                right = Math.max(right, layout.getLineRight(i));
                cut |= layout.getEllipsisCount(i) > 0;
            }
            cut |= layout.getHeight() > text.getHeight() - text.getTotalPaddingBottom() - text.getTotalPaddingTop() + AndroidUtilities.dp(4) && text.getMaxLines() > 0 && layout.getLineCount() > text.getMaxLines();
            if (cut) tell("CUT", screen, text.getText().toString(), view);
            add(all, view, text.getText().toString(), (int) left + text.getTotalPaddingLeft(), (int) right + text.getTotalPaddingLeft(), text.getTotalPaddingTop(), text.getTotalPaddingTop() + layout.getHeight());
        } else if (view instanceof SimpleTextView) {
            final SimpleTextView text = (SimpleTextView) view;
            if (text.getText() == null || text.getText().length() == 0) return;
            if (Layout.getDesiredWidth(text.getText(), text.getPaint()) > view.getWidth() - view.getPaddingLeft() - view.getPaddingRight() + AndroidUtilities.dp(2)) tell("CUT", screen, text.getText().toString(), view);
            final int left = (int) (text.getTextStartX() - text.getX()), upper = (int) (text.getTextStartY() - text.getY());
            add(all, view, text.getText().toString(), left, left + text.getTextWidth(), upper, upper + text.getTextHeight());
        } else if (view instanceof ImageView) {
            if (view.getContentDescription() != null) add(all, view, view.getContentDescription().toString(), 0, view.getWidth(), 0, view.getHeight());
        } else if (view instanceof AnimatedTextView) {
            final AnimatedTextView text = (AnimatedTextView) view;
            if (text.getText() == null || text.getText().length() == 0) return;
            final TextPaint paint = text.getPaint();
            final int wide = (int) Layout.getDesiredWidth(text.getText(), paint), room = view.getWidth() - view.getPaddingLeft() - view.getPaddingRight();
            if (wide > room + AndroidUtilities.dp(2)) tell("CUT", screen, text.getText().toString(), view);
            final int gravity = text.getDrawable().getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK;
            final int from = gravity == Gravity.RIGHT ? view.getWidth() - view.getPaddingRight() - wide : gravity == Gravity.CENTER_HORIZONTAL ? (view.getWidth() - wide) / 2 : view.getPaddingLeft();
            add(all, view, text.getText().toString(), from, from + wide, 0, view.getHeight());
        } else if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) gather(group.getChildAt(i), all, screen);
        }
    }

    private static void add(ArrayList<Words> all, View view, String text, int left, int right, int top, int bottom) {
        final int[] at = new int[2];
        view.getLocationInWindow(at);
        final Words words = new Words(view, text);
        words.place.set(at[0] + left, at[1] + top, at[0] + right, at[1] + bottom);
        all.add(words);
    }
}
