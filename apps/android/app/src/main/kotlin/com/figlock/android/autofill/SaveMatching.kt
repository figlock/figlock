package com.figlock.android.autofill

import com.figlock.android.vault.VaultItem

/**
 * A login a person just submitted on a form, waiting for their yes (FIG-375). It is held in memory for a few minutes
 * between the autofill save callback and the confirm screen, then dropped. It is never written anywhere else, and the
 * password is not in the intent that opens the screen.
 */
class PendingSave(
    val target: FillTarget,
    val username: String,
    val password: String,
    /** A name to start the new item with, for the person to change. */
    val title: String,
)

/** What to do with a submitted login once the vault is open. */
sealed interface SaveDecision {
    /** The vault already holds exactly this login. Nothing to ask. */
    data object Same : SaveDecision

    /** No login for this user on this site or app: offer to add one. */
    data object New : SaveDecision

    /** A login for this user exists with another password: offer to update it. */
    data class Update(
        val item: VaultItem,
    ) : SaveDecision
}

/**
 * Compares a submitted login with the vault. A login is "the same user" when it matches the site or app and has the
 * same username (ignoring case and spaces). [reveal] reads the stored password of an item, or null when it cannot.
 */
fun decideSave(
    items: List<VaultItem>,
    target: FillTarget,
    username: String,
    password: String,
    reveal: (String) -> String?,
): SaveDecision {
    val wanted = username.trim()
    val sameUser =
        items
            .filter {
                matches(it, target) &&
                    it.fields["username"]
                        .orEmpty()
                        .trim()
                        .equals(wanted, ignoreCase = true)
            }.sortedByDescending { it.updatedMs }
    if (sameUser.isEmpty()) return SaveDecision.New
    if (sameUser.any { reveal(it.id) == password }) return SaveDecision.Same
    return SaveDecision.Update(sameUser.first())
}

/** The website field a saved login gets: a web origin as `https://host`, an app as `androidapp://package`. */
fun websiteFor(target: FillTarget): String =
    when (target) {
        is FillTarget.Web -> "https://${target.host}"
        is FillTarget.App -> "$APP_SCHEME${target.packageName}"
    }
