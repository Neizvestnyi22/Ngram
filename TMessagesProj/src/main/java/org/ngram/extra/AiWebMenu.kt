/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import com.exteragram.messenger.ai.AiController
import com.exteragram.messenger.ai.ui.activities.AiPreferencesActivity
import org.ngram.ui.Pick
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.LaunchActivity

/** Where the user chooses whether the own AI may use the internet, and through what. */
object AiWebMenu {

    @JvmStatic
    fun name(): String = if (!AiWeb.on) getString(R.string.PasswordOff) else AiWeb.source.title.substringBefore(',')

    /** The globe is coloured while the internet is on. */
    @JvmStatic
    fun paint(view: ImageView, resources: Theme.ResourcesProvider?) {
        val color = Theme.getColor(if (AiWeb.on) Theme.key_featuredStickers_addButton else Theme.key_windowBackgroundWhiteGrayIcon, resources)
        view.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        view.contentDescription = getString(R.string.NgramAiWeb) + ", " + name()
    }

    /** [own] tells whether the window asks the user's own AI: Telegram's cannot be given anything. */
    @JvmStatic
    fun show(context: Context, resources: Theme.ResourcesProvider?, own: Boolean, done: Runnable) {
        if (!own) {
            AlertDialog.Builder(context, resources).setTitle(getString(R.string.NgramAiWeb)).setMessage(getString(R.string.NgramAiWebOwn))
                .setPositiveButton(getString(R.string.Settings)) { _, _ ->
                    if (AiController.canUseAI()) choose(context, resources, done)
                    LaunchActivity.getSafeLastFragment()?.showAsSheet(AiPreferencesActivity())
                }
                .setNegativeButton(getString(R.string.Cancel), null).show()
            return
        }
        choose(context, resources, done)
    }

    @JvmStatic
    fun choose(context: Context, resources: Theme.ResourcesProvider?, done: Runnable) {
        val all = AiWeb.Source.entries
        val names = all.map { if (it == AiWeb.Source.OFF) getString(R.string.PasswordOff) else if (it == AiWeb.Source.FREE) getString(R.string.NgramAiWebFree) else it.title }
        val about = all.map { if (it == AiWeb.Source.OFF) "" else if (it == AiWeb.Source.FREE) it.title else getString(R.string.NgramAiWebKey) }
        Pick.one(context, resources, getString(R.string.NgramAiWeb), names, AiWeb.source.ordinal, about, getString(R.string.NgramAiWebInfo)) {
            val source = all[it]
            if (source == AiWeb.Source.TAVILY || source == AiWeb.Source.BRAVE) key(context, resources, source, done) else {
                AiWeb.source = source
                done.run()
            }
        }?.show()
    }

    private fun key(context: Context, resources: Theme.ResourcesProvider?, source: AiWeb.Source, done: Runnable) {
        val field = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(AiWeb.key(source))
            hint = getString(R.string.NgramAiWebKeyHint)
            setSingleLine()
            setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resources))
            setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resources))
        }
        val box = FrameLayout(context).apply {
            setPadding(dp(22f), 0, dp(22f), 0)
            addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat()))
        }
        AlertDialog.Builder(context, resources).setTitle(source.title).setView(box)
            .setPositiveButton(getString(R.string.Save)) { _, _ ->
                val key = field.text.toString().trim()
                AiWeb.setKey(source, key)
                AiWeb.source = if (key.isEmpty()) AiWeb.Source.OFF else source
                done.run()
            }
            .setNegativeButton(getString(R.string.Cancel), null).show()
    }

    /** After an answer: the sites it rests on. */
    @JvmStatic
    fun told(container: FrameLayout?, resources: Theme.ResourcesProvider?) {
        val sites = AiWeb.takeUsed()
        if (AiWeb.takeWithout() && container != null) {
            BulletinFactory.of(container, resources).createSimpleBulletin(R.raw.error, getString(R.string.NgramAiWebWithout)).show()
            return
        }
        if (container == null || sites.isEmpty()) return
        BulletinFactory.of(container, resources).createSimpleBulletin(R.raw.contact_check, formatString(R.string.NgramAiWebUsed, sites.take(4).joinToString(", "))).show()
    }
}
