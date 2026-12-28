/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.photos

import android.util.Base64
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * How each service wants to be asked to change a picture, and where the new picture is in its answer.
 * [hole] is the picture with a transparent place, [mark] is the picture with that place painted over.
 */
class PictureService private constructor(private val way: Way, private val base: HttpUrl) {

    enum class Way { OPENAI, GEMINI, OPENROUTER, OWN }

    val host: String get() = base.host

    /** The model to use until the user names another one. */
    val model: String
        get() = when (way) {
            Way.OPENAI, Way.OWN -> "gpt-image-2.6-flare"
            Way.GEMINI -> "gemini-nano-banana-3"
            Way.OPENROUTER -> "google/gemini-nano-banana-3"
        }

    /** Whether a model saved by an older version, which knew only one way of asking, still means something here. */
    fun keeps(old: String?) = !old.isNullOrBlank() && old != RETIRED && (way == Way.OPENAI || way == Way.OWN)

    fun request(key: String?, model: String, wish: String, photo: ByteArray, hole: () -> ByteArray, mark: () -> ByteArray): Request {
        val request = Request.Builder()
        when (way) {
            Way.OPENAI, Way.OWN -> {
                val form = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("model", model)
                    .addFormDataPart("prompt", wish)
                    .addFormDataPart("n", "1")
                if (way == Way.OPENAI) form.addFormDataPart("size", "${StoryAi.SENT}x${StoryAi.SENT}")
                form.addFormDataPart("image", "photo.png", photo.toRequestBody(PNG))
                form.addFormDataPart("mask", "mask.png", hole().toRequestBody(PNG))
                request.url(base.newBuilder().addPathSegments("images/edits").build()).post(form.build())
            }
            Way.GEMINI -> {
                val parts = JSONArray().put(JSONObject().put("text", words(wish)))
                for (picture in arrayOf(photo, mark())) {
                    parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/png").put("data", text(picture))))
                }
                val body = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                    .put("generationConfig", JSONObject().put("imageConfig", JSONObject().put("aspectRatio", "1:1")))
                request.url(base.newBuilder().addPathSegments("models/${model.removePrefix("models/")}:generateContent").build())
                    .post(body.toString().toRequestBody(JSON))
            }
            Way.OPENROUTER -> {
                val pictures = JSONArray()
                for (picture in arrayOf(photo, mark())) {
                    pictures.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/png;base64," + text(picture))))
                }
                val body = JSONObject().put("model", model).put("prompt", words(wish)).put("aspect_ratio", "1:1").put("input_references", pictures)
                request.url(base.newBuilder().addPathSegment("images").build()).post(body.toString().toRequestBody(JSON))
            }
        }
        if (!key.isNullOrBlank()) {
            if (way == Way.GEMINI) request.header("x-goog-api-key", key) else request.header("Authorization", "Bearer $key")
        }
        return request.build()
    }

    private fun words(wish: String) = "Edit the first picture. The second picture is the same one with the area to change painted solid magenta. " +
        "Change only that area so that it shows this: $wish\n" +
        "Match the light, the perspective and the style of the photo. Leave everything outside the area, the framing and the size exactly as they are, " +
        "and leave no magenta. Answer with the edited picture only."

    /** The new picture as bytes or as an address, or what the service said instead of it. */
    class Answer(val bytes: ByteArray?, val url: String?, val problem: String?)

    companion object {
        private const val RETIRED = "gpt-image-1"
        private val PNG = "image/png".toMediaType()
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /** Null when the service has no way to change pictures. */
        @JvmStatic
        fun of(url: String?): PictureService? {
            var address = url?.trim()?.trimEnd('/') ?: return null
            for (end in arrayOf("/chat/completions", "/responses", "/openai")) address = address.removeSuffix(end)
            val base = address.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return null
            val host = base.host
            fun at(name: String) = host == name || host.endsWith(".$name")
            return when {
                at("perplexity.ai") -> null
                at("generativelanguage.googleapis.com") -> PictureService(Way.GEMINI, base)
                at("openrouter.ai") -> PictureService(Way.OPENROUTER, base)
                at("openai.com") -> PictureService(Way.OPENAI, base)
                else -> PictureService(Way.OWN, base)
            }
        }

        private fun text(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

        @JvmStatic
        fun read(body: String): Answer {
            val root = JSONTokener(body).nextValue().let { if (it is JSONArray) it.optJSONObject(0) else it as? JSONObject }
                ?: return Answer(null, null, null)
            root.opt("error")?.takeIf { it != JSONObject.NULL }?.let {
                return Answer(null, null, (it as? JSONObject)?.optString("message") ?: it.toString())
            }
            root.optJSONArray("data")?.optJSONObject(0)?.let { made ->
                made.optString("b64_json").takeIf { it.isNotEmpty() }?.let { return Answer(Base64.decode(it, Base64.DEFAULT), null, null) }
                made.optString("url").takeIf { it.isNotEmpty() }?.let { url ->
                    return if (url.startsWith("data:")) Answer(Base64.decode(url.substringAfter(','), Base64.DEFAULT), null, null) else Answer(null, url, null)
                }
            }
            var said: String? = null
            val parts = root.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            for (i in 0 until (parts?.length() ?: 0)) {
                val part = parts!!.optJSONObject(i) ?: continue
                if (part.optBoolean("thought")) continue
                val data = (part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data"))?.optString("data")
                if (!data.isNullOrEmpty()) return Answer(Base64.decode(data, Base64.DEFAULT), null, null)
                part.optString("text").takeIf { it.isNotBlank() }?.let { said = it }
            }
            return Answer(null, null, said ?: root.optJSONObject("promptFeedback")?.optString("blockReason"))
        }
    }
}
