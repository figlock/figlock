package com.figlock.android.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.BreachHit
import uniffi.figlock_ffi.HealthFinding
import uniffi.figlock_ffi.RangeAnswer
import uniffi.figlock_ffi.VaultSession
import java.net.HttpURLConnection
import java.net.URL

/** One item whose password needs attention. Ids and numbers only: the password never leaves the core. */
data class HealthRow(
    val id: String,
    /** Times the password appears in known breaches, once the opt-in breach check ran. */
    val breached: Long?,
    /** Guessability in bits when the password is weak. */
    val weakBits: Int?,
    /** How many other items use the same password. */
    val reusedWith: Int,
    /** Days since the item last changed, when that is a year or more. */
    val oldDays: Long?,
) {
    /** Breached and weak passwords are the urgent ones; reused and old ones read as plain notes. */
    val severe: Boolean get() = breached != null || weakBits != null
}

object HealthRows {
    /** Weak, reused and old findings joined with breach hits. Worst first: breached, weak, reused, then old. */
    fun merge(
        findings: List<HealthFinding>,
        hits: List<BreachHit>,
    ): List<HealthRow> {
        val byId = LinkedHashMap<String, HealthRow>()
        for (f in findings) {
            byId[f.id] = HealthRow(f.id, null, f.weakBits?.toInt(), f.reusedWith.toInt(), f.oldDays?.toLong())
        }
        for (hit in hits) {
            val row = byId[hit.id] ?: HealthRow(hit.id, null, null, 0, null)
            byId[hit.id] = row.copy(breached = hit.count.toLong())
        }
        return byId.values.sortedWith(
            compareByDescending<HealthRow> { it.breached ?: 0L }
                .thenByDescending { if (it.weakBits != null) 1 else 0 }
                .thenByDescending { it.reusedWith }
                .thenByDescending { it.oldDays ?: 0L },
        )
    }
}

/** The range service of the Have I Been Pwned password list: the answer for one 5 character hash prefix. */
interface BreachRangeFetcher {
    suspend fun range(prefix: String): String
}

/** Asks `api.pwnedpasswords.com`. Only the 5 character prefix is sent, with padding so the answer size says nothing. */
class PwnedRangeService(
    private val worker: CoroutineDispatcher = Dispatchers.IO,
) : BreachRangeFetcher {
    override suspend fun range(prefix: String): String =
        withContext(worker) {
            val connection = URL("https://api.pwnedpasswords.com/range/$prefix").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.setRequestProperty("Add-Padding", "true")
                if (connection.responseCode !=
                    HttpURLConnection.HTTP_OK
                ) {
                    error("range service answered ${connection.responseCode}")
                }
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }

    private companion object {
        const val TIMEOUT_MS = 15_000
    }
}

enum class BreachState { NotChecked, Checking, Checked, Unreachable }

/**
 * Settings > Password health (FIG-292 on the iPhone): weak, reused and old passwords are found in the core and nothing
 * leaves the phone; the breach check is opt-in and sends only 5 character hash prefixes.
 */
class PasswordHealthModel(
    private val session: VaultSession,
    private val fetcher: BreachRangeFetcher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    var loaded by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var checked by mutableIntStateOf(0)
        private set
    var rows by mutableStateOf<List<HealthRow>>(emptyList())
        private set
    var breaches by mutableStateOf(BreachState.NotChecked)
        private set

    private var findings = emptyList<HealthFinding>()
    private var hits = emptyList<BreachHit>()

    suspend fun load() {
        try {
            val summary = withContext(worker) { session.healthReport(clock().toULong()) }
            checked = summary.checked.toInt()
            findings = summary.findings
            hits = emptyList()
            breaches = BreachState.NotChecked
            rows = HealthRows.merge(findings, hits)
            failed = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            loaded = true
        }
    }

    /** Ask the range service for every prefix. A prefix that fails fails the check: a half-checked vault is never clean. */
    suspend fun checkBreaches() {
        if (breaches == BreachState.Checking) return
        breaches = BreachState.Checking
        try {
            val found =
                withContext(worker) {
                    val check = session.startBreachCheck()
                    val answers = check.prefixes().map { RangeAnswer(it, fetcher.range(it)) }
                    check.finish(answers)
                }
            hits = found
            rows = HealthRows.merge(findings, hits)
            breaches = BreachState.Checked
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            breaches = BreachState.Unreachable
        }
    }
}
