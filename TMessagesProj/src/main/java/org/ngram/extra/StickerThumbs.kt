/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.MessageObject

/** A sticker is shown as a small picture where Telegram writes an emoji and the word “Sticker”. */
object StickerThumbs {
    @JvmStatic
    fun shows(message: MessageObject?): Boolean =
        message != null && Features.on(Feature.STICKER_THUMBS) && message.isAnyKindOfSticker && !message.isAnimatedEmoji && !message.isDice && !message.photoThumbs.isNullOrEmpty()
}
