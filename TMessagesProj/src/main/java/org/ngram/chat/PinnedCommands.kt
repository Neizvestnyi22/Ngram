/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator

/** Commands of a bot that the user has pinned: a row over the input field, one tap sends. */
class PinnedCommands(private val chat: ChatActivity, private val container: FrameLayout) {
    private var row: HorizontalScrollView? = null
    private val follow = ViewTreeObserver.OnPreDrawListener {
        place()
        true
    }

    /** The room that the messages leave for the row. */
    fun height(): Float = if (row == null) 0f else dp(HEIGHT).toFloat()

    fun update() {
        val commands = if (Features.on(Feature.PINNED_COMMANDS) && chat.chatActivityEnterView != null) all(chat.dialogId) else emptyList()
        close()
        if (commands.isEmpty()) return
        val line = LinearLayout(container.context)
        line.setPadding(dp(8f), dp(2f), dp(64f), dp(4f))
        for (command in commands) line.addView(TextView(container.context).apply {
            text = command
            textSize = 14f
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(200f)
            gravity = Gravity.CENTER
            setPadding(dp(13f), 0, dp(13f), 0)
            setTextColor(chat.getThemedColor(Theme.key_actionBarDefaultSubmenuItem))
            background = Theme.createRoundRectDrawable(dp(16f), chat.getThemedColor(Theme.key_actionBarDefaultSubmenuBackground))
            elevation = dp(1f).toFloat()
            ScaleStateListAnimator.apply(this, .04f, 1.2f)
            setOnClickListener { chat.chatActivityEnterView?.sendBotCommand(this, command, false) }
            setOnLongClickListener {
                options(chat, this, command)
                true
            }
        }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32, 0f, 0f, 6f, 0f))
        row = HorizontalScrollView(container.context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(line)
        }
        container.addView(row, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, HEIGHT, Gravity.BOTTOM, 0f, 0f, 0f, 0f))
        container.viewTreeObserver.addOnPreDrawListener(follow)
        chat.updatePinnedCommandsSpace()
    }

    /** Right over the input, and gone with it when the input is replaced by something else. */
    private fun place() {
        val row = row ?: return
        val field: View = chat.chatActivityEnterView ?: return
        val mine = IntArray(2)
        val other = IntArray(2)
        container.getLocationInWindow(mine)
        field.getLocationInWindow(other)
        val y = (other[1] - mine[1] - container.height).toFloat() - dp(4f)
        if (row.translationY != y) row.translationY = y
        val seen = if (field.visibility == View.VISIBLE && !chat.isKeyboardVisible) View.VISIBLE else View.INVISIBLE
        if (row.visibility != seen) row.visibility = seen
    }

    fun close() {
        val old = row ?: return
        row = null
        container.viewTreeObserver.removeOnPreDrawListener(follow)
        container.removeView(old)
        chat.updatePinnedCommandsSpace()
    }

    companion object {
        private const val HEIGHT = 40f
        private const val MOST = 6

        private val preferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_commands", Context.MODE_PRIVATE) }

        private fun all(bot: Long) = preferences.getString(bot.toString(), null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

        private fun save(bot: Long, commands: List<String>) = preferences.edit().apply {
            if (commands.isEmpty()) remove(bot.toString()) else putString(bot.toString(), commands.joinToString("\n"))
        }.apply()

        /** Held in the menu of the bot or in the row. False: the feature is off and Telegram does what it always does. */
        @JvmStatic
        fun options(chat: ChatActivity?, view: View, command: String?): Boolean {
            if (chat == null || command.isNullOrEmpty() || !Features.on(Feature.PINNED_COMMANDS)) return false
            val pinned = all(chat.dialogId)
            val here = command in pinned
            ItemOptions.makeOptions(chat, view)
                .addIf(!here, R.drawable.msg_pin, getString(R.string.NgramCommandPin)) {
                    if (pinned.size >= MOST) {
                        BulletinFactory.of(chat).createErrorBulletin(formatString(R.string.NgramCommandMany, MOST)).show()
                    } else change(chat, pinned + command)
                }
                .addIf(here, R.drawable.msg_unpin, getString(R.string.NgramCommandUnpin)) { change(chat, pinned - command) }
                .addIf(here && pinned.first() != command, R.drawable.msg_go_up, getString(R.string.NgramCommandFirst)) {
                    change(chat, listOf(command) + (pinned - command))
                }
                .add(R.drawable.msg_edit, getString(R.string.NgramCommandInsert)) {
                    chat.chatActivityEnterView?.setFieldText("$command ")
                    chat.chatActivityEnterView?.openKeyboard()
                }
                .show()
            return true
        }

        private fun change(chat: ChatActivity, commands: List<String>) {
            save(chat.dialogId, commands)
            chat.updatePinnedCommands()
        }
    }
}
