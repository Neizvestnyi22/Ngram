/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.debug

import org.json.JSONArray
import org.json.JSONObject
import org.ngram.admin.Board
import org.ngram.look.Club
import org.ngram.look.Look
import org.ngram.look.Looks
import org.ngram.look.Pieces
import org.ngram.look.Wall
import org.telegram.messenger.MessageObject
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import java.io.File

/** Invented looks and a wall for the made-up account. Only in debug builds, and only while [Demo.on]. */
object DemoLooks {
    private val actions = listOf<() -> org.telegram.tgnet.TLRPC.SendMessageAction>(
        { org.telegram.tgnet.TLRPC.TL_sendMessageTypingAction() }, { org.telegram.tgnet.TLRPC.TL_sendMessageRecordAudioAction() },
        { org.telegram.tgnet.TLRPC.TL_sendMessageRecordRoundAction() }, { org.telegram.tgnet.TLRPC.TL_sendMessageChooseStickerAction() },
        { org.telegram.tgnet.TLRPC.TL_sendMessageUploadVideoAction().apply { progress = 45 } }, { org.telegram.tgnet.TLRPC.TL_sendMessageGeoLocationAction() },
        { org.telegram.tgnet.TLRPC.TL_sendMessageUploadPhotoAction() }, { org.telegram.tgnet.TLRPC.TL_sendMessageChooseContactAction() },
        { org.telegram.tgnet.TLRPC.TL_sendMessageGamePlayAction() },
    )

    /** For a while Mark writes to the user and Eva writes in the group, then they stop, and it begins again. */
    @JvmStatic
    fun types() = kotlin.concurrent.thread(name = "demo typing") {
        for (step in 0 until 60) {
            android.os.SystemClock.sleep(4000)
            if (step % 8 >= 6) continue
            val busy = actions[step % actions.size]()
            val all = org.telegram.tgnet.TLRPC.TL_updates().apply {
                updates.add(org.telegram.tgnet.tl.TL_update.TL_updateUserTyping().apply { user_id = Demo.MARK; action = busy })
                for ((i, who) in listOf(Demo.EVA, Demo.MARK, Demo.ALICE, Demo.SASHA).take(1 + step % 4).withIndex()) updates.add(org.telegram.tgnet.tl.TL_update.TL_updateChatUserTyping().apply {
                    chat_id = Demo.TEAM
                    from_id = org.telegram.tgnet.TLRPC.TL_peerUser().apply { user_id = who }
                    action = if (i == 0) busy else org.telegram.tgnet.TLRPC.TL_sendMessageTypingAction()
                })
                users.addAll(Demo.people())
                date = Demo.now()
            }
            org.telegram.messenger.Utilities.stageQueue.postRunnable { org.telegram.messenger.MessagesController.getInstance(org.telegram.messenger.UserConfig.selectedAccount).processUpdates(all, false) }
        }
    }.let { }

    private const val ME = 5550001L

    /** With [plain] the user has no right to change anything, as everybody whom the author has not allowed it. */
    @JvmStatic
    fun start(plain: Boolean) {
        if (!Demo.on()) return
        val maker = JSONObject().put("maker", "1")
        val people = JSONObject().put(Demo.ALICE.toString(), maker).put((-Demo.NEWS).toString(), maker).put(Demo.MARK.toString(), JSONObject().put("name", "GOLD").put("frame", "A.LAUREL").put("decor", "CROWN").put("types", "строчит поэму"))
            .put(Demo.SASHA.toString(), JSONObject().put("frame", "EMERALD.RING").put("decor", "EARS"))
        if (!plain) people.put(ME.toString(), maker)
        Board.changed(JSONObject().put("people", people).put("common", JSONObject().put("ask", "Каким был ваш год?").put("pin", "26")).toString(), true)
        Looks.found(Demo.ALICE, Look.parse(JSONObject()
            .put("scene", "BLOSSOMS").put("backdrop", "SAKURA").put("frame", "A.SAKURA").put("name", "PINK").put("shine", "1")
            .put("guests", "1").put("ask", "Какой фильм посмотреть на праздниках?").put("pin", "3")))
        Looks.found(-Demo.NEWS, Look.parse(JSONObject().put("scene", "AURORA").put("backdrop", "NIGHT").put("frame", "A.CRYSTALS").put("guests", "1")).with(null, ME))
        // nobody allowed it to Eva: none of this may be seen
        Looks.found(Demo.EVA, Look.parse(JSONObject().put("scene", "SNOW").put("name", "FIRE").put("frame", "GOLD.GLOW").put("guests", "1")))
    }

    /** One request of each sort. */
    internal fun requests(): List<org.ngram.admin.Request> {
        val now = Demo.now()
        fun letter(id: Int, from: Long, name: String, ago: Int, vararg lines: String) = org.ngram.clips.Offer.Letter(id, from, now - ago, lines.toList(), name)
        val offers = org.ngram.clips.Offer.gather(listOf(
            letter(1, Demo.MARK, "Марк Соколов", 900, "~ rockets_daily/12 SPACE TECH", "+ tasty_kitchen FOOD ru"), letter(2, Demo.EVA, "Ева Лин", 4000, "+ tasty_kitchen FOOD HUMOR ru"),
            letter(3, Demo.SASHA, "Саша Дизайн", 9000, "= cakes_1 FOOD", "- bad_channel"),
        ), emptyMap())
        fun report(id: Int, from: Long, name: String, words: String) = org.ngram.guard.Reports.Report(id, from, name, Demo.SASHA, "Быстрый заработок", "fast_money", org.ngram.guard.Guard.Kind.SCAM, words, now - 300 * id)
        fun wish(id: Int, kind: org.ngram.look.Wish.Kind, badge: org.ngram.admin.ReadyBadge?, words: String) =
            org.ngram.look.Wish.read(Club.Entry(id, Demo.EVA, "Ева Лин", "", now - 100 * id), org.ngram.look.Wish.write(kind, badge, words))
        return org.ngram.admin.Requests.gather(
            offers, listOf(report(4, Demo.ALICE, "Алиса Морозова", "Просит прислать код из SMS"), report(5, Demo.MARK, "Марк Соколов", "")),
            listOfNotNull(wish(6, org.ngram.look.Wish.Kind.LOOK, null, "Веду канал о дизайне, хочу оформить профиль"), wish(7, org.ngram.look.Wish.Kind.BADGE, org.ngram.admin.ReadyBadge.DESIGNER, "Нарисовала три иконки для приложения")),
            listOf(Club.Entry(8, Demo.MARK, "Марк Соколов", "Добавьте быстрый переход к непрочитанным", now - 20_000, 3)),
        )
    }

    fun wall(dialog: Long): List<Club.Entry>? {
        if (!Demo.on()) return null
        val now = Demo.now()
        if (dialog == Demo.ALICE) return written + listOf(
            Club.Entry(12, Demo.MARK, "Марк Соколов", "", now - 100, media = listOf(voice(904, 47.0, null))),
            Club.Entry(11, Demo.EVA, "Ева Лин", "", now - 200, 1, media = listOf(round(903))),
            Club.Entry(10, Demo.SASHA, "Саша Дизайн", "Снимки с прогулки, держи на память", now - 400, 3, media = listOf(message(900, Demo.picture(1)), message(901, Demo.picture(2)), message(902, DemoClips.media(1, 9, 7)))),
            Club.Entry(6, Demo.SASHA, "Саша Дизайн", "Поддерживаю!", now - 600, reply = 3),
            Club.Entry(5, Demo.MARK, "Марк Соколов", "«Один дома» — и какао", now - 1800, 4, true, answer = Wall.mark("Какой фильм посмотреть на праздниках?")),
            Club.Entry(4, ME, "Максим Демо", "С наступающим! Пусть в новом году всё получится.", now - 7200, 2),
            Club.Entry(3, Demo.EVA, "Ева Лин", "Спасибо за помощь с проектом. Без тебя мы бы не успели к сроку, а так всё сдали и даже осталось время на прогулку.", now - 90000, 12),
        )
        if (dialog == Wall.COMMON) return all + listOf(
            Club.Entry(27, Demo.EVA, "Ева Лин", "Привет всем! Кто тоже встречает Новый год с Ngram?", now - 300, 12, true),
            Club.Entry(28, Demo.ALICE, "Алиса Морозова", "Я! И ёлка уже наряжена", now - 200, 3, reply = 27),
            Club.Entry(26, Demo.SASHA, "Саша Дизайн", "", now - 900, 5, media = listOf(message(910, Demo.picture(4)))),
            Club.Entry(25, Demo.MARK, "Марк Соколов", "Собрал плейлист для дороги, делюсь", now - 5000, 2, media = listOf(voice(911, 18.0, null))),
        )
        return if (dialog == -Demo.NEWS) listOf(Club.Entry(9, Demo.MARK, "Марк Соколов", "Лучший канал с новостями, читаю каждый день.", now - 4000, 7)) else emptyList()
    }

    private val written = ArrayList<Club.Entry>()
    private val all = ArrayList<Club.Entry>()

    private fun message(id: Int, media: TLRPC.MessageMedia, path: String? = null) = MessageObject(UserConfig.selectedAccount, TLRPC.TL_message().apply {
        this.id = id
        dialog_id = Demo.ALICE
        peer_id = TLRPC.TL_peerUser().apply { user_id = Demo.ALICE }
        from_id = TLRPC.TL_peerUser().apply { user_id = Demo.ALICE }
        message = ""
        date = Demo.now()
        attachPath = path
        this.media = media
    }, false, true)

    private fun round(id: Int): MessageObject {
        val media = DemoClips.media(2, 9, 8)
        (media.document.attributes.first { it is TLRPC.TL_documentAttributeVideo }).apply { round_message = true; w = 400; h = 400 }
        return message(id, media)
    }

    private fun file(mime: String, one: TLRPC.DocumentAttribute, from: File?) = TLRPC.TL_messageMediaDocument().apply {
        flags = 1
        document = TLRPC.TL_document().apply {
            id = 899_000 + (one.duration * 1000).toLong()
            file_reference = ByteArray(0)
            dc_id = 2
            mime_type = mime
            attributes.add(one)
            size = 1
            from?.let { DemoClips.place(this, it) }
        }
    }

    private fun voice(id: Int, length: Double, from: File?, wave: ByteArray? = ByteArray(63) { (it * 73 + it * it * 11).toByte() }) =
        message(id, file("audio/ogg", TLRPC.TL_documentAttributeAudio().apply { voice = true; duration = length; waveform = wave }, from))

    /** What would go to the group is put on the invented wall, from the very files that would be uploaded. */
    internal fun post(dialog: Long, text: String, reply: Int, answer: String?, ready: List<Pieces.Ready>): Boolean {
        if (!Demo.on()) return false
        val id = 1000 + (written.size + all.size) * 10
        val media = ready.mapIndexed { i, one ->
            android.util.Log.i("ngram.wall", "${one.draft.kind} ${one.file.length()} ${one.w}x${one.h} ${one.length} thumb=${one.thumb?.length()} wave=${one.draft.wave?.size}")
            when (one.draft.kind) {
                Pieces.Kind.VOICE -> voice(id + i + 1, one.length, one.file, one.draft.wave)
                Pieces.Kind.PHOTO -> message(id + i + 1, Demo.picture(3 + i))
                else -> message(id + i + 1, file("video/mp4", TLRPC.TL_documentAttributeVideo().apply {
                    round_message = one.draft.kind == Pieces.Kind.ROUND
                    supports_streaming = true
                    w = one.w; h = one.h; duration = one.length
                }, one.file))
            }
        }
        (if (dialog == Demo.ALICE) written else if (dialog == Wall.COMMON) all else return true).add(0, Club.Entry(id, ME, "Максим Демо", text, Demo.now(), reply = reply, answer = answer, media = media))
        return true
    }

    /** Two places as they should be and three that are not. */
    internal fun places(): List<org.ngram.admin.Setup.State>? {
        if (!Demo.on()) return null
        fun seen(id: Long, title: String, name: String, group: Boolean = false, muted: Boolean = false) = org.ngram.admin.Setup.Seen(id, title, name, group, true, true, muted)
        fun kept(one: org.ngram.admin.Setup.Seen) = org.ngram.admin.Vault.Place(one.name, one.id)
        val panel = seen(1, "Данные Ngram", "")
        val club = seen(Demo.NEWS, "Сообщество Ngram", "ngram_demo", true, true)
        return listOf(
            org.ngram.admin.Setup.judge(org.ngram.admin.Setup.What.PANEL, kept(panel), panel, null),
            org.ngram.admin.Setup.State(org.ngram.admin.Setup.What.GITHUB, org.ngram.admin.Setup.Level.GOOD),
            org.ngram.admin.Setup.judge(org.ngram.admin.Setup.What.CLUB, kept(club), club, null),
            org.ngram.admin.Setup.judge(org.ngram.admin.Setup.What.NEWS, null, null, null).also { it.step?.name = "ngram_news" },
            org.ngram.admin.Setup.judge(org.ngram.admin.Setup.What.SERVICE, null, null, seen(3, "Ngram · служебный", "")),
        )
    }

    /** A message that somebody has sent as a card: its words and, after a zero, the link in its first letter. */
    @JvmStatic
    fun card(): String = org.ngram.unwrap.Sending.demo()
}
