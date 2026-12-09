package io.hibira.livechat

import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Hibira Live Chat inside your app: the workspace's chat, full screen, with
 * the same AI assistant, team inbox, business hours and look as on your
 * website. Add the app's package name in Live Chat › Mobile apps first; each
 * app counts as one site of your plan.
 *
 * ```kotlin
 * HibiraLiveChat.open(context, LiveChatOptions(workspace = "ws_..."))
 * ```
 */
data class LiveChatOptions(
    /** The workspace ID (Live Chat › Widget). */
    val workspace: String,
    /** The app's ID as listed in Mobile apps; the package name by default. */
    val appId: String? = null,
    /** Your signed-in user, verified with a hash your server makes; null for a guest. */
    val user: LiveChatUser? = null,
    /** A guest's name and email, when the app knows them (not verified). */
    val name: String? = null,
    val email: String? = null,
    /** The screen that opened the chat ("orders/42"); the team sees app://<package>/<screen>. */
    val screen: String? = null,
    /** "sales" marks a new conversation as a sales inquiry. */
    val topic: String? = null,
    /** The chat's language (BCP 47: "ja", "zh-TW"); the device's by default. */
    val language: String? = null,
    /** A colour that wins over the workspace's ("#e5484d"). */
    val color: String? = null,
    /** Live Chat's address; change it only for a self-hosted Hibira. */
    val baseUrl: String = DEFAULT_BASE_URL,
) : java.io.Serializable

/**
 * A signed-in user of your app. [hash] is HMAC-SHA256 of [id] with the
 * workspace's identity secret (Live Chat › Widget › Verified visitors),
 * made on your server, never in the app.
 */
data class LiveChatUser(
    val id: String,
    val hash: String,
    val name: String? = null,
    val email: String? = null,
) : java.io.Serializable

/** What the chat tells the app. */
sealed class LiveChatEvent {
    /** The chat has loaded. */
    object Ready : LiveChatEvent()
    /** The visitor closed the chat. */
    object Close : LiveChatEvent()
    /** The team (or the AI assistant) wrote: [text] is the first 140 characters. */
    data class Message(val name: String, val text: String) : LiveChatEvent()
}

const val DEFAULT_BASE_URL = "https://api.hibira.io/live-chat"

object LiveChatUrls {
    /**
     * The page the web view loads: /w/app/<workspace>?app=<id>, with the
     * visitor's details after "#", which never reach a server log.
     */
    fun url(o: LiveChatOptions, appId: String, deviceLanguage: String = Locale.getDefault().toLanguageTag()): String {
        val base = o.baseUrl.trimEnd('/')
        val lang = o.language ?: deviceLanguage
        val sb = StringBuilder(base).append("/w/app/").append(esc(o.workspace))
            .append("?app=").append(esc((o.appId ?: appId).lowercase(Locale.ROOT)))
        if (lang.isNotEmpty()) sb.append("&lang=").append(esc(lang))
        val f = mutableListOf<Pair<String, String>>()
        val u = o.user
        if (u != null) {
            f += "user_id" to u.id
            f += "user_hash" to u.hash
            (u.name ?: o.name)?.let { f += "name" to it }
            (u.email ?: o.email)?.let { f += "email" to it }
        } else {
            o.name?.let { f += "name" to it }
            o.email?.let { f += "email" to it }
        }
        o.screen?.let { f += "screen" to it }
        o.topic?.let { f += "topic" to it }
        o.color?.let { f += "color" to it }
        if (f.isNotEmpty()) sb.append('#').append(f.joinToString("&") { esc(it.first) + "=" + esc(it.second) })
        return sb.toString()
    }

    /** The event in a message from the page's bridge, null for anything else. */
    fun event(json: String): LiveChatEvent? {
        val o = try {
            Json.parseToJsonElement(json) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        fun str(k: String) = (o[k])?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() } ?: ""
        return when (str("type")) {
            "ready" -> LiveChatEvent.Ready
            "close" -> LiveChatEvent.Close
            "message" -> LiveChatEvent.Message(str("name"), str("text"))
            else -> null
        }
    }

    /**
     * Whether a link stays in the web view (Live Chat's own page) or goes to
     * the system (links in messages, files, the privacy policy).
     */
    fun staysInChat(url: String, o: LiveChatOptions): Boolean {
        val u = runCatching { URI(url) }.getOrNull() ?: return false
        if (u.scheme == "about" || u.scheme == "blob" || u.scheme == "data") return true
        val b = runCatching { URI(o.baseUrl.trimEnd('/')) }.getOrNull() ?: return false
        return u.scheme == b.scheme && u.host == b.host && u.port == b.port &&
            (u.rawPath ?: "").startsWith((b.rawPath ?: "") + "/w/app/")
    }

    private fun esc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("%7E", "~")
}
