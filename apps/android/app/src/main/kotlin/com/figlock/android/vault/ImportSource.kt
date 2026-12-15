package com.figlock.android.vault

/**
 * Where an import file came from. [wire] is the name the Rust core takes. The file picker offers every file: Android
 * hands a CSV over as `text/csv`, `text/comma-separated-values` or plain bytes depending on the app that saved it, and
 * the core checks the content anyway.
 */
enum class ImportSource(
    val wire: String,
) {
    Chrome("chrome"),
    Apple("apple"),
    Notes("notes"),
}
