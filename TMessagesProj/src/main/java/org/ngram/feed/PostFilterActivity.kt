/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.feed

import android.view.View
import com.exteragram.messenger.feed.FeedController
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.clips.ClipsConfig
import org.ngram.ui.WordsDialog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** The filters of [PostFilter]. */
class PostFilterActivity : BasePreferencesActivity() {

    private enum class Row { WORDS, REPOSTS, TEXT_ONLY }

    private val before = PostFilter.version

    override fun onFragmentDestroy() {
        super.onFragmentDestroy()
        if (PostFilter.version != before) FeedController.getInstance(currentAccount).onPostFilterChanged()
    }

    override fun getTitle(): String = getString(R.string.NgramPostFilter)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val words = PostFilter.words.size
        items.add(uButton(Row.WORDS, getString(R.string.NgramClipsBlocked), R.drawable.msg_block2, if (words > 0) "$words" else getString(R.string.NgramClipsNone), searchable = false))
        items.add(uCheck(Row.REPOSTS, getString(R.string.NgramPostNoReposts), PostFilter.hideReposts, searchable = false))
        items.add(uCheck(Row.TEXT_ONLY, getString(R.string.NgramPostNoText), PostFilter.hideTextOnly, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramPostFilterInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (Row.entries.getOrNull(item.id - 1)) {
            Row.WORDS -> WordsDialog.show(this, getString(R.string.NgramClipsBlocked), PostFilter.words.joinToString(", ")) {
                PostFilter.words = ClipsConfig.split(it)
                listView.adapter.update(true)
            }
            Row.REPOSTS -> toggleBooleanSettingAndRefresh(item) { PostFilter.hideReposts = it }
            Row.TEXT_ONLY -> toggleBooleanSettingAndRefresh(item) { PostFilter.hideTextOnly = it }
            null -> return
        }
    }
}
