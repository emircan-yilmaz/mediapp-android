package app.mediapp.account

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.mediapp.MediApp
import app.mediapp.R
import app.mediapp.sync.HttpException
import app.mediapp.ui.ErrorText
import app.mediapp.ui.Field
import app.mediapp.ui.Section
import java.io.IOException
import java.time.DateTimeException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

@Composable
fun AccountSection(state: AccountState, onRegister: () -> Unit, onSignIn: () -> Unit, onSignOut: () -> Unit) {
    var confirmSignOut by remember { mutableStateOf(false) }
    Section(R.string.account) {
        if (state is AccountState.SignedIn) {
            Column {
                Text(state.name, style = MaterialTheme.typography.titleMedium)
                Text(state.email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(stringResource(R.string.account_saved), style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onClick = { confirmSignOut = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.sign_out), style = MaterialTheme.typography.titleMedium)
            }
        } else {
            Text(stringResource(R.string.account_why), style = MaterialTheme.typography.bodyLarge)
            if (state == AccountState.Ended) {
                Text(stringResource(R.string.account_ended), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
            }
            Button(onClick = onRegister, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.register), style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(onClick = onSignIn, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.sign_in), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text(stringResource(R.string.sign_out_title)) },
            text = { Text(stringResource(R.string.sign_out_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    onSignOut()
                }) { Text(stringResource(R.string.sign_out)) }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun AccountFormScreen(app: MediApp, register: Boolean, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    val password = rememberTextFieldState()
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Int?>(null) }
    var askReplace by remember { mutableStateOf(false) }
    // A sign-in waiting for the answer about another account's records.
    var waiting by remember { mutableStateOf<PendingSignIn?>(null) }
    val scope = rememberCoroutineScope()

    val nameError = if (register && name.isBlank()) R.string.error_full_name else null
    val emailError = if (!email.trim().matches(EmailPattern)) R.string.error_email else null
    val passwordError = when {
        register && password.text.length < MIN_PASSWORD -> R.string.error_password_short
        password.text.isEmpty() -> R.string.error_password_empty
        else -> null
    }

    suspend fun finish(pending: PendingSignIn, replace: Boolean) {
        if (replace) app.sync.forgetRecords()
        app.account.keep(pending)
        app.sync.request()
        onClose()
    }

    fun submit(replaceConfirmed: Boolean) {
        tried = true
        if (busy || nameError != null || emailError != null || passwordError != null) return
        scope.launch {
            busy = true
            failure = null
            try {
                if (register) {
                    if (!replaceConfirmed && app.sync.holdsAnotherAccount(null)) {
                        askReplace = true
                        return@launch
                    }
                    finish(app.account.register(name.trim(), email.trim(), password.text.toString()), replaceConfirmed)
                } else {
                    val pending = app.account.signIn(email.trim(), password.text.toString())
                    if (app.sync.holdsAnotherAccount(pending.userId)) {
                        waiting = pending
                        askReplace = true
                    } else {
                        finish(pending, replace = false)
                    }
                }
            } catch (e: HttpException) {
                failure = failureFor(e.status)
            } catch (e: IOException) {
                failure = R.string.error_offline
            } catch (e: SerializationException) {
                failure = R.string.error_server
            } catch (e: DateTimeException) {
                failure = R.string.error_server
            } finally {
                busy = false
            }
        }
    }

    fun keepRecords() {
        askReplace = false
        waiting?.let { pending -> app.scope.launch { app.account.discard(pending) } }
        waiting = null
    }

    val title = if (register) R.string.register else R.string.sign_in
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_arrow_left_bold), stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (register) {
                Text(stringResource(R.string.account_why), style = MaterialTheme.typography.bodyLarge)
                Field(name, { name = it }, R.string.full_name, error = nameError.takeIf { tried }, capitalize = true)
            }
            Field(email, { email = it }, R.string.email, error = emailError.takeIf { tried }, keyboardType = KeyboardType.Email)
            val passwordSupport = passwordError.takeIf { tried } ?: R.string.password_hint.takeIf { register }
            OutlinedSecureTextField(
                state = password,
                label = { Text(stringResource(R.string.password)) },
                supportingText = passwordSupport?.let { { Text(stringResource(it)) } },
                isError = tried && passwordError != null,
                textObfuscationMode = if (showPassword) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                trailingIcon = {
                    TextButton(onClick = { showPassword = !showPassword }) {
                        Text(stringResource(if (showPassword) R.string.hide else R.string.show))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            ErrorText(failure)
            Button(onClick = { submit(replaceConfirmed = false) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(if (busy) R.string.please_wait else title), style = MaterialTheme.typography.titleMedium)
            }
        }
    }

    if (askReplace) {
        AlertDialog(
            onDismissRequest = ::keepRecords,
            title = { Text(stringResource(R.string.other_account_title)) },
            text = { Text(stringResource(R.string.other_account_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        askReplace = false
                        val pending = waiting
                        if (pending == null) submit(replaceConfirmed = true) else scope.launch { finish(pending, replace = true) }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.go_on)) }
            },
            dismissButton = { TextButton(onClick = ::keepRecords) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@StringRes
private fun failureFor(status: Int) = when (status) {
    400 -> R.string.error_check_details
    401 -> R.string.error_sign_in
    409 -> R.string.error_email_taken
    429 -> R.string.error_too_many_attempts
    else -> R.string.error_server
}

private const val MIN_PASSWORD = 8

private val EmailPattern = Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")
