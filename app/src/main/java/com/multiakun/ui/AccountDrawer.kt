package com.multiakun.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multiakun.Account
import com.multiakun.R

@Composable
fun AccountDrawer(
    accounts: List<Account>,
    activeId: String,
    onSelect: (Account) -> Unit,
    onProfile: (Account) -> Unit,
    onEdit: (Account) -> Unit,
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
                NavigationDrawerItem(
                    icon = {
                        Avatar(
                            account.name,
                            stringResource(R.string.profile_of, account.name),
                        ) { onProfile(account) }
                    },
                    label = { Text(account.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    badge = {
                        Row {
                            IconButton(onClick = { onEdit(account) }) {
                                Icon(
                                    Icons.Default.Edit,
                                    stringResource(R.string.edit_account, account.name),
                                )
                            }
                            IconButton(onClick = { onDelete(account) }) {
                                Icon(
                                    Icons.Default.Delete,
                                    stringResource(R.string.delete_account, account.name),
                                )
                            }
                        }
                    },
                    selected = account.id == activeId,
                    onClick = { onSelect(account) },
                )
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

/** Lingkaran berisi inisial nama akun. */
@Composable
fun Avatar(name: String, description: String?, onClick: (() -> Unit)? = null) {
    var modifier = Modifier
        .size(40.dp)
        .clip(CircleShape)
        .background(MaterialTheme.colorScheme.primary)
    if (onClick != null) modifier = modifier.clickable(onClick = onClick)
    if (description != null) modifier = modifier.semantics { contentDescription = description }
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            name.trim().take(1).uppercase(),
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
