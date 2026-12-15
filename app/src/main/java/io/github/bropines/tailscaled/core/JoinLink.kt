package io.github.bropines.tailscaled.core

import io.github.bropines.tailscaled.admin.profile.BaseUrlRules
import java.net.URI
import java.net.URLDecoder

/**
 * `tailsocks://join?server=<control server>&key=<auth key>`: a tailnet to join,
 * as an admin console such as Headplane hands it out — a button on the phone
 * that made it, a QR code for another one. The link only opens a confirmation
 * (ui/JoinActivity.kt); the device signs in after a tap there, by the road a
 * key from a television setup session takes (KeyHandover.join).
 *
 * Nothing here touches Android, so it is tested on the JVM (JoinLinkTest).
 */
object JoinLink {
    const val HOST = "join"

    data class Request(
        /** The control server, as BaseUrlRules gives it back: https, or http to a private host. */
        val server: String,
        val key: String,
        /**
         * Where the app checks for its own updates once joined: an admin console that hosts
         * TailSocks (Headplane's `<base>/api/tailsocks`). https only; anything else is dropped,
         * and the link still joins.
         */
        val updates: String? = null,
    ) {
        /** The server's host, for the screen. */
        val serverHost: String get() = URI(server).host ?: server

        /** The update source's host, for the screen. */
        val updatesHost: String? get() = updates?.let { URI(it).host }
    }

    enum class Problem {
        /** Not a `tailsocks://join` link at all. */
        NOT_A_JOIN_LINK,
        MISSING_SERVER,
        /** Malformed, or plain http to a public address. */
        BAD_SERVER,
        MISSING_KEY,
        /** Not something that signs a device in: spaces, too long, an API token. */
        BAD_KEY,
    }

    sealed class Parsed {
        data class Ok(val request: Request) : Parsed()
        data class Invalid(val problem: Problem) : Parsed()
    }

    fun parse(link: String): Parsed {
        val uri = runCatching { URI(link.trim()) }.getOrNull()
            ?: return Parsed.Invalid(Problem.NOT_A_JOIN_LINK)
        if (!uri.scheme.equals("tailsocks", ignoreCase = true) || uri.host != HOST) {
            return Parsed.Invalid(Problem.NOT_A_JOIN_LINK)
        }
        val query = queryOf(uri.rawQuery)
        val rawServer = query["server"].orEmpty()
        if (rawServer.isBlank()) return Parsed.Invalid(Problem.MISSING_SERVER)
        val server = when (val checked = BaseUrlRules.check(normalizeLoginServer(rawServer))) {
            is BaseUrlRules.Result.Ok -> checked.url
            is BaseUrlRules.Result.Invalid -> return Parsed.Invalid(Problem.BAD_SERVER)
        }
        val key = query["key"].orEmpty().trim()
        if (key.isEmpty()) return Parsed.Invalid(Problem.MISSING_KEY)
        if (!KeyField.of(key).sendable) return Parsed.Invalid(Problem.BAD_KEY)
        return Parsed.Ok(Request(server, key, updateSource(query["updates"])))
    }

    /** An https URL with a host and no query or fragment, without its trailing slash; else null. */
    fun updateSource(raw: String?): String? {
        val text = raw?.trim()?.trimEnd('/').orEmpty()
        if (text.isEmpty()) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrEmpty()) return null
        if (uri.rawQuery != null || uri.rawFragment != null || uri.rawUserInfo != null) return null
        return text
    }

    /** The first value of each parameter, decoded. */
    private fun queryOf(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (part in raw.split('&')) {
            val name = part.substringBefore('=')
            val value = part.substringAfter('=', "")
            val decodedName = runCatching { URLDecoder.decode(name, "UTF-8") }.getOrNull() ?: continue
            val decodedValue = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull() ?: continue
            out.putIfAbsent(decodedName, decodedValue)
        }
        return out
    }
}
