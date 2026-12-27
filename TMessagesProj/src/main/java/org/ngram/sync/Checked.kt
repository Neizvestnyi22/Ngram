/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.sync

import org.json.JSONObject
import org.ngram.debug.Checks.same

/** Checks of the sync that need no network. */
internal object Checked {
    fun run() {
        val key = Envelope.newKey("right password")
        val text = "topics, тема, 🎬 ".repeat(500)
        val file = Envelope.close(text, key)
        same("opened again", Envelope.open(file, key), text)
        same("nothing readable", "topics" in file, false)
        val head = Envelope.head(file)!!
        same("opened on another phone", Envelope.open(file, Envelope.key("right password", head.first, head.second)), text)
        same("wrong password", Envelope.open(file, Envelope.key("wrong password", head.first, head.second)), null)
        val data = JSONObject(file)
        val bytes = Envelope.decode(data.getString("data"))
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 1).toByte()
        same("changed by somebody", Envelope.open(data.put("data", Envelope.encode(bytes)).toString(), key), null)
        same("weakened", Envelope.head(JSONObject(file).put("rounds", 1).toString()), null)
        same("two files differ", Envelope.close(text, key) == file, false)

        same("first phone", Merge.choose("a", null, null, 5, 0, false), Merge.Side.HERE)
        same("new phone", Merge.choose("a", null, "b", 9, 5, true), Merge.Side.THERE)
        same("changed here", Merge.choose("b", "a", "a", 9, 5, false), Merge.Side.HERE)
        same("changed there", Merge.choose("a", "a", "b", 9, 5, false), Merge.Side.THERE)
        same("changed on both, there later", Merge.choose("b", "a", "c", 5, 9, false), Merge.Side.THERE)
        same("nothing new", Merge.choose("a", "x", "a", 5, 9, false), Merge.Side.SAME)

        // what is read is the same after it has been through a file
        val section = Sections.here().first()
        val values = Sections.read(section)
        same("print survives the way", Sections.print(JSONObject(values.toString())), Sections.print(values))
    }
}
