package com.figlock.android.vault

import uniffi.figlock_ffi.ItemSummary

/** What kind of item a row is. Names follow the iPhone app. */
enum class ItemKind(
    val wire: String,
    val displayName: String,
) {
    Login("login", "Password"),
    Token("token", "API token"),
    Note("note", "Note"),
    Env("env", "Environment"),
    Ssh("ssh", "SSH key"),
    Document("doc", "Document"),
    ;

    companion object {
        /** An unknown type name is shown as a document, as on iOS. */
        fun ofWire(wire: String): ItemKind = entries.firstOrNull { it.wire == wire } ?: Document
    }
}

/**
 * One item as the list and detail screens show it: the non-secret fields and the names of the secret ones. A secret
 * value is never in here; it comes out of the session through [SecretReveal] or a copy.
 */
data class VaultItem(
    val id: String,
    val kind: ItemKind,
    val updatedMs: Long,
    val fields: Map<String, String>,
    val secretFields: List<String>,
    val isDeleted: Boolean = false,
) {
    val title: String get() = fields["title"].orEmpty().ifEmpty { "Untitled" }

    /** The second line of a row: the username of a login, the provider of a token, otherwise the website or type. */
    val subtitle: String
        get() {
            for (name in listOf("username", "provider")) fields[name]?.takeIf { it.isNotEmpty() }?.let { return it }
            return websites.firstOrNull() ?: kind.displayName
        }

    /** The urls of the item, in the order of their field ids. */
    val websites: List<String>
        get() =
            fields
                .filterKeys { it.startsWith("url/") }
                .toSortedMap()
                .values
                .toList()

    val tags: List<String>
        get() =
            fields.keys
                .filter { it.startsWith("tags/") }
                .map { it.removePrefix("tags/") }
                .sorted()

    /** A file held by a document item (ADR-0024). Its contents are the secret field `file/<id>/data`. */
    data class AttachedFile(
        val id: String,
        val name: String,
        val mime: String,
    ) {
        val dataField: String get() = "file/$id/data"
    }

    val files: List<AttachedFile>
        get() =
            fields.keys
                .filter { it.startsWith("file/") && it.endsWith("/name") }
                .sorted()
                .map { key ->
                    val id = key.removePrefix("file/").removeSuffix("/name")
                    AttachedFile(id, fields[key].orEmpty(), fields["file/$id/mime"].orEmpty())
                }

    /** The secrets the detail screen shows with show and copy: all but the contents of files. */
    val textSecretFields: List<String>
        get() = secretFields.filterNot { it.startsWith("file/") && it.endsWith("/data") }

    /** The secret a "Copy password" shortcut copies: the password of a login, else the first secret shown. */
    val copyableSecretField: String?
        get() = if ("password" in textSecretFields) "password" else textSecretFields.firstOrNull()

    /** The name of one of this item's secrets for people: a custom field by the name it was given. */
    fun labelForSecret(name: String): String {
        if (name.startsWith("custom/") && name.endsWith("/value")) {
            val id = name.removePrefix("custom/").removeSuffix("/value")
            fields["custom/$id/name"]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return when {
            name == "password" -> "Password"
            name == "totp" -> "One-time code secret"
            name == "token" -> "Token"
            name == "private_key" -> "Private key"
            name == "passphrase" -> "Passphrase"
            name.startsWith("env/") -> name.removePrefix("env/")
            name.startsWith("file/") -> "File"
            name.startsWith("custom/") -> "Secret"
            else -> name
        }
    }

    /** The non-secret fields worth a row of their own on the detail screen, labelled for people, in a fixed order. */
    val detailRows: List<Pair<String, String>>
        get() {
            val rows = mutableListOf<Pair<String, String>>()

            fun add(
                label: String,
                name: String,
            ) {
                fields[name]?.takeIf { it.isNotEmpty() }?.let { rows += label to it }
            }
            add("Username", "username")
            add("Provider", "provider")
            add("Environment variable", "env_var")
            websites.forEachIndexed { index, url ->
                rows +=
                    (if (index == 0) "Website" else "Website ${index + 1}") to url
            }
            add("Scopes", "scopes")
            fields.toSortedMap().filterKeys { it.startsWith("allowed_hosts/") }.values.forEach {
                rows +=
                    "Allowed host" to it
            }
            add("Expires", "expires_at")
            add("Public key", "public_key")
            add("Notes", "notes")
            add("Note", "body")
            return rows
        }

    companion object {
        fun of(summary: ItemSummary): VaultItem =
            VaultItem(
                id = summary.id,
                kind = ItemKind.ofWire(summary.itemType),
                updatedMs = summary.updatedMs.toLong(),
                fields = summary.fields,
                secretFields = summary.secretFields.sorted(),
                isDeleted = summary.deleted,
            )
    }
}
