package com.figlock.android.vault

import java.security.SecureRandom
import java.util.Base64

/** One field of an item as the editor shows it. */
data class FieldSpec(
    val name: String,
    val label: String,
    val isSecret: Boolean = false,
    val isMultiline: Boolean = false,
    val placeholder: String = "",
    /** The editor offers the password generator next to this field. */
    val offersGenerator: Boolean = false,
)

/** A field to write: a null [value] removes the field. */
data class FieldChange(
    val name: String,
    val value: String?,
)

/** One row of a multi-valued part of an item: a website, an allowed host, an environment variable, a custom field. */
data class DraftEntry(
    val id: String,
    val name: String = "",
    val value: String = "",
    /** Not yet in the vault. For secrets an empty value of an existing entry means "keep what is stored". */
    val isNew: Boolean = true,
)

/** A file picked for a document item, already read and checked against the limits of ADR-0024. */
class DraftFile(
    val id: String,
    val name: String,
    val mime: String,
    /** The contents; null for a file the item already holds (it stays as it is unless removed). */
    val data: ByteArray?,
) {
    override fun equals(other: Any?): Boolean =
        other is DraftFile && id == other.id && name == other.name && mime == other.mime &&
            data.contentEquals(other.data)

    override fun hashCode(): Int =
        31 * (31 * (31 * id.hashCode() + name.hashCode()) + mime.hashCode()) + data.contentHashCode()
}

/** Why a file cannot be attached. */
enum class AttachFailure { TooMany, TooLarge }

/** Why a draft cannot be saved yet, for the screen to say in words. */
enum class DraftProblem {
    NeedsTitle,
    BadTag,
    BadVariableName,
    DuplicateVariable,
    NeedsVariableValue,
    NeedsCustomName,
    TooManyFiles,
}

/**
 * What a person edits: a new item or the changes to an existing one, the same model as the iOS `ItemDraft`. The editor
 * works on this and never holds a stored secret: an existing secret is shown as "unchanged" and only replaced when
 * something is typed. [changes] turns the draft into the field writes the session takes. The files of a document are
 * [DraftFile]s: a new one carries its bytes, a stored one only its name and stays as it is unless removed.
 */
data class ItemDraft(
    val kind: ItemKind,
    val title: String = "",
    val notes: String = "",
    val tagsText: String = "",
    /** The single-valued fields of the kind, by field name. */
    val values: Map<String, String> = emptyMap(),
    val urls: List<DraftEntry> = emptyList(),
    val allowedHosts: List<DraftEntry> = emptyList(),
    /** Environment variables: [DraftEntry.name] is the variable name. */
    val env: List<DraftEntry> = emptyList(),
    val custom: List<DraftEntry> = emptyList(),
    /** The files of a document; existing ones have no [DraftFile.data]. */
    val files: List<DraftFile> = emptyList(),
    /** Existing secret fields the person chose to remove. */
    val removedSecrets: Set<String> = emptySet(),
    /** The item being edited; null for a new one. */
    val original: VaultItem? = null,
) {
    val specs: List<FieldSpec> get() = fieldsFor(kind)
    val usesWebsites: Boolean get() = kind == ItemKind.Login || kind == ItemKind.Document
    val usesAllowedHosts: Boolean get() = kind == ItemKind.Token
    val usesFiles: Boolean get() = kind == ItemKind.Document
    val usesEnv: Boolean get() = kind == ItemKind.Env
    val isNew: Boolean get() = original == null

    /** Whether the item already holds a value for this secret, so an empty field means "unchanged". */
    fun hasStoredSecret(name: String): Boolean = original?.secretFields?.contains(name) == true

    /** Whether [other] holds the same edits: a field that is empty counts the same as one that was never touched. */
    fun sameEditsAs(other: ItemDraft): Boolean = withoutEmpties() == other.withoutEmpties()

    private fun withoutEmpties(): ItemDraft = copy(values = values.filterValues { it.isNotEmpty() })

    fun withValue(
        name: String,
        value: String,
    ): ItemDraft = copy(values = values + (name to value))

    // Entries

    fun addUrl(): ItemDraft = copy(urls = urls + DraftEntry(freshSuffix(urls.map { it.id })))

    fun addAllowedHost(): ItemDraft =
        copy(
            allowedHosts =
                allowedHosts + DraftEntry(freshSuffix(allowedHosts.map { it.id })),
        )

    fun addEnv(): ItemDraft = copy(env = env + DraftEntry(freshSuffix(env.map { it.id })))

    fun addCustom(): ItemDraft = copy(custom = custom + DraftEntry(freshSuffix(custom.map { it.id })))

    /** Add a picked file, or say why it cannot be added. */
    fun attach(file: DraftFile): Pair<ItemDraft, AttachFailure?> =
        when {
            files.size >= MAX_FILES -> this to AttachFailure.TooMany
            (file.data?.size ?: 0) > MAX_FILE_BYTES -> this to AttachFailure.TooLarge
            else -> copy(files = files + file) to null
        }

    /** A fresh id for a file of this draft. */
    fun newFileId(): String = freshSuffix(files.map { it.id })

    // Checks

    /** The tags typed, lowercase, split at commas, spaces and `#`, without repeats. */
    val tags: List<String>
        get() = tagsOf(tagsText)

    private val lastSeparator: Int
        get() = tagsText.indexOfLast { it in TAG_SEPARATORS }

    /** The tags the person has finished with a comma, a space or `#`; each one is a chip in the editor. */
    val finishedTags: List<String>
        get() = tagsOf(tagsText.substring(0, lastSeparator + 1))

    /** The text after the last separator: the tag still being typed. */
    val pendingTag: String
        get() = tagsText.substring(lastSeparator + 1)

    /** This draft with [typed] as the tag being typed; whatever [typed] finishes with a separator becomes a chip. */
    fun typingTag(typed: String): ItemDraft {
        val merged = finishedText() + typed
        val cut = merged.indexOfLast { it in TAG_SEPARATORS } + 1
        return copy(tagsText = tagsOf(merged.substring(0, cut)).joinToString("") { "$it, " } + merged.substring(cut))
    }

    /** This draft with the tag being typed finished (the field lost focus, or the person pressed Done). */
    fun finishPendingTag(): ItemDraft = copy(tagsText = tags.joinToString("") { "$it, " })

    /** This draft without the finished tag [tag]. */
    fun removeTag(tag: String): ItemDraft =
        copy(tagsText = finishedTags.filter { it != tag }.joinToString("") { "$it, " } + pendingTag)

    private fun finishedText(): String = finishedTags.joinToString("") { "$it, " }

    /** The first thing that stops the draft being saved, or null when it can be saved. */
    val problem: DraftProblem?
        get() {
            if (title.isBlank()) return DraftProblem.NeedsTitle
            if (tags.any { !isValidTag(it) }) return DraftProblem.BadTag
            if (usesEnv) {
                val seen = mutableSetOf<String>()
                for (entry in env) {
                    val name = entry.name.trim()
                    if (!isEnvName(name)) return DraftProblem.BadVariableName
                    if (!seen.add(name)) return DraftProblem.DuplicateVariable
                    if (entry.value.isEmpty() && entry.isNew) return DraftProblem.NeedsVariableValue
                }
            }
            if (files.size > MAX_FILES) return DraftProblem.TooManyFiles
            if (custom.any { it.name.isBlank() && it.value.isNotEmpty() }) return DraftProblem.NeedsCustomName
            return null
        }

    /** The writes that turn the original (or an empty item) into this draft. Unchanged fields are left out. */
    fun changes(): List<FieldChange> {
        val old = original?.fields ?: emptyMap()
        val out = scalarChanges().toMutableList()
        out += listChanges("url/", urls, old.keys.filter { it.startsWith("url/") })
        out += listChanges("allowed_hosts/", allowedHosts, old.keys.filter { it.startsWith("allowed_hosts/") })
        out += tagChanges()
        if (usesEnv) out += envChanges()
        out += customChanges()
        if (usesFiles) out += fileChanges()
        return out
    }

    /** The fields to give `VaultSession.addItem` for a new item. */
    fun newItemFields(): List<Pair<String, String>> =
        changes().mapNotNull { change ->
            change.value?.let {
                change.name to
                    it
            }
        }

    // Changes

    /** A text field: written when it differs from the stored one, removed when emptied. */
    private fun plain(
        name: String,
        value: String,
    ): List<FieldChange> {
        val new = value.trim()
        if (new == (original?.fields?.get(name) ?: "")) return emptyList()
        return listOf(FieldChange(name, new.ifEmpty { null }))
    }

    /** A secret: written when something is typed, removed only when the person chose to, otherwise left alone. */
    private fun secret(
        name: String,
        value: String,
    ): List<FieldChange> =
        when {
            value.isNotEmpty() -> listOf(FieldChange(name, value))
            name in removedSecrets && hasStoredSecret(name) -> listOf(FieldChange(name, null))
            else -> emptyList()
        }

    private fun scalarChanges(): List<FieldChange> {
        val out = (plain("title", title) + plain("notes", notes)).toMutableList()
        for (spec in specs) {
            val value = values[spec.name].orEmpty()
            when {
                spec.isSecret -> {
                    out += secret(spec.name, value)
                }

                // A note keeps its line breaks and spaces as typed; only a fully empty body counts as empty.
                spec.name == "body" -> {
                    if (value !=
                        (original?.fields?.get(spec.name) ?: "")
                    ) {
                        out += FieldChange(spec.name, value.ifEmpty { null })
                    }
                }

                else -> {
                    out += plain(spec.name, value)
                }
            }
        }
        return out
    }

    private fun tagChanges(): List<FieldChange> {
        val old = original?.fields ?: emptyMap()
        val wanted = tags.map { "tags/$it" }.toSet()
        val added = wanted.sorted().filter { old[it] == null }.map { FieldChange(it, "1") }
        val removed =
            old.keys
                .sorted()
                .filter { it.startsWith("tags/") && it !in wanted }
                .map { FieldChange(it, null) }
        return added + removed
    }

    private fun envChanges(): List<FieldChange> {
        val out = mutableListOf<FieldChange>()
        val kept = env.map { "env/${it.name.trim()}" }.toSet()
        for (entry in env) out += secret("env/" + entry.name.trim(), entry.value)
        for (name in original?.secretFields.orEmpty()) {
            if (name.startsWith("env/") && name !in kept) out += FieldChange(name, null)
        }
        return out
    }

    /** Custom fields: a name (plain) and a value (secret) per id. */
    private fun customChanges(): List<FieldChange> {
        val out = mutableListOf<FieldChange>()
        val ids = custom.map { it.id }.toSet()
        for (entry in custom) {
            val name = entry.name.trim()
            if (name.isEmpty() && entry.value.isEmpty()) continue
            out += plain("custom/${entry.id}/name", name)
            out += secret("custom/${entry.id}/value", entry.value)
        }
        val oldIds = mutableSetOf<String>()
        for (name in original?.fields?.keys.orEmpty() + original?.secretFields.orEmpty()) {
            if (name.startsWith("custom/")) oldIds += name.removePrefix("custom/").substringBefore('/')
        }
        for (id in oldIds.sorted()) if (id !in ids) out += removal(listOf("custom/$id/name", "custom/$id/value"))
        return out
    }

    /** Files: new ones are written, existing ones the person dropped are removed. */
    private fun fileChanges(): List<FieldChange> {
        val out = mutableListOf<FieldChange>()
        val kept = files.map { it.id }.toSet()
        for (file in files) {
            val data = file.data ?: continue
            out += FieldChange("file/${file.id}/name", file.name)
            out += FieldChange("file/${file.id}/mime", file.mime)
            out += FieldChange("file/${file.id}/data", Base64.getEncoder().encodeToString(data))
        }
        for (stored in original?.files.orEmpty()) {
            if (stored.id !in kept) {
                out += removal(listOf("file/${stored.id}/name", "file/${stored.id}/mime", "file/${stored.id}/data"))
            }
        }
        return out
    }

    private fun removal(names: List<String>): List<FieldChange> {
        val known = original?.fields?.keys.orEmpty() + original?.secretFields.orEmpty()
        return names.filter { it in known }.map { FieldChange(it, null) }
    }

    private fun listChanges(
        prefix: String,
        entries: List<DraftEntry>,
        oldNames: List<String>,
    ): List<FieldChange> {
        val out = mutableListOf<FieldChange>()
        val old = original?.fields ?: emptyMap()
        val live = mutableSetOf<String>()
        for (entry in entries) {
            val value = entry.value.trim()
            if (value.isEmpty()) continue
            val name = prefix + entry.id
            live += name
            if (old[name] != value) out += FieldChange(name, value)
        }
        for (name in oldNames.sorted()) if (name !in live) out += FieldChange(name, null)
        return out
    }

    companion object {
        /** At most this many files in a document, each at most [MAX_FILE_BYTES] (base64 of it fills the 1 MiB value ceiling). */
        const val MAX_FILES = 8
        const val MAX_FILE_BYTES = 768 * 1024
        private const val MAX_TAG = 40
        private val TAG_SEPARATORS = charArrayOf(',', ';', ' ', '#')

        private fun tagsOf(text: String): List<String> =
            text
                .lowercase()
                .split(*TAG_SEPARATORS)
                .filter { it.isNotEmpty() }
                .distinct()

        /** True when [tag] can be saved: lowercase letters, digits, `-` and `_`, at most 40 characters. */
        fun isValidTag(tag: String): Boolean = tag.length <= MAX_TAG && tag.all(::isTagCharacter)

        private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
        private const val SUFFIX_LENGTH = 8
        private val random = SecureRandom()

        /** A new id for a `url/<id>`-style field: lowercase letters and digits, as `schema.rs` requires. */
        fun newSuffix(): String = String(CharArray(SUFFIX_LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })

        private fun freshSuffix(taken: List<String>): String {
            var id = newSuffix()
            while (id in taken) id = newSuffix()
            return id
        }

        private fun isTagCharacter(c: Char): Boolean = c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_'

        fun isEnvName(name: String): Boolean {
            if (name.isEmpty() || name.length > 64) return false
            val first = name.first()
            return (first in 'A'..'Z' || first == '_') && name.all { it in 'A'..'Z' || it in '0'..'9' || it == '_' }
        }

        /** A draft for a new item of [kind]. */
        fun new(kind: ItemKind): ItemDraft = ItemDraft(kind)

        /** A draft that edits [item]. */
        fun editing(item: VaultItem): ItemDraft {
            val kind = item.kind
            val values = fieldsFor(kind).filter { !it.isSecret }.associate { it.name to (item.fields[it.name] ?: "") }

            fun entries(prefix: String) =
                item.fields
                    .filterKeys { it.startsWith(prefix) }
                    .toSortedMap()
                    .map { (key, value) -> DraftEntry(key.removePrefix(prefix), value = value, isNew = false) }
            val env =
                item.secretFields.filter { it.startsWith("env/") }.map {
                    DraftEntry(it.removePrefix("env/"), name = it.removePrefix("env/"), isNew = false)
                }
            val custom =
                item.secretFields
                    .filter { it.startsWith("custom/") && it.endsWith("/value") }
                    .map { name ->
                        val id = name.removePrefix("custom/").removeSuffix("/value")
                        DraftEntry(id, name = item.fields["custom/$id/name"].orEmpty(), isNew = false)
                    }.sortedBy { it.id }
            return ItemDraft(
                kind = kind,
                title = item.fields["title"].orEmpty(),
                notes = item.fields["notes"].orEmpty(),
                // A trailing separator marks every saved tag as finished.
                tagsText = item.tags.joinToString("") { "$it, " },
                values = values,
                urls = entries("url/"),
                allowedHosts = entries("allowed_hosts/"),
                env = env,
                custom = custom,
                files = item.files.map { DraftFile(it.id, it.name, it.mime, null) },
                original = item,
            )
        }

        /** The single-valued fields of each kind, in the order the editor shows them (`schema.rs`). */
        fun fieldsFor(kind: ItemKind): List<FieldSpec> =
            when (kind) {
                ItemKind.Login -> {
                    listOf(
                        FieldSpec("username", "Username"),
                        FieldSpec("password", "Password", isSecret = true, offersGenerator = true),
                        FieldSpec("totp", "One-time code secret", isSecret = true),
                    )
                }

                ItemKind.Token -> {
                    listOf(
                        FieldSpec("provider", "Provider", placeholder = "github"),
                        FieldSpec("token", "Token", isSecret = true),
                        FieldSpec("env_var", "Environment variable", placeholder = "GITHUB_TOKEN"),
                        FieldSpec("scopes", "Scopes"),
                        FieldSpec("expires_at", "Expires", placeholder = "2027-01-31"),
                    )
                }

                ItemKind.Note -> {
                    listOf(FieldSpec("body", "Note", isMultiline = true))
                }

                ItemKind.Env -> {
                    emptyList()
                }

                ItemKind.Ssh -> {
                    listOf(
                        FieldSpec("private_key", "Private key", isSecret = true, isMultiline = true),
                        FieldSpec("public_key", "Public key", isMultiline = true),
                        FieldSpec("passphrase", "Passphrase", isSecret = true),
                    )
                }

                ItemKind.Document -> {
                    listOf(
                        FieldSpec("password", "Password", isSecret = true, offersGenerator = true),
                        FieldSpec("expires_at", "Expires", placeholder = "2027-01-31"),
                    )
                }
            }
    }
}
