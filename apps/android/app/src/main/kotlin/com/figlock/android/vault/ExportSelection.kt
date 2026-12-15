package com.figlock.android.vault

/** The items chosen for an export (Settings > Export). Pure, so the rules are tested without a screen. */
data class ExportSelection(
    val ids: Set<String> = emptySet(),
) {
    val count: Int get() = ids.size

    fun toggled(id: String): ExportSelection = copy(ids = if (id in ids) ids - id else ids + id)

    fun allOf(items: List<VaultItem>): ExportSelection = ExportSelection(items.map { it.id }.toSet())

    fun isAll(items: List<VaultItem>): Boolean = items.isNotEmpty() && items.all { it.id in ids }

    companion object {
        /** The items whose title or subtitle holds [query], ignoring case; everything for a blank query. */
        fun matching(
            items: List<VaultItem>,
            query: String,
        ): List<VaultItem> {
            val needle = query.trim().lowercase()
            if (needle.isEmpty()) return items
            return items.filter { "${it.title} ${it.subtitle}".lowercase().contains(needle) }
        }

        /** [items] by title, grouped under the first letter; titles that do not start with a letter go under `#`. */
        fun grouped(items: List<VaultItem>): List<Pair<String, List<VaultItem>>> =
            items
                .sortedBy { it.title.lowercase() }
                .groupBy { item ->
                    item.title
                        .firstOrNull()
                        ?.takeIf { it.isLetter() }
                        ?.uppercaseChar()
                        ?.toString()
                        ?: "#"
                }.toList()
                .sortedWith(compareBy({ it.first == "#" }, { it.first }))
    }
}
