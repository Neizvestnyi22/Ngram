/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.ui

import org.telegram.messenger.Utilities
import org.telegram.ui.Cells.SlideIntChooseView
import org.telegram.ui.Components.UItem

/** Puts the name of a slider in its middle only: at the ends there are the bare values. */
fun UItem.named(name: (CharSequence) -> CharSequence): UItem = apply {
    val options = `object` as SlideIntChooseView.Options
    val bare = options.toString
    options.toString = Utilities.Callback2Return { type, value -> bare.run(type, value).let { if (type == 0) name(it) else it } }
}
