package com.restoqr.app.ui.account

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthProvider
import com.restoqr.app.data.AuthRepository
import com.restoqr.app.data.PhoneNumbers
import com.restoqr.app.data.PhoneSignInResult
import com.restoqr.app.data.PhoneVerification
import com.restoqr.app.data.userMessage
import com.restoqr.app.ui.common.BackButton
import com.restoqr.app.ui.common.containerViewModel
import com.restoqr.app.ui.common.findActivity
import com.restoqr.app.ui.common.rememberNowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

enum class SignInStep { PHONE, CODE }

data class PhoneSignInUi(
    val step: SignInStep = SignInStep.PHONE,
    val phone: String = "",
    val code: String = "",
    /** The E.164 number the code went to. */
    val sentTo: String = "",
    /** When "Resend code" becomes available, in epoch millis. */
    val resendAt: Long = 0,
    val busy: Boolean = false,
    val error: String? = null,
    val result: PhoneSignInResult? = null,
)

class PhoneSignInViewModel(private val auth: AuthRepository) : ViewModel() {
    private val _ui = MutableStateFlow(PhoneSignInUi())
    val ui: StateFlow<PhoneSignInUi> = _ui.asStateFlow()

    private var verificationId: String? = null
    private var resendToken: PhoneAuthProvider.ForceResendingToken? = null
    private var verifyJob: Job? = null

    fun onPhoneChange(value: String) = _ui.update { it.copy(phone = value, error = null) }

    fun onCodeChange(value: String) {
        val digits = value.filter(Char::isDigit).take(CODE_LENGTH)
        _ui.update { it.copy(code = digits, error = null) }
        if (digits.length == CODE_LENGTH) verifyCode()
    }

    fun sendCode(activity: Activity, resend: Boolean = false) {
        val state = _ui.value
        if (state.busy) return
        val number = if (resend) state.sentTo else PhoneNumbers.normalize(state.phone)
        if (number.isNullOrEmpty()) {
            _ui.update { it.copy(error = "Enter a valid mobile number.") }
            return
        }
        _ui.update { it.copy(busy = true, error = null) }
        verifyJob?.cancel()
        verifyJob = viewModelScope.launch {
            try {
                auth.verifyPhone(activity, number, resendToken.takeIf { resend }).collect { event ->
                    when (event) {
                        is PhoneVerification.CodeSent -> {
                            verificationId = event.verificationId
                            resendToken = event.resendToken
                            _ui.update {
                                it.copy(
                                    step = SignInStep.CODE,
                                    sentTo = number,
                                    code = "",
                                    busy = false,
                                    resendAt = System.currentTimeMillis() +
                                        TimeUnit.SECONDS.toMillis(AuthRepository.CODE_TIMEOUT_SECONDS),
                                )
                            }
                        }
                        is PhoneVerification.AutoVerified -> signIn(event.credential)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(busy = false, error = e.userMessage()) }
            }
        }
    }

    fun verifyCode() {
        val id = verificationId ?: return
        val code = _ui.value.code
        if (code.length != CODE_LENGTH || _ui.value.busy) return
        viewModelScope.launch { signIn(auth.credential(id, code)) }
    }

    fun changeNumber() {
        verifyJob?.cancel()
        _ui.update { it.copy(step = SignInStep.PHONE, code = "", busy = false, error = null) }
    }

    private suspend fun signIn(credential: PhoneAuthCredential) {
        _ui.update { it.copy(busy = true, error = null) }
        try {
            val result = auth.signInWithPhone(credential)
            verifyJob?.cancel()
            _ui.update { it.copy(busy = false, result = result) }
        } catch (e: Exception) {
            _ui.update { it.copy(busy = false, code = "", error = e.userMessage()) }
        }
    }

    companion object {
        const val CODE_LENGTH = 6
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneSignInScreen(onBack: () -> Unit, onSignedIn: () -> Unit) {
    val vm = containerViewModel { PhoneSignInViewModel(it.authRepository) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(ui.result) {
        val result = ui.result ?: return@LaunchedEffect
        val text = when (result) {
            PhoneSignInResult.LINKED -> "Signed in. Your membership is now saved to your number."
            PhoneSignInResult.SWITCHED -> "Welcome back! Signed in to your account."
        }
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        onSignedIn()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sign in") },
                navigationIcon = {
                    BackButton(if (ui.step == SignInStep.CODE) vm::changeNumber else onBack)
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (ui.step) {
                SignInStep.PHONE -> PhoneStep(
                    ui = ui,
                    onPhoneChange = vm::onPhoneChange,
                    onSend = { vm.sendCode(context.findActivity()) },
                )
                SignInStep.CODE -> CodeStep(
                    ui = ui,
                    onCodeChange = vm::onCodeChange,
                    onVerify = vm::verifyCode,
                    onResend = { vm.sendCode(context.findActivity(), resend = true) },
                    onChangeNumber = vm::changeNumber,
                )
            }

            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun PhoneStep(ui: PhoneSignInUi, onPhoneChange: (String) -> Unit, onSend: () -> Unit) {
    Icon(
        Icons.Filled.Smartphone, contentDescription = null,
        modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary,
    )
    Text("Sign in with your phone", style = MaterialTheme.typography.headlineSmall)
    Text(
        "We'll text you a 6-digit code. Your membership is saved to your number, " +
            "so you keep it on a new phone or after reinstalling.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = ui.phone,
        onValueChange = onPhoneChange,
        label = { Text("Mobile number") },
        placeholder = { Text("0812 3456 7890") },
        supportingText = { Text("Outside Indonesia? Start with + and your country code.") },
        singleLine = true,
        enabled = !ui.busy,
        isError = ui.error != null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { onSend() }),
        modifier = Modifier.fillMaxWidth(),
    )
    BusyButton("Send code", busy = ui.busy, enabled = ui.phone.isNotBlank(), onClick = onSend)
}

@Composable
private fun CodeStep(
    ui: PhoneSignInUi,
    onCodeChange: (String) -> Unit,
    onVerify: () -> Unit,
    onResend: () -> Unit,
    onChangeNumber: () -> Unit,
) {
    val now = rememberNowMillis(periodMillis = 1_000)
    val waitSeconds = TimeUnit.MILLISECONDS.toSeconds(ui.resendAt - now + 999).coerceAtLeast(0)

    Icon(
        Icons.Filled.Sms, contentDescription = null,
        modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary,
    )
    Text("Enter the code", style = MaterialTheme.typography.headlineSmall)
    Text(
        "We sent a 6-digit code to ${ui.sentTo}. On most phones it fills in by itself.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = ui.code,
        onValueChange = onCodeChange,
        label = { Text("6-digit code") },
        singleLine = true,
        enabled = !ui.busy,
        isError = ui.error != null,
        textStyle = MaterialTheme.typography.headlineSmall,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onVerify() }),
        modifier = Modifier.fillMaxWidth(),
    )
    BusyButton(
        "Verify", busy = ui.busy,
        enabled = ui.code.length == PhoneSignInViewModel.CODE_LENGTH, onClick = onVerify,
    )
    Column {
        TextButton(onClick = onResend, enabled = waitSeconds == 0L && !ui.busy) {
            Text(
                if (waitSeconds > 0) "Resend code in %d:%02d".format(waitSeconds / 60, waitSeconds % 60)
                else "Resend code"
            )
        }
        TextButton(onClick = onChangeNumber, enabled = !ui.busy) { Text("Use a different number") }
    }
}

@Composable
private fun BusyButton(text: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = Modifier.fillMaxWidth().height(52.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(12.dp))
        }
        Text(text)
    }
}
