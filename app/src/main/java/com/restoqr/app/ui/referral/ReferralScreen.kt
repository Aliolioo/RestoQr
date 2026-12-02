package com.restoqr.app.ui.referral

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.restoqr.app.data.AuthRepository
import com.restoqr.app.data.MemberRepository
import com.restoqr.app.data.Money
import com.restoqr.app.data.ReferralCodes
import com.restoqr.app.data.ReferralRepository
import com.restoqr.app.data.Vouchers
import com.restoqr.app.data.model.Referral
import com.restoqr.app.data.model.UserProfile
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
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReferralUi(
    val loading: Boolean = true,
    val profile: UserProfile? = null,
    val friends: List<Referral> = emptyList(),
    val busy: Boolean = false,
    val message: String? = null,
)

private data class Local(val busy: Boolean = false, val message: String? = null)

class ReferralViewModel(
    auth: AuthRepository,
    members: MemberRepository,
    private val referrals: ReferralRepository,
) : ViewModel() {
    private val local = MutableStateFlow(Local())
    private var codeRequestedFor: String? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val ui: StateFlow<ReferralUi> = combine(
        auth.uid.flatMapLatest { uid ->
            combine(members.observeProfile(uid), referrals.observeReferrals(uid)) { profile, friends ->
                ReferralUi(loading = false, profile = profile, friends = friends)
            }
        }
            .onEach { it.profile?.let(::ensureCode) }
            .catch { emit(ReferralUi(loading = false, message = it.userMessage())) },
        local,
    ) { ui, local -> ui.copy(busy = local.busy, message = local.message ?: ui.message) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReferralUi())

    fun redeem(code: String, onDone: () -> Unit) {
        val profile = ui.value.profile ?: return
        if (local.value.busy) return
        local.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                referrals.redeem(profile, code)
                local.update {
                    it.copy(busy = false, message = "Code applied! Your ${Money.format(Vouchers.REFERRED.value)} voucher is in My vouchers.")
                }
                onDone()
            } catch (e: Exception) {
                local.update { it.copy(busy = false, message = e.userMessage()) }
            }
        }
    }

    fun messageShown() = local.update { it.copy(message = null) }

    /** Phone accounts get their code the first time they open this screen. */
    private fun ensureCode(profile: UserProfile) {
        if (profile.isGuest || profile.referralCode != null || codeRequestedFor == profile.uid) return
        codeRequestedFor = profile.uid
        viewModelScope.launch {
            try {
                referrals.ensureCode(profile)
            } catch (e: Exception) {
                codeRequestedFor = null
                local.update { it.copy(message = e.userMessage()) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReferralScreen(onBack: () -> Unit, onSignIn: () -> Unit) {
    val vm = containerViewModel {
        ReferralViewModel(it.authRepository, it.memberRepository, it.referralRepository)
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val profile = ui.profile

    LaunchedEffect(ui.message) {
        ui.message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Invite friends") }, navigationIcon = { BackButton(onBack) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Headline() }

            when {
                profile == null -> Unit
                profile.isGuest -> item {
                    GuestAccountCard("Sign in with your phone to get your invite code.", onSignIn)
                }
                else -> {
                    item { CodeCard(profile.referralCode) }
                    item {
                        if (profile.referredByCode == null) {
                            EnterCodeCard(busy = ui.busy, onApply = vm::redeem)
                        } else {
                            Text(
                                "You joined with code ${profile.referredByCode}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item { Text("Your friends (${ui.friends.size})", style = MaterialTheme.typography.titleMedium) }
            if (ui.friends.isEmpty() && !ui.loading) {
                item {
                    Text(
                        "No one yet. Friends show up here as soon as they enter your code.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(ui.friends, key = { it.id }) { FriendRow(it) }
        }
    }
}

@Composable
private fun Headline() {
    val reward = Money.format(Vouchers.REFERRED.value)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Filled.GroupAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text("Give $reward, get $reward", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Your friend gets $reward off when they enter your code. You get $reward " +
                "as soon as their first order is served. " +
                "(Min. spend ${Money.format(Vouchers.REFERRED.minSpend)}.)",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CodeCard(code: String?) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Your invite code", style = MaterialTheme.typography.labelLarge)
            if (code == null) {
                CircularProgressIndicator()
            } else {
                Text(
                    code,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 34.sp,
                    letterSpacing = 6.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(code)) }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Copy")
                    }
                    Button(onClick = {
                        val send = Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, ReferralCodes.shareText(code))
                        context.startActivity(Intent.createChooser(send, "Invite a friend"))
                    }) {
                        Icon(Icons.Filled.Share, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Share")
                    }
                }
            }
        }
    }
}

@Composable
private fun EnterCodeCard(busy: Boolean, onApply: (String, () -> Unit) -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    val apply = { onApply(code) { code = "" } }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Got a code from a friend?", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().take(ReferralCodes.LENGTH + 2) },
                    placeholder = { Text("K7QM2X") },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { apply() }),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = apply, enabled = !busy && code.isNotBlank()) { Text("Apply") }
            }
            Text(
                "You can use one invite code.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FriendRow(friend: Referral) {
    Column {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (friend.rewarded) Icons.Filled.CheckCircle else Icons.Filled.HourglassTop,
                contentDescription = null,
                tint = if (friend.rewarded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(friend.maskedPhone)
                Text(
                    if (friend.rewarded) "First order served: your voucher was added"
                    else "Joined, waiting for their first order",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider()
    }
}

/** Compact entry point on the home screen. */
@Composable
fun InviteCard(onOpen: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.GroupAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Invite friends", style = MaterialTheme.typography.titleMedium)
                Text(
                    "You both get ${Money.format(Vouchers.REFERRED.value)} off",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onOpen) { Text("Invite") }
        }
    }
}
