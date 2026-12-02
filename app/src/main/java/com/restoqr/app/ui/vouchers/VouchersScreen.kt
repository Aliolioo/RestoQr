package com.restoqr.app.ui.vouchers

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.restoqr.app.data.AuthRepository
import com.restoqr.app.data.MemberRepository
import com.restoqr.app.data.Money
import com.restoqr.app.data.VoucherRepository
import com.restoqr.app.data.Vouchers
import com.restoqr.app.data.model.UserProfile
import com.restoqr.app.data.model.Voucher
import com.restoqr.app.data.model.isActive
import com.restoqr.app.data.model.isGuest
import com.restoqr.app.data.userMessage
import com.restoqr.app.ui.account.GuestAccountCard
import com.restoqr.app.ui.common.BackButton
import com.restoqr.app.ui.common.containerViewModel
import com.restoqr.app.ui.menu.MenuUi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.TimeZone

data class VouchersUi(
    val loading: Boolean = true,
    val profile: UserProfile? = null,
    val vouchers: List<Voucher> = emptyList(),
    val error: String? = null,
) {
    val active: List<Voucher> get() = vouchers.filter { it.isActive() }
    val past: List<Voucher> get() = vouchers.filterNot { it.isActive() }
}

class VouchersViewModel(
    private val auth: AuthRepository,
    members: MemberRepository,
    private val voucherRepo: VoucherRepository,
) : ViewModel() {
    private val error = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val ui: StateFlow<VouchersUi> = combine(
        auth.uid.flatMapLatest { uid ->
            combine(members.observeProfile(uid), voucherRepo.observe(uid)) { profile, vouchers ->
                VouchersUi(loading = false, profile = profile, vouchers = vouchers)
            }
        }.catch { emit(VouchersUi(loading = false, error = it.userMessage())) },
        error,
    ) { ui, error -> if (error != null) ui.copy(error = error) else ui }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VouchersUi())

    fun setBirthday(month: Int, day: Int) {
        viewModelScope.launch {
            try {
                val uid = auth.ensureSignedIn()
                voucherRepo.setBirthday(uid, month, day)
                ui.value.profile?.let {
                    voucherRepo.issueDue(it.copy(birthdayMonth = month.toLong(), birthdayDay = day.toLong()))
                }
            } catch (e: Exception) {
                error.value = e.userMessage()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VouchersScreen(onBack: () -> Unit, onSignIn: () -> Unit) {
    val vm = containerViewModel {
        VouchersViewModel(it.authRepository, it.memberRepository, it.voucherRepository)
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val profile = ui.profile

    Scaffold(
        topBar = { TopAppBar(title = { Text("My vouchers") }, navigationIcon = { BackButton(onBack) }) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                profile == null -> Unit
                profile.isGuest -> item {
                    GuestAccountCard(
                        "Sign in with your phone to get a ${Money.format(Vouchers.WELCOME.value)} welcome voucher " +
                            "and a birthday treat every year.",
                        onSignIn,
                    )
                }
                profile.birthdayMonth == null -> item { BirthdayCard(onSave = vm::setBirthday) }
                else -> item {
                    Text(
                        "Birthday: ${birthdayText(profile)}. Your treat arrives in that month.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (ui.active.isEmpty() && !ui.loading) {
                item {
                    Text(
                        "No vouchers right now.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(ui.active, key = { it.id }) { VoucherTicket(it) }

            if (ui.past.isNotEmpty()) {
                item { Text("Used and expired", style = MaterialTheme.typography.titleSmall) }
                items(ui.past, key = { it.id }) { VoucherTicket(it, Modifier.alpha(0.5f)) }
            }

            item {
                Text(
                    "Use a voucher by tapping \"Add voucher\" in your cart. One voucher per order.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ui.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        }
    }
}

@Composable
fun VoucherTicket(voucher: Voucher, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (voucher.source == Vouchers.SOURCE_BIRTHDAY) Icons.Filled.Cake else Icons.Filled.ConfirmationNumber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(voucher.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(Vouchers.describe(voucher.type, voucher.value, voucher.maxDiscount, voucher.minSpend))
                Text(
                    statusText(voucher),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            trailing()
        }
    }
}

private fun statusText(voucher: Voucher): String {
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM)
    return when {
        voucher.usedAt != null || voucher.usedOrderId != null -> "Used"
        !voucher.isActive() -> "Expired"
        voucher.expiresAt != null -> "Valid until " + date.format(voucher.expiresAt.toDate())
        else -> "No expiry"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BirthdayCard(onSave: (month: Int, day: Int) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Cake, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Get a birthday treat", style = MaterialTheme.typography.titleMedium)
            }
            Text("Tell us your birthday and get 20% off (up to ${Money.format(50_000)}) all month long.")
            FilledTonalButton(onClick = { picking = true }) { Text("Add my birthday") }
        }
    }

    if (picking) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(
                    enabled = state.selectedDateMillis != null,
                    onClick = {
                        // The picker returns UTC midnight of the chosen day.
                        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
                        cal.timeInMillis = requireNotNull(state.selectedDateMillis)
                        picked = cal.get(Calendar.MONTH) + 1 to cal.get(Calendar.DAY_OF_MONTH)
                        picking = false
                    },
                ) { Text("Next") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        ) { DatePicker(state, title = { Text("Your birthday", Modifier.padding(start = 24.dp, top = 16.dp)) }) }
    }

    picked?.let { (month, day) ->
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text("Save ${monthName(month)} $day?") },
            text = { Text("You can only set your birthday once.") },
            confirmButton = { TextButton(onClick = { onSave(month, day); picked = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { picked = null }) { Text("Change") } },
        )
    }
}

private fun monthName(month: Int): String = DateFormatSymbols().months[month - 1]

private fun birthdayText(profile: UserProfile): String =
    "${monthName(profile.birthdayMonth!!.toInt())} ${profile.birthdayDay ?: ""}".trim()

// ---- Cart ----

@Composable
fun VoucherRow(ui: MenuUi, enabled: Boolean, onClick: () -> Unit) {
    val voucher = ui.voucher
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.ConfirmationNumber, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            when {
                voucher == null -> Text(
                    "Add voucher (${ui.vouchers.size} available)",
                    color = MaterialTheme.colorScheme.primary,
                )
                ui.voucherDiscount == 0L -> {
                    Text(voucher.title)
                    Text(
                        "Spend ${Money.format(voucher.minSpend - (ui.subtotal - ui.discount))} more to use it",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                else -> Text(voucher.title)
            }
        }
        if (ui.voucherDiscount > 0) {
            Text("-" + Money.format(ui.voucherDiscount), color = MaterialTheme.colorScheme.primary)
        } else {
            Icon(Icons.Filled.ChevronRight, contentDescription = null)
        }
    }
}

@Composable
fun VoucherPicker(ui: MenuUi, onSelect: (String?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose a voucher") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ui.vouchers, key = { it.id }) { voucher ->
                    val off = ui.voucherDiscountFor(voucher)
                    val selected = voucher.id == ui.selectedVoucherId
                    VoucherTicket(
                        voucher,
                        Modifier
                            .selectable(selected = selected, enabled = off > 0, onClick = { onSelect(voucher.id) })
                            .alpha(if (off > 0) 1f else 0.5f),
                    ) {
                        RadioButton(selected = selected, onClick = null, enabled = off > 0)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = {
            if (ui.selectedVoucherId != null) {
                TextButton(onClick = { onSelect(null) }) { Text("Don't use a voucher") }
            }
        },
    )
}

// ---- Home ----

/** Compact summary on the home screen. */
@Composable
fun VouchersCard(activeCount: Int, onOpen: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ConfirmationNumber, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(
                when (activeCount) {
                    0 -> "No vouchers yet"
                    1 -> "1 voucher ready to use"
                    else -> "$activeCount vouchers ready to use"
                },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = onOpen) { Text("View") }
        }
    }
}
