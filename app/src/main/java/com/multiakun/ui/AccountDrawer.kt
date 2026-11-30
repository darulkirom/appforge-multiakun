package com.multiakun.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multiakun.Account
import com.multiakun.AccountInfo
import com.multiakun.R
import com.multiakun.Status
import java.util.Date

@Composable
fun AccountDrawer(
    accounts: List<Account>,
    activeId: String,
    info: (String) -> AccountInfo,
    onSelect: (Account) -> Unit,
    onProfile: (Account) -> Unit,
    onEdit: (Account) -> Unit,
    onRefresh: (Account) -> Unit,
    onDelete: (Account) -> Unit,
    onAdd: () -> Unit,
) {
    ModalDrawerSheet {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
            Text(
                stringResource(R.string.accounts),
                Modifier.padding(12.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            accounts.forEach { account ->
                key(account.id) {
                    val state = info(account.id)
                    NavigationDrawerItem(
                        icon = {
                            Avatar(
                                account.name,
                                stringResource(R.string.profile_of, account.name),
                                state.photo,
                            ) { onProfile(account) }
                        },
                        label = { AccountLabel(account.name, state) },
                        badge = {
                            AccountMenu(
                                account.name,
                                onEdit = { onEdit(account) },
                                onRefresh = { onRefresh(account) },
                                onDelete = { onDelete(account) },
                            )
                        },
                        selected = account.id == activeId,
                        onClick = { onSelect(account) },
                    )
                }
            }
            NavigationDrawerItem(
                icon = { Icon(Icons.Default.Add, null) },
                label = { Text(stringResource(R.string.add_account)) },
                selected = false,
                onClick = onAdd,
            )
            Text(
                stringResource(R.string.unofficial),
                Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Nama akun, rincian kecil di bawahnya, dan status limit di sampingnya. */
@Composable
private fun AccountLabel(name: String, info: AccountInfo) {
    val resetPassed = info.status == Status.LIMITED &&
        info.resetAt > 0 && System.currentTimeMillis() > info.resetAt
    val label = when {
        resetPassed -> R.string.status_recheck
        info.status == Status.AVAILABLE -> R.string.status_available
        info.status == Status.LIMITED -> R.string.status_limited
        info.status == Status.LOGGED_OUT -> R.string.status_logged_out
        else -> R.string.status_unknown
    }
    val color = when {
        resetPassed -> MaterialTheme.colorScheme.secondaryContainer
        info.status == Status.LIMITED -> MaterialTheme.colorScheme.errorContainer
        info.status == Status.AVAILABLE -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val detail = when {
        info.status == Status.LIMITED && info.resetAt > 0 -> stringResource(
            R.string.detail_reset,
            DateFormat.format("dd/MM HH:mm", Date(info.resetAt)).toString(),
        )
        info.limitedModels.isNotEmpty() ->
            stringResource(R.string.detail_model, info.limitedModels)
        info.status == Status.AVAILABLE && info.percent >= 0 ->
            stringResource(R.string.detail_used, info.percent)
        else -> null
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            stringResource(label),
            Modifier
                .padding(start = 4.dp)
                .background(color, RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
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

/** Foto profil bila ada, selain itu inisial nama akun. */
@Composable
fun Avatar(
    name: String,
    description: String?,
    photo: ImageBitmap?,
    onClick: (() -> Unit)? = null,
) {
    var modifier = Modifier
        .size(40.dp)
        .clip(CircleShape)
        .background(MaterialTheme.colorScheme.primary)
    if (onClick != null) modifier = modifier.clickable(onClick = onClick)
    if (description != null) modifier = modifier.semantics { contentDescription = description }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (photo != null) {
            Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text(
                name.trim().take(1).uppercase(),
                color = MaterialTheme.colorScheme.onPrimary,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}
