package com.figlock.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.BreachState
import com.figlock.android.vault.HealthRow
import com.figlock.android.vault.PasswordHealthModel
import kotlinx.coroutines.launch

/** Settings > Password health: weak, reused and old passwords, and the opt-in breach check. Each row opens the item. */
@Composable
fun HealthPage(model: AppViewModel) {
    val health = model.health ?: return
    val scope = rememberCoroutineScope()
    // Read again each time the page shows, so coming back from an item that was fixed drops it from the list.
    LaunchedEffect(health) { health.load() }
    SettingsSubPage(model, stringResource(R.string.health_title)) {
        if (health.breaches == BreachState.Unreachable) {
            Notice(
                stringResource(R.string.health_unreachable),
                isError = true,
                modifier = Modifier.padding(vertical = FLSpace.s2),
            )
        }
        SectionHeader(stringResource(R.string.health_breaches_section))
        GroupCard {
            SettingsRow(
                title =
                    stringResource(
                        when (health.breaches) {
                            BreachState.Checking -> R.string.health_checking
                            BreachState.Checked -> R.string.health_check_again
                            else -> R.string.health_check
                        },
                    ),
                value = null,
                icon = Icons.Filled.Shield,
                onClick = { scope.launch { health.checkBreaches() } },
                enabled = health.breaches != BreachState.Checking && health.loaded,
            )
        }
        if (health.breaches == BreachState.Checking) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().padding(horizontal = FLSpace.s5, vertical = FLSpace.s3),
                color = FigLock.colors.primary,
                trackColor = FigLock.colors.primarySubtle,
            )
        }
        Footnote(stringResource(R.string.health_footer))
        when {
            !health.loaded -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(FLSpace.s4),
                    horizontalArrangement = Arrangement.Center,
                ) { CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp) }
            }

            health.failed -> {
                Notice(
                    stringResource(R.string.health_failed),
                    isError = true,
                    modifier = Modifier.padding(vertical = FLSpace.s2),
                )
            }

            health.rows.isEmpty() -> {
                HealthClean(health)
            }

            else -> {
                HealthList(model, health)
            }
        }
    }
}

@Composable
private fun HealthClean(health: PasswordHealthModel) {
    val c = FigLock.colors
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = FLSpace.s6)
                .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FLSpace.s2),
    ) {
        Icon(
            Icons.Filled.VerifiedUser,
            contentDescription = null,
            tint = c.success,
            modifier = Modifier.size(40.dp),
        )
        val none = health.checked == 0
        Text(
            stringResource(if (none) R.string.health_none else R.string.health_clean),
            style = flText(FLText.md, FLWeight.semibold),
        )
        Text(
            when {
                none -> {
                    stringResource(R.string.health_none_note)
                }

                health.breaches == BreachState.Checked -> {
                    pluralStringResource(R.plurals.health_clean_note_breaches, health.checked, health.checked)
                }

                else -> {
                    pluralStringResource(R.plurals.health_clean_note, health.checked, health.checked)
                }
            },
            style = flText(FLText.base, color = c.textSecondary),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = FLSpace.s4),
        )
    }
}

@Composable
private fun HealthList(
    model: AppViewModel,
    health: PasswordHealthModel,
) {
    val browser = model.browser
    SectionHeader(stringResource(R.string.health_attention))
    GroupCard {
        val shown = health.rows.mapNotNull { row -> browser?.item(row.id)?.let { row to it } }
        shown.forEachIndexed { index, (row, item) ->
            if (index > 0) RowDivider(SETTINGS_INDENT)
            val problems = problemLines(row)
            val severe = row.severe
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable(role = Role.Button) { model.openItem(item.id) }
                        .padding(horizontal = FLSpace.s4, vertical = FLSpace.s3)
                        .clearAndSetSemantics {
                            contentDescription = "${item.title}, ${problems.joinToString(", ")}"
                        },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
            ) {
                IconTile(item.kind.icon(), size = 40.dp, glyph = 22.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.title, style = flText(FLText.md, FLWeight.semibold), maxLines = 1)
                    Text(
                        problems.joinToString(" · "),
                        style =
                            flText(
                                FLText.sm,
                                color = if (severe) FigLock.colors.danger else FigLock.colors.textSecondary,
                            ),
                    )
                }
            }
        }
    }
    Footnote(pluralStringResource(R.plurals.health_summary, health.checked, health.rows.size, health.checked))
}

@Composable
private fun problemLines(row: HealthRow): List<String> {
    val out = mutableListOf<String>()
    row.breached?.let { times ->
        out +=
            pluralStringResource(
                R.plurals.health_breached,
                times.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                times.toInt(),
            )
    }
    if (row.weakBits != null) out += stringResource(R.string.health_problem_weak)
    if (row.reusedWith > 0) out += pluralStringResource(R.plurals.health_reused, row.reusedWith, row.reusedWith)
    row.oldDays?.let { days ->
        out +=
            if (days >= 730) {
                pluralStringResource(R.plurals.health_old_years, (days / 365).toInt(), (days / 365).toInt())
            } else {
                pluralStringResource(R.plurals.health_old_months, (days / 30).toInt(), (days / 30).toInt())
            }
    }
    return out
}
