package app.mediapp.account

import android.content.Context
import androidx.core.content.edit
import app.mediapp.sync.HttpException
import app.mediapp.sync.SyncJson
import app.mediapp.sync.request
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

sealed interface AccountState {
    data object SignedOut : AccountState

    // The sign-in ran out; the records stay on the phone.
    data object Ended : AccountState

    data class SignedIn(val name: String, val email: String) : AccountState
}

// Not kept until the user answers about another account's records on the phone.
class PendingSignIn internal constructor(internal val tokens: Tokens, internal val me: Me) {
    val userId get() = me.id
}

@Serializable
internal data class Tokens(val accessToken: String, val accessTokenExpiresAt: String, val refreshToken: String)

@Serializable
internal data class Me(val id: String, val email: String, val profile: MeProfile)

@Serializable
internal data class MeProfile(val id: String, val displayName: String)

@Serializable
private data class Registration(val email: String, val password: String, val displayName: String, val timeZone: String)

@Serializable
private data class Credentials(val email: String, val password: String)

@Serializable
private data class RefreshTokenBody(val refreshToken: String)

class Account(context: Context) {
    // Left out of device transfer (data_extraction_rules.xml), so a new phone signs in again.
    private val session = context.getSharedPreferences("session", Context.MODE_PRIVATE)

    // Travels with the records, so a sign-in to another account on this phone is noticed.
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val mutableState = MutableStateFlow(load())
    val state: StateFlow<AccountState> = mutableState

    suspend fun register(name: String, email: String, password: String): PendingSignIn {
        val body = Registration(email, password, name, ZoneId.systemDefault().id)
        return pending(SyncJson.decodeFromString(request("POST", "/v1/auth/register", SyncJson.encodeToString(body))))
    }

    suspend fun signIn(email: String, password: String): PendingSignIn =
        pending(SyncJson.decodeFromString(request("POST", "/v1/auth/login", SyncJson.encodeToString(Credentials(email, password)))))

    fun keep(pending: PendingSignIn) {
        session.edit(commit = true) {
            clear()
            putString(PROFILE_ID, pending.me.profile.id)
            putString(NAME, pending.me.profile.displayName)
            putString(EMAIL, pending.me.email)
        }
        saveTokens(pending.tokens)
        settings.edit(commit = true) { putString(OWNER, pending.me.id) }
        mutableState.value = load()
    }

    suspend fun discard(pending: PendingSignIn) = endOnServer(pending.tokens.refreshToken)

    // Called by Sync.signOut, after the last push.
    internal suspend fun signOut() {
        session.getString(REFRESH_TOKEN, null)?.let { endOnServer(it) }
        session.edit(commit = true) { clear() }
        mutableState.value = AccountState.SignedOut
    }

    fun owner(): String? = settings.getString(OWNER, null)

    fun serverProfileId(): String? = session.getString(ACCESS_TOKEN, null)?.let { session.getString(PROFILE_ID, null) }

    fun cursor(): Long = session.getLong(CURSOR, 0)

    fun saveCursor(cursor: Long) = session.edit(commit = true) { putLong(CURSOR, cursor) }

    // Sync calls this one at a time: a refresh token works only once.
    suspend fun <T> authorized(call: suspend (token: String) -> T): T {
        val token = session.getString(ACCESS_TOKEN, null) ?: throw IllegalStateException("Not signed in")
        if (Instant.ofEpochMilli(session.getLong(ACCESS_EXPIRES_AT, 0)) > Instant.now().plusSeconds(60)) {
            try {
                return call(token)
            } catch (e: HttpException) {
                if (e.status != 401) throw e
            }
        }
        return call(refresh())
    }

    private suspend fun refresh(): String {
        val refreshToken = session.getString(REFRESH_TOKEN, null) ?: throw IllegalStateException("Not signed in")
        val tokens = try {
            SyncJson.decodeFromString<Tokens>(request("POST", "/v1/auth/refresh", SyncJson.encodeToString(RefreshTokenBody(refreshToken))))
        } catch (e: HttpException) {
            if (e.status == 401) {
                session.edit(commit = true) { clear().putBoolean(ENDED, true) }
                mutableState.value = AccountState.Ended
            }
            throw e
        }
        saveTokens(tokens)
        return tokens.accessToken
    }

    private suspend fun pending(tokens: Tokens): PendingSignIn {
        val me = SyncJson.decodeFromString<Me>(request("GET", "/v1/me", token = tokens.accessToken))
        return PendingSignIn(tokens, me)
    }

    private suspend fun endOnServer(refreshToken: String) {
        try {
            request("POST", "/v1/auth/logout", SyncJson.encodeToString(RefreshTokenBody(refreshToken)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline: the session stays open on the server until it runs out.
        }
    }

    private fun saveTokens(tokens: Tokens) = session.edit(commit = true) {
        putString(ACCESS_TOKEN, tokens.accessToken)
        putLong(ACCESS_EXPIRES_AT, OffsetDateTime.parse(tokens.accessTokenExpiresAt).toInstant().toEpochMilli())
        putString(REFRESH_TOKEN, tokens.refreshToken)
    }

    private fun load(): AccountState {
        val name = session.getString(NAME, null)
        return when {
            session.getString(ACCESS_TOKEN, null) != null && name != null -> AccountState.SignedIn(name, session.getString(EMAIL, null).orEmpty())
            session.getBoolean(ENDED, false) -> AccountState.Ended
            else -> AccountState.SignedOut
        }
    }
}

private const val ACCESS_TOKEN = "access_token"
private const val ACCESS_EXPIRES_AT = "access_expires_at"
private const val REFRESH_TOKEN = "refresh_token"
private const val PROFILE_ID = "profile_id"
private const val NAME = "name"
private const val EMAIL = "email"
private const val CURSOR = "cursor"
private const val ENDED = "ended"
private const val OWNER = "records_owner"
