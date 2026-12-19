package com.figlock.android.autofill

import com.figlock.android.vault.ItemKind
import com.figlock.android.vault.VaultItem
import java.net.URI

/**
 * What is asking to be filled: a web page (the host the browser reports) or an app (its package name). ADR-0055
 * decision 7: an app is never matched to a website on its own, because a package name says nothing about the site.
 */
sealed interface FillTarget {
    data class Web(
        val host: String,
    ) : FillTarget

    data class App(
        val packageName: String,
    ) : FillTarget
}

/** The scheme of an item website that names an Android app, as Google's password manager writes it. */
const val APP_SCHEME = "androidapp://"

/** The host of [url] in lower case without a leading `www.`, or null when it has none. A bare `example.com` counts. */
fun hostOf(url: String): String? {
    val text = url.trim()
    if (text.isEmpty() || text.startsWith(APP_SCHEME, ignoreCase = true)) return null
    val withScheme = if ("://" in text) text else "https://$text"
    val host = runCatching { URI(withScheme).host }.getOrNull() ?: return null
    return host.lowercase().removePrefix("www.").takeIf { it.isNotEmpty() }
}

/** The package name an item website like `androidapp://com.example.app` names, or null. */
fun appOf(url: String): String? =
    url
        .trim()
        .takeIf { it.startsWith(APP_SCHEME, ignoreCase = true) }
        ?.substring(APP_SCHEME.length)
        ?.substringBefore('/')
        ?.takeIf { it.isNotEmpty() }

/** True when this login's websites include the one being filled. A sign-in on a subdomain matches its parent site. */
fun matches(
    item: VaultItem,
    target: FillTarget,
): Boolean {
    if (item.kind != ItemKind.Login || item.isDeleted) return false
    return when (target) {
        is FillTarget.Web -> {
            val asked = target.host.lowercase().removePrefix("www.")
            item.websites.any { url ->
                val host = hostOf(url)
                appOf(url) == null && host != null && (asked == host || asked.endsWith(".$host"))
            }
        }

        is FillTarget.App -> {
            item.websites.any { appOf(it) == target.packageName }
        }
    }
}

/** The logins to offer for [target], the most recently changed first, at most [limit]. */
fun candidates(
    items: List<VaultItem>,
    target: FillTarget,
    limit: Int = MAX_OFFERED,
): List<VaultItem> =
    items
        .filter { matches(it, target) }
        .sortedByDescending { it.updatedMs }
        .take(limit)

const val MAX_OFFERED = 5

/**
 * Who is asking a Credential Manager request: the web origin when the caller is a browser the platform trusts to say
 * (its allow-list matched, so [origin] is set), else the app's package. An origin that is not a web address gets no
 * target, so nothing is offered. A package name is never matched to a website (ADR-0055 decision 7).
 */
fun targetFor(
    packageName: String,
    origin: String?,
): FillTarget? {
    if (origin == null) return FillTarget.App(packageName)
    return hostOf(origin)?.let(FillTarget::Web)
}
