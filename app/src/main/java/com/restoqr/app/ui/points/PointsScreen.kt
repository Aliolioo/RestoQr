package com.restoqr.app.ui.points

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stars
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.restoqr.app.data.AuthRepository
import com.restoqr.app.data.MemberRepository
import com.restoqr.app.data.Money
import com.restoqr.app.data.Points
import com.restoqr.app.data.model.MemberTier
import com.restoqr.app.data.model.PointsEntry
import com.restoqr.app.data.model.UserProfile
import com.restoqr.app.data.model.activeTier
import com.restoqr.app.data.model.isGuest
import com.restoqr.app.data.userMessage
import com.restoqr.app.ui.account.GuestAccountCard
import com.restoqr.app.ui.common.BackButton
import com.restoqr.app.ui.common.containerViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import java.text.DateFormat

data class PointsUi(
    val loading: Boolean = true,
    val profile: UserProfile? = null,
    val history: List<PointsEntry> = emptyList(),
    val error: String? = null,
)

class PointsViewModel(auth: AuthRepository, members: MemberRepository) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val ui: StateFlow<PointsUi> = auth.uid
        .flatMapLatest { uid ->
            combine(members.observeProfile(uid), members.observePointsHistory(uid)) { profile, history ->
                PointsUi(loading = false, profile = profile, history = history)
            }
        }
        .catch { emit(PointsUi(loading = false, error = it.userMessage())) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PointsUi())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PointsScreen(onBack: () -> Unit, onSignIn: () -> Unit) {
    val vm = containerViewModel { PointsViewModel(it.authRepository, it.memberRepository) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val profile = ui.profile
    val tier = profile?.activeTier() ?: MemberTier.NONE

    Scaffold(
        topBar = { TopAppBar(title = { Text("Points") }, navigationIcon = { BackButton(onBack) }) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { BalanceCard(profile?.points ?: 0, tier) }

            if (profile?.isGuest == true && profile.points > 0) {
                item {
                    GuestAccountCard(
                        "Your points are on a guest account. Sign in with your phone so you don't lose them.",
                        onSignIn,
                    )
                }
            }

            item { HowItWorks(tier) }

            item { Text("History", style = MaterialTheme.typography.titleMedium) }
            if (ui.history.isEmpty() && !ui.loading) {
                item {
                    Text(
                        "No points yet. Order at a table and they'll appear here once your food is served.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(ui.history, key = { it.id }) { HistoryRow(it) }

            ui.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        }
    }
}

@Composable
private fun BalanceCard(points: Long, tier: MemberTier) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Your balance", style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Stars, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("$points points", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
            Text("Worth ${Money.format(Points.value(points))} off your next order")
            if (tier != MemberTier.NONE) {
                Text(
                    "${tier.displayName} member: you earn ${tier.pointsMultiplier}x points",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun HowItWorks(tier: MemberTier) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("How it works", style = MaterialTheme.typography.titleMedium)
            Text("• Earn ${tier.pointsMultiplier} point${if (tier.pointsMultiplier > 1) "s" else ""} for every ${Money.format(Points.SPEND_PER_POINT)} you spend.")
            Text("• Points arrive when staff mark your order served.")
            Text("• Use ${Points.REDEEM_BLOCK} points for ${Money.format(Points.BLOCK_VALUE)} off. Turn on \"Use points\" in your cart.")
            Text(
                "• Silver members earn ${MemberTier.SILVER.pointsMultiplier}x and Gold ${MemberTier.GOLD.pointsMultiplier}x points.",
                color = if (tier == MemberTier.NONE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun HistoryRow(entry: PointsEntry) {
    val earned = entry.delta > 0
    Column {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (earned) "Earned from an order" else "Used on an order")
                entry.createdAt?.toDate()?.let {
                    Text(
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(it),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                (if (earned) "+" else "") + entry.delta,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (earned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider()
    }
}

/** Compact balance shown on the home screen. */
@Composable
fun PointsCard(points: Long, tier: MemberTier, onOpen: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Stars, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("$points points", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (points >= Points.REDEEM_BLOCK) "Worth ${Money.format(Points.value(points))} off"
                    else "Earn ${tier.pointsMultiplier}x per ${Money.format(Points.SPEND_PER_POINT)} spent",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onOpen) { Text("View") }
        }
    }
}
