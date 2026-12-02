package com.restoqr.app.ui.membership

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.restoqr.app.data.AuthRepository
import com.restoqr.app.data.BillingGateway
import com.restoqr.app.data.MemberRepository
import com.restoqr.app.data.Money
import com.restoqr.app.data.model.MemberTier
import com.restoqr.app.data.model.UserProfile
import com.restoqr.app.data.model.activeTier
import com.restoqr.app.data.model.isGuest
import com.restoqr.app.data.userMessage
import com.restoqr.app.ui.account.GuestAccountCard
import com.restoqr.app.ui.common.BackButton
import com.restoqr.app.ui.common.containerViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.DateFormat

data class MembershipUi(
    val profile: UserProfile? = null,
    val busy: Boolean = false,
    val message: String? = null,
) {
    val tier: MemberTier get() = profile?.activeTier() ?: MemberTier.NONE
}

class MembershipViewModel(
    private val auth: AuthRepository,
    private val members: MemberRepository,
    private val billing: BillingGateway,
) : ViewModel() {
    private val busy = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val ui: StateFlow<MembershipUi> = combine(
        auth.uid
            .flatMapLatest { members.observeProfile(it) }
            .onStart { emit(null) }
            .catch { message.value = it.userMessage(); emit(null) },
        busy,
        message,
    ) { profile, busy, message -> MembershipUi(profile, busy, message) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MembershipUi())

    fun subscribe(tier: MemberTier) = runBusy {
        if (billing.purchase(tier)) {
            members.activate(auth.ensureSignedIn(), tier)
            message.value = "Welcome to ${tier.displayName}!"
        } else {
            message.value = "Payment was cancelled."
        }
    }

    fun cancel() = runBusy {
        members.cancel(auth.ensureSignedIn())
        message.value = "Membership cancelled."
    }

    private fun runBusy(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                message.value = e.userMessage()
            } finally {
                busy.value = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MembershipScreen(onBack: () -> Unit, onSignIn: () -> Unit) {
    val vm = containerViewModel { MembershipViewModel(it.authRepository, it.memberRepository, it.billing) }
    val ui by vm.ui.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Membership") }, navigationIcon = { BackButton(onBack) }) }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val current = ui.tier
            val until = ui.profile?.memberUntil?.toDate()
            Text(
                when {
                    current == MemberTier.NONE -> "You're not a member yet."
                    until != null -> "You're a ${current.displayName} member until " +
                        DateFormat.getDateInstance().format(until)
                    else -> "You're a ${current.displayName} member."
                },
                style = MaterialTheme.typography.titleMedium,
            )

            if (ui.profile?.isGuest == true) {
                GuestAccountCard(
                    if (current == MemberTier.NONE) "Sign in with your phone before subscribing so you never lose your membership."
                    else "Your membership is on a guest account. Sign in with your phone to keep it if you reinstall.",
                    onSignIn,
                )
            }

            MemberTier.purchasable.forEach { tier ->
                val isCurrent = tier == current
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    border = if (isCurrent) BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                    else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tier.displayName, style = MaterialTheme.typography.titleLarge)
                        Text("${Money.format(tier.monthlyPrice)} / month")
                        tier.perks.forEach { Text("- $it") }
                        if (isCurrent) {
                            Text("Your current plan", color = MaterialTheme.colorScheme.primary)
                        } else {
                            Button(onClick = { vm.subscribe(tier) }, enabled = !ui.busy) {
                                Text(if (current == MemberTier.NONE) "Subscribe" else "Switch to ${tier.displayName}")
                            }
                        }
                    }
                }
            }

            if (current != MemberTier.NONE) {
                TextButton(onClick = vm::cancel, enabled = !ui.busy) { Text("Cancel membership") }
            }

            ui.message?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }

            Text(
                "Demo build: payments are simulated. Real billing goes through Google Play.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
