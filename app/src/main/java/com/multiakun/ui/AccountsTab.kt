@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.multiakun.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.multiakun.Account
import com.multiakun.AccountInfo
import com.multiakun.R
import com.multiakun.Status
import kotlinx.coroutines.delay

/**
 * Kolom bertambah di layar lebar (tablet, HP terlipat terbuka): lebar minimum satu kartu 340dp.
 */
@Composable
fun AccountsTab(
    modifier: Modifier,
    accounts: List<Account>,
    activeId: String,
    info: (String) -> AccountInfo,
    onSelect: (Account) -> Unit,
    onProfile: (Account) -> Unit,
    onEdit: (Account) -> Unit,
    onRefresh: (Account) -> Unit,
    onRefreshAll: () -> Unit,
    onDelete: (Account) -> Unit,
    onAdd: () -> Unit,
) {
    var refreshing by remember { mutableStateOf(false) }
    // Pembaruan berjalan di latar tanpa sinyal selesai, jadi indikator ditutup setelah jeda singkat.
    LaunchedEffect(refreshing) {
        if (refreshing) {
            delay(1_500)
            refreshing = false
        }
    }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            onRefreshAll()
        },
        modifier = modifier,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(340.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(accounts, key = { it.id }, contentType = { "account" }) { account ->
                AccountRow(
                    account = account,
                    selected = account.id == activeId,
                    state = info(account.id),
                    onSelect = { onSelect(account) },
                    onProfile = { onProfile(account) },
                    onEdit = { onEdit(account) },
                    onRefresh = { onRefresh(account) },
                    onDelete = { onDelete(account) },
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "add") {
                Button(
                    onClick = onAdd,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                ) {
                    Icon(Icons.Default.Add, null)
                    Text(stringResource(R.string.add_account), Modifier.padding(start = 8.dp))
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "footer") {
                Text(
                    stringResource(R.string.unofficial),
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AccountRow(
    account: Account,
    selected: Boolean,
    state: AccountInfo,
    onSelect: () -> Unit,
    onProfile: () -> Unit,
    onEdit: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow)
            .clickable(onClick = onSelect)
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(
            account.name,
            stringResource(R.string.profile_of, account.name),
            state.photo,
            onClick = onProfile,
            color = accountColor(account.id),
        )
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                account.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            accountDetail(state)?.let {
                Text(
                    it,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (state.status == Status.AVAILABLE && state.percent >= 0) {
                LinearWavyProgressIndicator(
                    progress = { state.percent / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    color = if (state.percent >= 90) scheme.error else scheme.primary,
                )
            }
        }
        StatusChip(state)
        AccountMenu(account.name, onEdit = onEdit, onRefresh = onRefresh, onDelete = onDelete)
    }
}

@Composable
private fun AccountMenu(
    name: String,
    onEdit: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.account_menu, name))
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            listOf(
                R.string.menu_edit to onEdit,
                R.string.menu_refresh_status to onRefresh,
                R.string.delete to onDelete,
            ).forEach { (label, action) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        open = false
                        action()
                    },
                )
            }
        }
    }
}

/** Foto profil bila ada, selain itu inisial nama akun di atas warna penanda akun. */
@Composable
fun Avatar(
    name: String,
    description: String?,
    photo: ImageBitmap?,
    onClick: (() -> Unit)? = null,
    color: Color = Color.Unspecified,
    size: Dp = 40.dp,
) {
    val plain = color == Color.Unspecified
    var modifier = Modifier
        .size(size)
        .clip(CircleShape)
        .background(if (plain) MaterialTheme.colorScheme.primary else color)
    if (onClick != null) modifier = modifier.clickable(onClick = onClick)
    if (description != null) modifier = modifier.semantics { contentDescription = description }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (photo != null) {
            Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text(
                name.trim().take(1).uppercase(),
                color = if (plain) MaterialTheme.colorScheme.onPrimary else Color.White,
                style = if (size < 36.dp) {
                    MaterialTheme.typography.labelLarge
                } else {
                    MaterialTheme.typography.titleMedium
                },
            )
        }
    }
}
