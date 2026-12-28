/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.debug

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.util.Base64
import okio.Buffer
import org.ngram.photos.PictureService
import org.ngram.photos.StoryAi
import java.io.ByteArrayOutputStream

/** Checks of how a photo is cut out for a service, asked for and put back. */
object PictureChecks {
    private fun same(name: String, got: Any?, right: Any?) = check(got == right) { "$name: $got instead of $right" }

    private fun ask(url: String): Pair<String, String> {
        val service = PictureService.of(url) ?: return "none" to ""
        val made = service.request("secret", service.model, "a cat", byteArrayOf(1), { byteArrayOf(2) }, { byteArrayOf(3) })
        val body = Buffer().also { made.body!!.writeTo(it) }.readUtf8()
        val key = if (made.header("x-goog-api-key") != null) "goog" else made.header("Authorization")
        return "${made.url} $key" to body
    }

    fun run() {
        val gemini = ask("https://generativelanguage.googleapis.com/v1beta/openai/")
        same("gemini", gemini.first, "https://generativelanguage.googleapis.com/v1beta/models/gemini-nano-banana-3:generateContent goog")
        check(gemini.second.contains("\"inline_data\"") && gemini.second.contains("a cat") && !gemini.second.contains("secret")) { "gemini body" }
        val router = ask("https://openrouter.ai/api/v1/chat/completions")
        same("openrouter", router.first, "https://openrouter.ai/api/v1/images Bearer secret")
        check(router.second.contains("input_references") && router.second.contains("base64,")) { "openrouter body" }
        val open = ask("https://api.openai.com/v1")
        same("openai", open.first, "https://api.openai.com/v1/images/edits Bearer secret")
        check(open.second.contains("name=\"mask\"") && open.second.contains("1024x1024")) { "openai body" }
        same("own server", ask("https://my.example/v1/").first, "https://my.example/v1/images/edits Bearer secret")
        same("perplexity", ask("https://api.perplexity.ai/v1/agent").first, "none")
        same("no plain http", ask("http://my.example/v1").first, "none")
        same("a look-alike", ask("https://openrouter.ai.my.example/v1").first, "https://openrouter.ai.my.example/v1/images/edits Bearer secret")

        val data = Base64.encodeToString(byteArrayOf(5, 6), Base64.NO_WRAP)
        same("answer of openai", PictureService.read("{\"data\":[{\"b64_json\":\"$data\"}]}").bytes?.toList(), listOf<Byte>(5, 6))
        same("address", PictureService.read("{\"data\":[{\"url\":\"https://a/b.png\"}]}").url, "https://a/b.png")
        same("answer of gemini", PictureService.read("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"},{\"inlineData\":{\"data\":\"$data\"}}]}}]}").bytes?.toList(), listOf<Byte>(5, 6))
        same("words instead", PictureService.read("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"I cannot\"}]}}]}").problem, "I cannot")
        same("error", PictureService.read("[{\"error\":{\"message\":\"bad key\"}}]").problem, "bad key")

        val photo = Bitmap.createBitmap(900, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val place = RectF(700f, 1400f, 880f, 1580f)
        val part = Path().apply { addOval(place, Path.Direction.CW) }
        val square = StoryAi.square(photo.width, photo.height, place)
        check(square.width() == square.height() && square.left >= 0 && square.right <= 900 && square.bottom <= 1600 && square.contains(place)) { "square $square" }
        val whole = StoryAi.square(900, 1600, RectF(0f, 100f, 900f, 1500f))
        same("the whole photo", whole, RectF(-350f, 0f, 1250f, 1600f))
        val piece = StoryAi.piece(photo, square)
        val x = ((place.centerX() - square.left) / square.width() * StoryAi.SENT).toInt()
        val y = ((place.centerY() - square.top) / square.height() * StoryAi.SENT).toInt()
        same("cut out", Color.alpha(StoryAi.marked(piece, part, square, true).getPixel(x, y)), 0)
        same("painted over", StoryAi.marked(piece, part, square, false).getPixel(x, y), Color.MAGENTA)
        val answer = ByteArrayOutputStream()
        Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, answer)
        for (area in listOf(square, whole)) {
            val done = StoryAi.blend(photo, part, area, answer.toByteArray())
            same("inside", done.getPixel(790, 1490), Color.RED)
            same("outside", done.getPixel(600, 1300), Color.BLUE)
            same("size", "${done.width}x${done.height}", "900x1600")
        }
    }
}
