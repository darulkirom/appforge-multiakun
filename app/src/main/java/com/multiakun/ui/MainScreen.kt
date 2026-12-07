@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.multiakun.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.multiakun.Account
import com.multiakun.AccountStore
import com.multiakun.FillResult
import com.multiakun.R
import com.multiakun.Status
import com.multiakun.ThemeMode
import com.multiakun.WebViewPool
import com.multiakun.sync.SyncController
import com.multiakun.team.TeamController
import com.multiakun.team.TeamRules
import com.multiakun.update.UpdateController
import kotlinx.coroutines.launch

/** Teks lebih panjang dari ini hanya disalin, agar halaman tidak macet. */
private const val MAX_FILL = 30_000

private enum class Tab(val label: Int, val icon: Int, val filled: Int) {
    CHAT(R.string.tab_chat, R.drawable.ic_tab_chat, R.drawable.ic_tab_chat_filled),
    ACCOUNTS(R.string.tab_accounts, R.drawable.ic_tab_accounts, R.drawable.ic_tab_accounts_filled),
    TEAM(R.string.tab_team, R.drawable.ic_tab_team, R.drawable.ic_tab_team_filled),
    SETTINGS(R.string.tab_settings, R.drawable.ic_tab_settings, R.drawable.ic_tab_settings_filled),
}

private enum class Dialog { NONE, ADD, RENAME, DELETE, LOGOUT, PROFILE, LINK, THEME, WEBVIEW }

@Composable
fun MainScreen(
    store: AccountStore,
    pool: WebViewPool,
    updates: UpdateController,
    sync: SyncController,
    generation: Int,
    onThemeChange: (ThemeMode) -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    var accounts by remember {
        val saved = store.load().ifEmpty {
            listOf(Account(store.newId(), context.getString(R.string.default_account, 1)))
                .also(store::save)
        }
        mutableStateOf(saved)
    }
    var activeId by remember { mutableStateOf(store.activeId) }
    val active = accounts.firstOrNull { it.id == activeId } ?: accounts.first()
    var tab by rememberSaveable { mutableStateOf(Tab.CHAT) }
    // Dialog dan pengalih akun tetap terbuka saat layar diputar atau dilipat.
    var dialog by rememberSaveable { mutableStateOf(Dialog.NONE) }
    var switcher by rememberSaveable { mutableStateOf(false) }
    // Banner limit yang sudah ditutup, menurut akun dan jam reset-nya.
    var dismissedBanner by remember { mutableStateOf<String?>(null) }
    val team = remember { TeamController(context.applicationContext) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Akun sasaran edit, hapus, profil, atau keluar; tidak harus akun aktif.
    var targetId by rememberSaveable { mutableStateOf<String?>(null) }
    val target = accounts.firstOrNull { it.id == targetId } ?: active

    fun notify(message: Int) {
        scope.launch {
            snackbar.showSnackbar(context.getString(message), duration = SnackbarDuration.Long)
        }
    }

    // Status diperbarui saat tab Akun atau Tim dibuka.
    LaunchedEffect(tab) {
        if (tab == Tab.ACCOUNTS || tab == Tab.TEAM) pool.refreshLoaded()
        if (tab == Tab.TEAM) {
            // WebView yang sudah dilepas karena RAM tidak punya alamat lagi; pakai alamat tersimpan.
            team.captureLinks { pool.peek(it)?.url ?: store.lastUrl(it) }
            team.refresh()
        }
    }

    fun select(id: String) {
        pool.flush()
        activeId = id
        store.activeId = id
    }

    fun update(list: List<Account>) {
        accounts = list
        store.save(list)
    }

    fun show(next: Dialog, account: Account) {
        targetId = account.id
        dialog = next
    }

    fun wipe(id: String) {
        if (!pool.delete(id)) store.pendingDelete = store.pendingDelete + id
    }

    fun remove(account: Account) {
        val current = active.id
        val rest = accounts.filterNot { it.id == account.id }.ifEmpty {
            listOf(Account(store.newId(), context.getString(R.string.default_account, 1)))
        }
        update(rest)
        select(if (current == account.id) rest.first().id else current)
        wipe(account.id)
    }

    /** Keluar = ganti profil kosong yang baru, lalu hapus data profil lama. */
    fun logout(account: Account) {
        val wasActive = active.id == account.id
        val current = active.id
        val fresh = account.copy(id = store.newId())
        update(accounts.map { if (it.id == account.id) fresh else it })
        select(if (wasActive) fresh.id else current)
        wipe(account.id)
    }

    fun openPage(account: Account, url: String) {
        val view = pool.peek(account.id)
        if (view != null) view.loadUrl(url) else store.setLastUrl(account.id, url)
        select(account.id)
        tab = Tab.CHAT
    }

    /** Buka akun, salin teks, dan tempel ke kotak chat. Tombol kirim ditekan pengguna. */
    fun openWithText(accountId: String, url: String, text: String, onDone: () -> Unit) {
        // Hasil hanya dicatat bila yang dibuka adalah tugas, bukan gabungan hasil.
        val task = team.openedTask(accountId)?.takeIf {
            text == it.body || text == context.getString(R.string.team_continue_prompt, it.title)
        }
        team.record(task, text)
        val copied = context.copy(text)
        fun report(result: FillResult) {
            val message = when {
                result == FillResult.FILLED -> R.string.fill_done
                !copied -> R.string.fill_failed_no_clipboard
                result == FillResult.OCCUPIED -> R.string.fill_occupied
                else -> R.string.fill_failed
            }
            notify(message)
            onDone()
        }
        if (text.length > MAX_FILL) {
            accounts.firstOrNull { it.id == accountId }?.let { openPage(it, url) }
            report(FillResult.FAILED)
        } else {
            pool.openWithText(accountId, url, text, ::report)
            select(accountId)
            tab = Tab.CHAT
        }
    }

    BackHandler {
        val view = pool.peek(active.id)
        when {
            tab != Tab.CHAT -> tab = Tab.CHAT
            view?.canGoBack() == true -> view.goBack()
            else -> onExit()
        }
    }

    // Bar di bawah (HP) atau rail di sisi (tablet, terlipat terbuka). Disembunyikan saat keyboard
    // tampil agar ruang chat lebih luas.
    val suiteState = rememberNavigationSuiteScaffoldState()
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) {
        if (imeVisible) suiteState.hide() else suiteState.show()
    }

    NavigationSuiteScaffold(
        navigationSuiteItems = {
            Tab.entries.forEach { entry ->
                val selected = entry == tab
                item(
                    selected = selected,
                    onClick = { tab = entry },
                    // Tab aktif memakai ikon terisi; yang lain ikon garis.
                    icon = {
                        Icon(painterResource(if (selected) entry.filled else entry.icon), null)
                    },
                    label = { Text(stringResource(entry.label)) },
                )
            }
        },
        state = suiteState,
    ) {
        Scaffold(
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            // Ketuk untuk berpindah akun dari mana saja.
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { switcher = true }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Avatar(
                                    active.name,
                                    null,
                                    pool.info.get(active.id).photo,
                                    color = accountColor(active.id),
                                    size = 28.dp,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    active.name,
                                    modifier = Modifier.weight(1f, fill = false),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(
                                    Icons.Default.ArrowDropDown,
                                    stringResource(R.string.ux_switch_account),
                                )
                            }
                        },
                        actions = {
                            if (tab == Tab.CHAT) {
                                IconButton(onClick = { pool.peek(active.id)?.reload() }) {
                                    Icon(Icons.Default.Refresh, stringResource(R.string.reload))
                                }
                            }
                        },
                    )
                    // Garis warna akun, supaya jelas akun mana yang sedang dipakai.
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(accountColor(active.id)),
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            val content = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
            when (tab) {
                Tab.CHAT -> Column(content.imePadding()) {
                    team.recording?.takeIf { it.accountId == active.id }?.let {
                        RecordingBar(team, it)
                    }
                    val activeInfo = pool.info.get(active.id)
                    val bannerKey = active.id + ":" + activeInfo.resetAt
                    val limited = TeamRules.isLimited(
                        activeInfo.status,
                        activeInfo.resetAt,
                        System.currentTimeMillis(),
                    )
                    if (limited && dismissedBanner != bannerKey) {
                        val other = accounts.firstOrNull {
                            it.id != active.id && pool.info.get(it.id).status == Status.AVAILABLE
                        }
                        LimitBanner(
                            name = active.name,
                            info = activeInfo,
                            other = other,
                            onSwitch = { other?.let { select(it.id) } },
                            onDismiss = { dismissedBanner = bannerKey },
                        )
                    }
                    key(active.id, generation) {
                        AndroidView(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            factory = {
                                pool.get(active.id).also { view ->
                                    (view.parent as? ViewGroup)?.removeView(view)
                                    view.layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                }
                            },
                        )
                    }
                }
                Tab.ACCOUNTS -> AccountsTab(
                    modifier = content,
                    accounts = accounts,
                    activeId = active.id,
                    info = pool.info::get,
                    onSelect = {
                        select(it.id)
                        tab = Tab.CHAT
                    },
                    onProfile = { show(Dialog.PROFILE, it) },
                    onEdit = { show(Dialog.RENAME, it) },
                    onRefresh = { pool.refresh(it.id) },
                    onRefreshAll = { pool.refreshLoaded() },
                    onDelete = { show(Dialog.DELETE, it) },
                    onAdd = { dialog = Dialog.ADD },
                )
                Tab.TEAM -> TeamTab(
                    modifier = content,
                    team = team,
                    accounts = accounts,
                    info = pool.info::get,
                    snackbar = snackbar,
                    onOpen = ::openWithText,
                    onSettings = { tab = Tab.SETTINGS },
                )
                Tab.SETTINGS -> SettingsTab(
                    modifier = content.imePadding(),
                    theme = store.theme,
                    activeName = active.name,
                    updates = updates,
                    sync = sync,
                    onTheme = { dialog = Dialog.THEME },
                    onPasteLink = { dialog = Dialog.LINK },
                    onWebView = { dialog = Dialog.WEBVIEW },
                )
            }
        }
    }

    if (switcher) {
        AccountSwitcher(
            accounts = accounts,
            activeId = active.id,
            info = pool.info::get,
            onSelect = {
                switcher = false
                select(it.id)
                tab = Tab.CHAT
            },
            onAdd = {
                switcher = false
                dialog = Dialog.ADD
            },
            onManage = {
                switcher = false
                tab = Tab.ACCOUNTS
            },
            onDismiss = { switcher = false },
        )
    }

    val close = { dialog = Dialog.NONE }
    when (dialog) {
        Dialog.NONE -> Unit
        Dialog.ADD -> InputDialog(
            title = stringResource(R.string.add_account),
            label = stringResource(R.string.account_name),
            initial = stringResource(R.string.default_account, accounts.size + 1),
            isValid = { it.isNotEmpty() },
            onConfirm = { name ->
                val account = Account(store.newId(), name)
                update(accounts + account)
                select(account.id)
                close()
                tab = Tab.CHAT
            },
            onDismiss = close,
        )
        Dialog.RENAME -> InputDialog(
            title = stringResource(R.string.rename),
            label = stringResource(R.string.account_name),
            initial = target.name,
            isValid = { it.isNotEmpty() },
            onConfirm = { name ->
                val id = target.id
                update(accounts.map { if (it.id == id) it.copy(name = name) else it })
                close()
            },
            onDismiss = close,
        )
        Dialog.LINK -> InputDialog(
            title = stringResource(R.string.paste_link),
            label = stringResource(R.string.link_label),
            hint = stringResource(R.string.paste_link_hint),
            error = stringResource(R.string.link_invalid),
            isValid = { WebViewPool.isLoginLink(Uri.parse(it)) },
            onConfirm = { link ->
                close()
                openPage(active, link)
            },
            onDismiss = close,
        )
        Dialog.DELETE -> ConfirmDialog(
            message = stringResource(R.string.delete_confirm, target.name),
            onConfirm = {
                val account = target
                close()
                remove(account)
            },
            onDismiss = close,
        )
        Dialog.LOGOUT -> ConfirmDialog(
            message = stringResource(R.string.logout_confirm, target.name),
            confirmLabel = R.string.menu_logout,
            onConfirm = {
                val account = target
                close()
                logout(account)
            },
            onDismiss = close,
        )
        Dialog.PROFILE -> ProfileSheet(
            account = target,
            photo = pool.info.get(target.id).photo,
            onOpenPage = { url ->
                val account = target
                close()
                openPage(account, url)
            },
            onHelp = { url ->
                close()
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }.onFailure { notify(R.string.no_app) }
            },
            onLogout = { dialog = Dialog.LOGOUT },
            onDismiss = close,
        )
        Dialog.THEME -> ThemeDialog(
            current = store.theme,
            onSelect = { mode ->
                close()
                onThemeChange(mode)
            },
            onDismiss = close,
        )
        Dialog.WEBVIEW -> WebViewInfoDialog(close)
    }
}

/** Salin ke clipboard; gagal bila teks melebihi batas sistem. */
private fun Context.copy(text: String): Boolean = runCatching {
    getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
}.isSuccess
