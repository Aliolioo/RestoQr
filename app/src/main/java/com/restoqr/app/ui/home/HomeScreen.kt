package com.restoqr.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.restoqr.app.BuildConfig
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.restoqr.app.data.AuthRepository
import com.restoqr.app.data.MemberRepository
import com.restoqr.app.data.VoucherRepository
import com.restoqr.app.data.model.isActive
import com.restoqr.app.data.model.MemberTier
import com.restoqr.app.data.model.UserProfile
import com.restoqr.app.data.model.activeTier
import com.restoqr.app.data.model.isGuest
import com.restoqr.app.data.model.isStaff
import com.restoqr.app.ui.account.GuestAccountCard
import com.restoqr.app.ui.account.SignedInRow
import com.restoqr.app.ui.points.PointsCard
import com.restoqr.app.ui.referral.InviteCard
import com.restoqr.app.ui.vouchers.VouchersCard
import com.restoqr.app.data.userMessage
import com.restoqr.app.ui.common.containerViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.stateIn

data class HomeUi(
    val loading: Boolean = true,
    val profile: UserProfile? = null,
    val activeVouchers: Int = 0,
    val error: String? = null,
)

class HomeViewModel(
    private val auth: AuthRepository,
    members: MemberRepository,
    private val vouchers: VoucherRepository,
) : ViewModel() {
    /** What vouchers were last checked for, so they're not re-checked on every update. */
    private var issuedFor: Triple<String, String?, Long?>? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val ui: StateFlow<HomeUi> = auth.uid
        .flatMapLatest { uid ->
            // A vouchers problem shouldn't hide the profile, so it falls back to none.
            combine(members.observeProfile(uid), vouchers.observe(uid).catch { emit(emptyList()) }) { profile, list ->
                HomeUi(loading = false, profile = profile, activeVouchers = list.count { it.isActive() })
            }
        }
        .onEach { it.profile?.let(::issueDueVouchers) }
        .catch { emit(HomeUi(loading = false, error = it.userMessage())) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUi())

    fun signOut() = auth.signOut()

    private fun issueDueVouchers(profile: UserProfile) {
        val key = Triple(profile.uid, profile.phoneNumber, profile.birthdayMonth)
        if (key == issuedFor) return
        issuedFor = key
        viewModelScope.launch {
            // Not worth bothering the guest about; it is retried next time the app opens.
            runCatching { vouchers.issueDue(profile) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onScan: () -> Unit,
    onMembership: () -> Unit,
    onStaff: () -> Unit,
    onStaffPreview: () -> Unit,
    onSignIn: () -> Unit,
    onPoints: () -> Unit,
    onVouchers: () -> Unit,
    onInvite: () -> Unit,
) {
    val vm = containerViewModel { HomeViewModel(it.authRepository, it.memberRepository, it.voucherRepository) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val tier = ui.profile?.activeTier() ?: MemberTier.NONE

    Scaffold(topBar = { CenterAlignedTopAppBar(title = { Text("RestoQR") }) }) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            Icon(
                Icons.Filled.QrCodeScanner, contentDescription = null,
                modifier = Modifier.size(96.dp), tint = MaterialTheme.colorScheme.primary,
            )
            Text("Scan the QR code on your table", style = MaterialTheme.typography.titleLarge)
            Text(
                "See the live menu, order from your seat and get member discounts.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onScan, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("Scan table QR")
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Membership", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (tier == MemberTier.NONE) "Not a member yet. Join to save on every order."
                        else "${tier.displayName} member: ${tier.discountPercent}% off every order"
                    )
                    OutlinedButton(onClick = onMembership) {
                        Icon(Icons.Filled.WorkspacePremium, contentDescription = null)
                        Text(if (tier == MemberTier.NONE) "  Become a member" else "  Manage membership")
                    }
                }
            }

            ui.profile?.let { PointsCard(it.points, tier, onPoints) }
            if (ui.profile != null) VouchersCard(ui.activeVouchers, onVouchers)
            if (ui.profile != null) InviteCard(onInvite)

            if (ui.profile?.isStaff == true) {
                OutlinedButton(onClick = onStaff, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Storefront, contentDescription = null)
                    Text("  Staff dashboard")
                }
            }

            val profile = ui.profile
            when {
                profile == null -> Unit
                profile.isGuest -> GuestAccountCard(
                    "You're using a guest account. Sign in with your phone so your membership" +
                        (if (profile.isStaff) " and staff access" else "") + " stay with you.",
                    onSignIn,
                )
                else -> SignedInRow(profile.phoneNumber.orEmpty(), vm::signOut)
            }

            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            if (BuildConfig.DEBUG) {
                TextButton(onClick = onStaffPreview) { Text("Staff preview (sample data, debug only)") }
            }
        }
    }
}
