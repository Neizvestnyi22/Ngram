/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import org.telegram.tgnet.TLRPC

/** A message with a bold head, rows of "name: value" and lines of code. */
class Words(title: String = "") {
    private val text = StringBuilder()
    val entities = ArrayList<TLRPC.MessageEntity>()

    init {
        if (title.isNotEmpty()) mark(TLRPC.TL_messageEntityBold(), title)
    }

    val length get() = text.length

    private fun mark(entity: TLRPC.MessageEntity, words: String) {
        entity.offset = text.length
        text.append(words)
        entity.length = words.length
        if (words.isNotEmpty()) entities.add(entity)
    }

    private fun next(count: Int) {
        if (text.isNotEmpty()) repeat(count) { text.append('\n') }
    }

    /** Words of their own, with an empty line before them. */
    fun line(words: String) = apply {
        if (words.isBlank()) return@apply
        next(2)
        text.append(words)
    }

    fun head(words: String) = apply {
        next(2)
        mark(TLRPC.TL_messageEntityBold(), words)
    }

    fun row(name: String, value: Any?) = apply {
        val words = value?.toString().orEmpty()
        if (words.isEmpty()) return@apply
        next(1)
        text.append(name).append(": ")
        mark(TLRPC.TL_messageEntityBold(), words)
    }

    fun code(words: String) = apply {
        if (words.isBlank()) return@apply
        next(2)
        mark(TLRPC.TL_messageEntityPre().apply { language = "" }, words)
    }

    /** Puts a sign before everything and a word for the search after it. */
    fun signed(sign: String, tag: String) = apply {
        if (sign.isNotEmpty()) {
            text.insert(0, "$sign ")
            entities.forEach { it.offset += sign.length + 1 }
        }
        line("#$tag")
    }

    fun cut(most: Int) = apply {
        if (text.length <= most) return@apply
        text.setLength(most)
        text.append('…')
        entities.removeAll { it.offset >= most }
        entities.forEach { it.length = minOf(it.length, most - it.offset) }
    }

    override fun toString() = text.toString()
}
