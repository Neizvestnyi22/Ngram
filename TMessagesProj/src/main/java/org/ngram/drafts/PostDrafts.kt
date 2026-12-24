/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.drafts

import android.content.Context
import android.text.TextUtils
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaDataController
import org.telegram.messenger.R
import org.telegram.tgnet.SerializedData
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.Stories.recorder.ButtonWithCounterView

/** Several drafts of posts for one channel. Telegram keeps only one draft in a chat, so these stay on the device. */
object PostDrafts {

    /** [saved] is in seconds. */
    class Draft(val text: String, val entities: ArrayList<TLRPC.MessageEntity>, val saved: Long)

    private const val LIMIT = 50
    private val preferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_post_drafts", Context.MODE_PRIVATE) }

    fun of(account: Int, dialog: Long): List<Draft> {
        val saved = preferences.getString("${account}_$dialog", null) ?: return emptyList()
        return try {
            val data = SerializedData(Base64.decode(saved, Base64.NO_WRAP))
            val list = List(data.readInt32(true)) {
                val at = data.readInt64(true)
                val text = data.readString(true)
                val entities = ArrayList<TLRPC.MessageEntity>()
                repeat(data.readInt32(true)) { TLRPC.MessageEntity.TLdeserialize(data, data.readInt32(true), true)?.let(entities::add) }
                Draft(text, entities, at)
            }
            data.cleanup()
            list
        } catch (e: Exception) {
            FileLog.e(e)
            emptyList()
        }
    }

    private fun save(account: Int, dialog: Long, drafts: List<Draft>) {
        val data = SerializedData()
        data.writeInt32(drafts.size)
        for (draft in drafts) {
            data.writeInt64(draft.saved)
            data.writeString(draft.text)
            data.writeInt32(draft.entities.size)
            draft.entities.forEach { it.serializeToStream(data) }
        }
        val packed = Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP)
        data.cleanup()
        preferences.edit().apply { if (drafts.isEmpty()) remove("${account}_$dialog") else putString("${account}_$dialog", packed) }.apply()
    }

    class Sheet(private val chat: ChatActivity) : BottomSheet(chat.context, false, chat.resourceProvider) {
        private val rows = LinearLayout(context)
        private val dialog = chat.dialogId

        init {
            val column = LinearLayout(context)
            column.orientation = LinearLayout.VERTICAL
            column.setPadding(0, 0, 0, dp(8f))
            setTitle(getString(R.string.FtPostDrafts), true)
            rows.orientation = LinearLayout.VERTICAL
            column.addView(rows, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
            val button = ButtonWithCounterView(context, resourcesProvider)
            button.setText(getString(R.string.NgramDraftSave), false)
            button.isEnabled = !TextUtils.isEmpty(chat.chatActivityEnterView?.fieldText?.toString()?.trim())
            button.setOnClickListener { if (button.isEnabled) keep() }
            column.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 10f, 16f, 8f))
            setCustomView(column)
            fill()
        }

        private fun keep() {
            val text = arrayOf<CharSequence>(AndroidUtilities.getTrimmedString(chat.chatActivityEnterView.fieldText))
            val entities = MediaDataController.getInstance(currentAccount).getEntities(text, true) ?: ArrayList()
            val drafts = listOf(Draft(text[0].toString(), entities, System.currentTimeMillis() / 1000)) + of(currentAccount, dialog)
            save(currentAccount, dialog, drafts.take(LIMIT))
            chat.chatActivityEnterView.setFieldText("")
            dismiss()
        }

        private fun fill() {
            rows.removeAllViews()
            val drafts = of(currentAccount, dialog)
            if (drafts.isEmpty()) {
                rows.addView(TextView(context).apply {
                    text = getString(R.string.NgramDraftsEmpty)
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                    setTextColor(getThemedColor(Theme.key_dialogTextGray3))
                }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 4f, 22f, 8f))
            }
            for (draft in drafts) rows.addView(row(draft), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        }

        private fun row(draft: Draft) = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22f), dp(9f), dp(10f), dp(9f))
            background = Theme.getSelectorDrawable(false)
            val texts = LinearLayout(context)
            texts.orientation = LinearLayout.VERTICAL
            texts.addView(TextView(context).apply {
                text = draft.text
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
                setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            })
            texts.addView(TextView(context).apply {
                text = LocaleController.formatDateTime(draft.saved, true)
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
                setTextColor(getThemedColor(Theme.key_dialogTextGray3))
            })
            addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.msg_delete)
                scaleType = ImageView.ScaleType.CENTER
                setColorFilter(getThemedColor(Theme.key_dialogTextGray3))
                contentDescription = getString(R.string.Delete)
                ScaleStateListAnimator.apply(this)
                setOnClickListener {
                    save(currentAccount, dialog, of(currentAccount, dialog).filterNot { it.saved == draft.saved && it.text == draft.text })
                    fill()
                }
            }, LayoutHelper.createLinear(44, 44))
            setOnClickListener {
                chat.useDraft(draft.text, draft.entities)
                save(currentAccount, dialog, of(currentAccount, dialog).filterNot { it.saved == draft.saved && it.text == draft.text })
                dismiss()
            }
        }
    }
}
