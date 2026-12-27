/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.sync

import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.telegram.messenger.BuildConfig
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The few requests to GitHub that the sync needs. The token goes only to api.github.com. */
internal object Hub {

    class Code(val user: String, val device: String, val address: String, val pause: Int, val until: Long)
    class Refused(val code: Int) : IOException("GitHub answered $code")

    const val FILE = "ngram-sync.json"
    private const val ABOUT = "Ngram: encrypted settings"

    /** The number of the app at GitHub. It is not a secret; without it a token can still be entered by hand. */
    val client: String get() = BuildConfig.NGRAM_GITHUB_CLIENT_ID

    private val http by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).followRedirects(false).build() }

    internal fun send(request: Request): String = http.newCall(request).execute().use { response ->
        val text = response.body.string()
        if (!response.isSuccessful) throw Refused(response.code)
        text
    }

    // signing in

    fun askCode(): Code {
        val answer = JSONObject(send(Request.Builder().url("https://github.com/login/device/code").header("Accept", "application/json").post(FormBody.Builder().add("client_id", client).add("scope", "gist").build()).build()))
        val address = answer.getString("verification_uri")
        // the page where the code is entered can only be GitHub's own
        if (address.toHttpUrl().host != "github.com") throw IOException("Unexpected address")
        return Code(answer.getString("user_code"), answer.getString("device_code"), address, answer.optInt("interval", 5), System.currentTimeMillis() + answer.optLong("expires_in", 900) * 1000)
    }

    /** The token, or null while the code has not been entered yet; throws when it will not be. */
    fun askToken(code: Code): Pair<String?, Int> {
        val answer = JSONObject(send(Request.Builder().url("https://github.com/login/oauth/access_token").header("Accept", "application/json").post(
            FormBody.Builder().add("client_id", client).add("device_code", code.device).add("grant_type", "urn:ietf:params:oauth:grant-type:device_code").build()
        ).build()))
        answer.optString("access_token").takeIf { it.isNotEmpty() }?.let { return it to 0 }
        return when (answer.optString("error")) {
            "authorization_pending" -> null to code.pause
            "slow_down" -> null to answer.optInt("interval", code.pause + 5)
            else -> throw IOException("Refused")
        }
    }

    // the file

    internal fun api(path: String, token: String) = Request.Builder().url("https://api.github.com$path")
        .header("Accept", "application/vnd.github+json").header("X-GitHub-Api-Version", "2022-11-28").header("User-Agent", "Ngram").header("Authorization", "Bearer $token")

    fun name(token: String): String = JSONObject(send(api("/user", token).build())).getString("login")

    /** The number of the gist with our file, if there is one. */
    fun find(token: String): String? {
        for (page in 1..5) {
            val list = JSONArray(send(api("/gists?per_page=100&page=$page", token).build()))
            for (i in 0 until list.length()) {
                val gist = list.getJSONObject(i)
                if (gist.getJSONObject("files").has(FILE) && !gist.optBoolean("public")) return gist.getString("id")
            }
            if (list.length() < 100) return null
        }
        return null
    }

    fun read(token: String, id: String): String? {
        val file = JSONObject(send(api("/gists/$id", token).build())).getJSONObject("files").optJSONObject(FILE) ?: return null
        if (!file.optBoolean("truncated")) return file.getString("content")
        // a long file is read from another address, which has to be GitHub's and does not get the token
        val address = file.getString("raw_url").toHttpUrl()
        if (!address.isHttps || address.host != "gist.githubusercontent.com") throw IOException("Unexpected address")
        return send(Request.Builder().url(address).header("User-Agent", "Ngram").build())
    }

    private fun body(content: String) = JSONObject().put("description", ABOUT).put("files", JSONObject().put(FILE, JSONObject().put("content", content)))

    fun create(token: String, content: String): String =
        JSONObject(send(api("/gists", token).post(body(content).put("public", false).toString().toRequestBody(JSON)).build())).getString("id")

    fun write(token: String, id: String, content: String) {
        send(api("/gists/$id", token).patch(body(content).toString().toRequestBody(JSON)).build())
    }

    fun delete(token: String, id: String) {
        send(api("/gists/$id", token).delete().build())
    }

    private val JSON = "application/json".toMediaType()

    internal fun json(body: JSONObject) = body.toString().toRequestBody(JSON)
}
