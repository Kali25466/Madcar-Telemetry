package com.olzhasstik.madplus.hub.screens

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.olzhasstik.madplus.account.*
import com.olzhasstik.madplus.hub.theme.*
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val PrimaryBlue = Color(0xFF3388FF)
private val PrimaryOrange = Color(0xFFFF8A32)

private data class Country(val code: String, val name: String)

private val countries = Locale.getISOCountries()
    .sorted()
    .take(193)
    .map { code -> Country(code, Locale("", code).displayCountry) }

private enum class AccountTab { CREATE, LOGIN, SWITCH }

@Composable
fun AccountManagementScreen(
    sharedAccountStateManager: AccountStateManager? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fingerprint = remember { DeviceFingerprint(context).value() }
    val repository = remember { AccountRepository(AccountDatabase.get(context)) }
    val accountStateManager = sharedAccountStateManager ?: remember {
        AccountStateManager(context, repository)
    }
    val currentAccount by accountStateManager.currentAccount.collectAsState()
    if (sharedAccountStateManager == null) {
        DisposableEffect(accountStateManager) {
            onDispose { accountStateManager.close() }
        }
    }
    var selectedTab by remember { mutableStateOf(AccountTab.CREATE) }
    var accounts by remember { mutableStateOf<List<Account>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var successId by remember { mutableStateOf<String?>(null) }
    var switchTarget by remember { mutableStateOf<Account?>(null) }
    var switchingId by remember { mutableStateOf<String?>(null) }
    var switchCount by remember { mutableIntStateOf(0) }
    var lastSwitchAt by remember { mutableStateOf<Long?>(null) }

    fun reload() {
        scope.launch {
            runCatching { repository.listAccounts(fingerprint) }
                .onSuccess { accounts = it }
                .onFailure { error = it.message ?: "Unable to load accounts" }
        }
    }

    LaunchedEffect(Unit) {
        reload()
        val prefs = context.getSharedPreferences("madcar_account_ui", Context.MODE_PRIVATE)
        switchCount = prefs.getInt("switch_count", 0)
        lastSwitchAt = prefs.getLong("last_switch_at", 0L).takeIf { it > 0 }
    }

    Scaffold(
        containerColor = HubBackground,
        bottomBar = {
            NavigationBar(containerColor = HubSurface) {
                AccountTab.values().forEach { tab ->
                    val (label, icon) = when (tab) {
                        AccountTab.CREATE -> "Create" to Icons.Filled.PersonAdd
                        AccountTab.LOGIN -> "Login" to Icons.Filled.Login
                        AccountTab.SWITCH -> "Switch" to Icons.Filled.SwapHoriz
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(icon, label) },
                        label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = HubGreen,
                            selectedTextColor = HubGreen,
                            indicatorColor = HubGreenDim,
                            unselectedIconColor = HubTextTertiary,
                            unselectedTextColor = HubTextTertiary,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            Text("Account Management", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "account-tab-transition",
            ) { tab ->
                when (tab) {
                    AccountTab.CREATE -> CreateAccountTab(
                        accounts = accounts,
                        onCreated = { account ->
                            scope.launch {
                                accountStateManager.accountCreated(account)
                                    .onFailure { error = it.message ?: "Unable to activate account" }
                                successId = account.id
                                accounts = accounts + account
                                selectedTab = AccountTab.LOGIN
                            }
                        },
                        onError = { error = it },
                    )
                    AccountTab.LOGIN -> LoginTab(
                        accounts = accounts,
                        currentAccountId = currentAccount?.id,
                        onQuickLogin = { account ->
                            scope.launch {
                                accountStateManager.switchAccount(account.id)
                                    .onSuccess { reload() }
                                    .onFailure { error = it.message ?: "Login failed" }
                            }
                        },
                    )
                    AccountTab.SWITCH -> SwitchTab(
                        accounts = accounts,
                        currentAccountId = currentAccount?.id,
                        switchCount = switchCount,
                        lastSwitchAt = lastSwitchAt,
                        switchingId = switchingId,
                        onSwitch = { switchTarget = it },
                    )
                }
            }
        }
    }

    successId?.let { id ->
        AlertDialog(
            onDismissRequest = { successId = null },
            title = { Text("Account created") },
            text = { Text("Your account ID is:\n$id") },
            confirmButton = {
                TextButton(onClick = { successId = null }) { Text("Done") }
            },
        )
    }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("Account error") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { error = null }) { Text("OK") }
            },
        )
    }
    switchTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { switchTarget = null },
            title = { Text("Switch account?") },
            text = { Text("Switch to ${target.ingameName}?") },
            confirmButton = {
                TextButton(onClick = {
                    switchTarget = null
                    switchingId = target.id
                    val now = System.currentTimeMillis()
                    switchCount += 1
                    lastSwitchAt = now
                    context.getSharedPreferences("madcar_account_ui", Context.MODE_PRIVATE)
                        .edit()
                        .putInt("switch_count", switchCount)
                        .putLong("last_switch_at", now)
                        .apply()
                    scope.launch {
                        accountStateManager.switchAccount(target.id)
                            .onFailure { error = it.message ?: "Account switch failed" }
                        kotlinx.coroutines.delay(300)
                        switchingId = null
                    }
                }) { Text("Switch") }
            },
            dismissButton = {
                TextButton(onClick = { switchTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateAccountTab(
    accounts: List<Account>,
    onCreated: (Account) -> Unit,
    onError: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fingerprint = remember { DeviceFingerprint(context).value() }
    val repository = remember { AccountRepository(AccountDatabase.get(context)) }
    var name by remember { mutableStateOf("") }
    var ingame by remember { mutableStateOf("") }
    var country by remember { mutableStateOf(countries.first()) }
    var number by remember { mutableIntStateOf(1) }
    var countryOpen by remember { mutableStateOf(false) }
    var numberOpen by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }

    fun create(role: AccountRole) {
        val cleanName = name.trim()
        val cleanGame = ingame.trim()
        when {
            cleanName.length !in 2..50 -> onError("Name must contain 2-50 characters")
            cleanGame.length !in 1..20 -> onError("In-game name must contain 1-20 characters")
            accounts.any { account ->
                account.roles.any { it == role } &&
                    account.name.equals(cleanName, true) &&
                    account.ingameName.equals(cleanGame, true)
            } ->
                onError("This account identity already exists for the selected role")
            else -> scope.launch {
                creating = true
                runCatching {
                    repository.createAccount(
                        CreateAccountRequest(cleanName, cleanGame, country.code, number, role),
                        fingerprint,
                    )
                }.onSuccess(onCreated)
                    .onFailure { onError(it.message ?: "Account creation failed") }
                creating = false
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item {
            AccountTextField("Name", name, { name = it }, "Your full name")
            AccountTextField("In-game Name", ingame, { ingame = it }, "1-20 characters")
        }
        item {
            ExposedDropdownMenuBox(expanded = countryOpen, onExpandedChange = { countryOpen = it }) {
                AccountTextField(
                    "Nationality",
                    "${country.name} (${country.code})",
                    {},
                    "ISO 3166-1",
                    readOnly = true,
                    trailing = { Icon(Icons.Filled.ArrowDropDown, null) },
                    modifier = Modifier.menuAnchor(),
                )
                ExposedDropdownMenu(expanded = countryOpen, onDismissRequest = { countryOpen = false }) {
                    countries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text("${option.name} (${option.code})") },
                            onClick = { country = option; countryOpen = false },
                        )
                    }
                }
            }
        }
        item {
            ExposedDropdownMenuBox(expanded = numberOpen, onExpandedChange = { numberOpen = it }) {
                AccountTextField(
                    "Number",
                    number.toString(),
                    {},
                    "1-99",
                    readOnly = true,
                    trailing = { Icon(Icons.Filled.ArrowDropDown, null) },
                    modifier = Modifier.menuAnchor(),
                )
                ExposedDropdownMenu(expanded = numberOpen, onDismissRequest = { numberOpen = false }) {
                    (1..99).forEach { value ->
                        DropdownMenuItem(
                            text = { Text(value.toString()) },
                            onClick = { number = value; numberOpen = false },
                        )
                    }
                }
            }
        }
        item {
            Button(
                onClick = { create(AccountRole.FIA) },
                enabled = !creating,
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                modifier = Modifier.fillMaxWidth(),
            ) { Icon(Icons.Filled.EmojiEvents, null); Spacer(Modifier.width(8.dp)); Text("Sign up as FIA") }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { create(AccountRole.DRIVER) },
                enabled = !creating,
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                modifier = Modifier.fillMaxWidth(),
            ) { Icon(Icons.Filled.PersonAdd, null); Spacer(Modifier.width(8.dp)); Text("Sign up as Driver") }
        }
    }
}

@Composable
private fun LoginTab(
    accounts: List<Account>,
    currentAccountId: String?,
    onQuickLogin: (Account) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = accounts.filter {
        query.isBlank() ||
            it.name.contains(query, true) ||
            it.ingameName.contains(query, true)
    }.sortedByDescending { it.lastActive }.take(if (query.isBlank()) 4 else accounts.size)
    Column(Modifier.fillMaxSize()) {
        AccountTextField("Search accounts", query, { query = it }, "Name or in-game name")
        Spacer(Modifier.height(10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            items(filtered, key = { it.id }) { account ->
                AccountCard(account, currentAccountId == account.id) {
                    onQuickLogin(account)
                }
            }
        }
    }
}

@Composable
private fun SwitchTab(
    accounts: List<Account>,
    currentAccountId: String?,
    switchCount: Int,
    lastSwitchAt: Long?,
    switchingId: String?,
    onSwitch: (Account) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Text("Switches: $switchCount", color = HubTextSecondary)
        lastSwitchAt?.let {
            Text("Last switch: ${formatTime(it)}", color = HubTextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            items(accounts, key = { it.id }) { account ->
                AccountCard(
                    account = account,
                    selected = currentAccountId == account.id || switchingId == account.id,
                    onClick = { if (account.id != currentAccountId) onSwitch(account) },
                )
            }
        }
    }
}

@Composable
private fun AccountCard(account: Account, selected: Boolean, onClick: () -> Unit) {
    val role = account.roles.firstOrNull()
    val roleColor = when (role) {
        AccountRole.FIA -> PrimaryBlue
        AccountRole.DRIVER -> PrimaryOrange
        else -> HubPurple
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) roleColor.copy(alpha = .18f) else HubSurface)
            .border(1.dp, if (selected) roleColor else HubBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (role == AccountRole.FIA) "♛" else "⛑", color = roleColor, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(account.ingameName, fontWeight = FontWeight.Bold)
            Text("${account.name}  ${DriverNumberSystem.badge(account.number)}", color = HubTextSecondary)
            Text("Last login: ${formatTime(account.lastActive)}", color = HubTextTertiary, style = MaterialTheme.typography.bodySmall)
        }
        AssistChip(
            onClick = {},
            label = { Text(role?.value ?: "ACCOUNT") },
            colors = AssistChipDefaults.assistChipColors(
                labelColor = roleColor,
                containerColor = roleColor.copy(alpha = .14f),
            ),
        )
        Icon(Icons.Filled.ChevronRight, null, tint = HubTextTertiary)
    }
}

@Composable
private fun AccountTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    readOnly: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        readOnly = readOnly,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        trailingIcon = trailing,
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
    )
}

private fun formatTime(timestamp: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(timestamp))
