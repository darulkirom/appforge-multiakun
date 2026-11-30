@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.multiakun.ui

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.multiakun.Account
import com.multiakun.AccountStore
import com.multiakun.R
import com.multiakun.ThemeMode
import com.multiakun.WebViewPool
import kotlinx.coroutines.launch

private enum class Dialog { NONE, ADD, RENAME, DELETE, LINK, THEME, WEBVIEW }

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
    var menuOpen by remember { mutableStateOf(false) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    fun select(id: String) {
        pool.flush()
        activeId = id
        store.activeId = id
    }

    fun update(list: List<Account>) {
        accounts = list
        store.save(list)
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
            ModalDrawerSheet {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                    Text(
                        stringResource(R.string.accounts),
                        Modifier.padding(12.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    accounts.forEach { account ->
                        NavigationDrawerItem(
                            label = { Text(account.name) },
                            selected = account.id == active.id,
                            onClick = {
                                select(account.id)
                                scope.launch { drawer.close() }
                            },
                        )
                    }
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Add, null) },
                        label = { Text(stringResource(R.string.add_account)) },
                        selected = false,
                        onClick = {
                            dialog = Dialog.ADD
                            scope.launch { drawer.close() }
                        },
                    )
                    Text(
                        stringResource(R.string.unofficial),
                        Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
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
                                    R.string.rename to Dialog.RENAME,
                                    R.string.delete to Dialog.DELETE,
                                    R.string.theme to Dialog.THEME,
                                    R.string.webview_info to Dialog.WEBVIEW,
                                ).forEach { (label, target) ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(label)) },
                                        onClick = {
                                            menuOpen = false
                                            dialog = target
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
            },
            onDismiss = close,
        )
        Dialog.RENAME -> InputDialog(
            title = stringResource(R.string.rename),
            label = stringResource(R.string.account_name),
            initial = active.name,
            isValid = { it.isNotEmpty() },
            onConfirm = { name ->
                update(accounts.map { if (it.id == active.id) it.copy(name = name) else it })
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
            message = stringResource(R.string.delete_confirm, active.name),
            onConfirm = {
                val removed = active.id
                val rest = accounts.filterNot { it.id == removed }.ifEmpty {
                    listOf(Account(store.newId(), context.getString(R.string.default_account, 1)))
                }
                update(rest)
                select(rest.first().id)
                if (!pool.delete(removed)) store.pendingDelete = store.pendingDelete + removed
                close()
            },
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
