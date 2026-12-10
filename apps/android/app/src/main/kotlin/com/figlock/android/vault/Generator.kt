package com.figlock.android.vault

import uniffi.figlock_ffi.FigLockException
import uniffi.figlock_ffi.PassphraseSeparator
import uniffi.figlock_ffi.StrengthLevel
import uniffi.figlock_ffi.generatePassphrase
import uniffi.figlock_ffi.generatePassword
import uniffi.figlock_ffi.passwordStrength

enum class GeneratorMode { Password, Passphrase }

enum class GeneratorSeparator { Hyphen, Dot, Space, None }

/** How strong a value is, as the strength label shows it. */
enum class Rating { Weak, Fair, Strong }

/** Where the random draws and the strength estimate come from: the Rust generator in `figlock-core`. */
interface SecretGenerator {
    fun password(
        length: Int,
        lower: Boolean,
        upper: Boolean,
        digits: Boolean,
        symbols: Boolean,
        avoidLookalikes: Boolean,
    ): String

    fun passphrase(
        words: Int,
        separator: GeneratorSeparator,
        capitalize: Boolean,
        addNumber: Boolean,
    ): String

    fun rating(value: String): Rating
}

/** The Rust generator through the UniFFI bindings. Nothing here draws a random number itself. */
object FfiSecretGenerator : SecretGenerator {
    override fun password(
        length: Int,
        lower: Boolean,
        upper: Boolean,
        digits: Boolean,
        symbols: Boolean,
        avoidLookalikes: Boolean,
    ): String = generatePassword(length.toUInt(), lower, upper, digits, symbols, avoidLookalikes)

    override fun passphrase(
        words: Int,
        separator: GeneratorSeparator,
        capitalize: Boolean,
        addNumber: Boolean,
    ): String =
        generatePassphrase(
            words.toUInt(),
            when (separator) {
                GeneratorSeparator.Hyphen -> PassphraseSeparator.HYPHEN
                GeneratorSeparator.Dot -> PassphraseSeparator.DOT
                GeneratorSeparator.Space -> PassphraseSeparator.SPACE
                GeneratorSeparator.None -> PassphraseSeparator.NONE
            },
            capitalize,
            addNumber,
        )

    override fun rating(value: String): Rating =
        when (passwordStrength(value).level) {
            StrengthLevel.WEAK -> Rating.Weak
            StrengthLevel.FAIR -> Rating.Fair
            StrengthLevel.STRONG -> Rating.Strong
        }
}

/** The settings of the generator sheet, the same ranges and defaults as the iOS `GeneratorSettings`. */
data class GeneratorSettings(
    val mode: GeneratorMode = GeneratorMode.Password,
    val length: Int = 20,
    val lower: Boolean = true,
    val upper: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    val avoidLookalikes: Boolean = false,
    val words: Int = 6,
    val separator: GeneratorSeparator = GeneratorSeparator.Hyphen,
    val capitalize: Boolean = false,
    val addNumber: Boolean = false,
) {
    /** Whether the settings can produce something: a password needs a length in range and one class on. */
    val isValid: Boolean
        get() =
            when (mode) {
                GeneratorMode.Password -> length in LENGTH_RANGE && (lower || upper || digits || symbols)
                GeneratorMode.Passphrase -> words in WORDS_RANGE
            }

    /** A fresh value, or null when the settings cannot produce one. */
    fun generate(generator: SecretGenerator = FfiSecretGenerator): String? {
        if (!isValid) return null
        return try {
            when (mode) {
                GeneratorMode.Password -> generator.password(length, lower, upper, digits, symbols, avoidLookalikes)
                GeneratorMode.Passphrase -> generator.passphrase(words, separator, capitalize, addNumber)
            }
        } catch (_: FigLockException) {
            null
        }
    }

    companion object {
        val LENGTH_RANGE = 8..128
        val WORDS_RANGE = 3..16

        /** The rating of [value] for the strength label, or null for an empty value. */
        fun rating(
            value: String,
            generator: SecretGenerator = FfiSecretGenerator,
        ): Rating? = if (value.isEmpty()) null else generator.rating(value)
    }
}
