@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.multiakun.ui

import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import com.multiakun.Account
import com.multiakun.AccountStore
import com.multiakun.R
import com.multiakun.ThemeMode
import com.multiakun.WebViewPool
import kotlinx.coroutines.launch

private enum class Dialog { NONE, ADD, RENAME, DELETE, LOGOUT, PROFILE, LINK, THEME, WEBVIEW }

@Composable
fun MainScreen(
    store: AccountStore,
    pool: WebViewPool,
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
    var dialog by remember { mutableStateOf(Dialog.NONE) }
    // Akun sasaran edit, hapus, profil, atau keluar; tidak harus akun aktif.
    var targetId by remember { mutableStateOf<String?>(null) }
    val target = accounts.firstOrNull { it.id == targetId } ?: active
    var menuOpen by remember { mutableStateOf(false) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    // Status diperbarui saat daftar akun dibuka.
    LaunchedEffect(drawer.targetValue) {
        if (drawer.targetValue == DrawerValue.Open) pool.refreshLoaded()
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
    }

    BackHandler {
        val view = pool.peek(active.id)
        when {
            drawer.isOpen -> scope.launch { drawer.close() }
            view?.canGoBack() == true -> view.goBack()
            else -> onExit()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        // Geser hanya untuk menutup, agar tidak bentrok dengan gestur halaman web.
        gesturesEnabled = drawer.isOpen,
        drawerContent = {
            AccountDrawer(
                accounts = accounts,
                activeId = active.id,
                info = pool.info::get,
                onSelect = {
                    select(it.id)
                    scope.launch { drawer.close() }
                },
                onProfile = { show(Dialog.PROFILE, it) },
                onEdit = { show(Dialog.RENAME, it) },
                onRefresh = { pool.refresh(it.id) },
                onDelete = { show(Dialog.DELETE, it) },
                onAdd = { dialog = Dialog.ADD },
            )
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(active.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }) {
                            Icon(Icons.Default.Menu, stringResource(R.string.accounts))
                        }
                    },
                    actions = {
                        IconButton(onClick = { pool.peek(active.id)?.reload() }) {
                            Icon(Icons.Default.Refresh, stringResource(R.string.reload))
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Default.MoreVert, stringResource(R.string.menu))
                            }
                            DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) {
                                listOf(
                                    R.string.paste_link to Dialog.LINK,
                                    R.string.theme to Dialog.THEME,
                                    R.string.webview_info to Dialog.WEBVIEW,
                                ).forEach { (label, next) ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(label)) },
                                        onClick = {
                                            menuOpen = false
                                            dialog = next
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            },
        ) { padding ->
            key(active.id, generation) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .imePadding(),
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
                scope.launch { drawer.close() }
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
                pool.peek(active.id)?.loadUrl(link)
                close()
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
                scope.launch { drawer.close() }
            },
            onHelp = { url ->
                close()
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }.onFailure {
                    Toast.makeText(context, R.string.no_app, Toast.LENGTH_SHORT).show()
                }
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
