package app.mediapp.sync

import android.util.Log
import app.mediapp.MediApp
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class Sync(private val app: MediApp) {
    private val dao = app.database.syncDao()
    private val account get() = app.account

    // One at a time, so a token is refreshed once and signing out can't cross a sync.
    private val lock = Mutex()
    private val requests = Channel<Unit>(Channel.CONFLATED)

    fun request() {
        requests.trySend(Unit)
    }

    fun start(scope: CoroutineScope) {
        scope.launch {
            for (request in requests) {
                lock.withLock {
                    try {
                        once()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Offline or a server error; the next change or opening the app tries again.
                        Log.w("Sync", "Sync failed", e)
                    }
                }
            }
        }
        // A few seconds after a change, so a burst of edits goes in one push.
        scope.launch {
            dao.unsentCount().filter { it > 0 }.collectLatest {
                delay(3.seconds)
                request()
            }
        }
    }

    // null asks about any account.
    suspend fun holdsAnotherAccount(userId: String?): Boolean {
        val owner = account.owner() ?: return false
        return owner != userId && dao.hasRecords()
    }

    suspend fun forgetRecords() = lock.withLock { dao.deleteAll() }

    // Sends what it can first; what can't be sent waits for the next sign-in to the same account.
    suspend fun signOut() = lock.withLock {
        try {
            once()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Sync", "Last sync before signing out failed", e)
        }
        account.signOut()
    }

    private suspend fun once() {
        val profileId = account.serverProfileId() ?: return
        val path = "/v1/profiles/$profileId/changes"

        val medications = dao.unsentMedications().map { it.toRow() }
        val schedules = dao.unsentSchedules().map { it.toRow() }
        val doseEvents = dao.unsentDoseEvents().map { it.toRow() }
        val appointments = dao.unsentAppointments().map { it.toRow() }
        // Up to 500 rows per list; each request saves medications before their schedules and doses.
        val pushes = (maxOf(medications.size, schedules.size, doseEvents.size, appointments.size) + PAGE - 1) / PAGE
        for (i in 0 until pushes) {
            val changes = Changes(medications.page(i), schedules.page(i), doseEvents.page(i), appointments.page(i))
            account.authorized { token -> request("POST", path, SyncJson.encodeToString(changes), token) }
        }

        var cursor = account.cursor()
        val pages = mutableListOf<Changes>()
        do {
            val page = SyncJson.decodeFromString<Changes>(account.authorized { token -> request("GET", "$path?after=$cursor", token = token) })
            pages += page
            cursor = page.cursor
        } while (page.hasMore)
        // All pages before writing: a schedule can come a page before its medication.
        val pulled = Changes(
            pages.flatMap { it.medications },
            pages.flatMap { it.schedules },
            pages.flatMap { it.doseEvents },
            pages.flatMap { it.appointments },
        )
        if (pulled != Changes()) dao.apply(pulled, app.profileId, Instant.now())
        account.saveCursor(cursor)
    }
}

private const val PAGE = 500

private fun <T> List<T>.page(index: Int) = drop(index * PAGE).take(PAGE)
