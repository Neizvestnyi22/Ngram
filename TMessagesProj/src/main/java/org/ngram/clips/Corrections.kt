/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
import org.ngram.look.agreed
import org.ngram.look.Club
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory

/**
 * What videos and channels are really about, as this user has said and as the author of Ngram has decided for everybody. The
 * word of the user comes first, and what a video is about comes before what its channel is about. Used on the main thread.
 */
internal object Corrections {
    private const val MOST = 1000
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_topics", Context.MODE_PRIVATE) }

    /** By the number of the channel, for a video with the number of the post after it. */
    private val own: LinkedHashMap<String, List<ClipsTopic>> by lazy {
        val all = LinkedHashMap<String, List<ClipsTopic>>()
        try {
            JSONObject(store.getString("own", null) ?: "{}").let { saved -> for (key in saved.keys()) all[key] = saved.getString(key).split(' ').mapNotNull(ClipsTopic::named) }
        } catch (e: Exception) {
            FileLog.e(e)
        }
        all
    }

    fun video(clip: Clip, name: String?): List<ClipsTopic>? {
        if (own.isNotEmpty()) for (part in clip.messages) own["${clip.channel}/${part.id}"]?.let { return it }
        val shared = Catalogue.decisions.videos
        if (shared.isNotEmpty() && !name.isNullOrEmpty()) for (part in clip.messages) shared["${name.lowercase()}/${part.id}"]?.let { return it }
        return null
    }

    fun channel(id: Long, name: String?): List<ClipsTopic>? = own["$id"] ?: name?.takeIf { it.isNotEmpty() }?.let { Catalogue.decisions.channels[it.lowercase()]?.topics }

    private fun put(key: String, topics: List<ClipsTopic>) {
        own.remove(key)
        own[key] = topics
        while (own.size > MOST) own.remove(own.keys.first())
        store.edit { putString("own", JSONObject().apply { for ((one, about) in own) put(one, about.joinToString(" ") { it.name }) }.toString()) }
    }

    /** The user says what the [clip] or its whole channel is about. [changed]: the feed takes it over at once. */
    fun ask(fragment: BaseFragment, clip: Clip, changed: (List<ClipsTopic>, whole: Boolean) -> Unit) {
        val activity = fragment.parentActivity ?: return
        val chat = fragment.messagesController.getChat(clip.channel)
        TopicSheet(activity, fragment.resourceProvider, getString(R.string.NgramTopicPick), clip.topics, getString(R.string.NgramTopicVideo), getString(R.string.NgramTopicChannel)) { topics, video ->
            put(if (video) "${clip.channel}/${clip.id}" else "${clip.channel}", topics)
            changed(topics, !video)
            val name = chat?.takeIf(Advices::can)?.let { ChatObject.getPublicUsername(it) }
            if (name.isNullOrEmpty() || !Offers.there(fragment.currentAccount)) {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramTopicDone)).show()
                return@TopicSheet
            }
            val line = if (video) Offer.line(Offer.Kind.VIDEO, name, clip.id, topics) else Offer.line(Offer.Kind.TOPICS, name, 0, topics)
            fun offer() {
                val kept = Offers.put(line)
                if (fragment.parentActivity != null) BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, getString(if (kept) R.string.NgramTopicSent else R.string.NgramTopicDone)).show()
            }
            if (Offers.direct(fragment.currentAccount) || Club.joined(fragment.currentAccount)) offer() else fragment.agreed(::offer)
        }.show()
    }
}
