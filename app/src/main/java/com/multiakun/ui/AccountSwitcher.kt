@file:OptIn(ExperimentalMaterial3Api::class)

package com.multiakun.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multiakun.Account
import com.multiakun.AccountInfo
import com.multiakun.R

/** Lembar untuk berpindah akun dari mana saja, dengan status limit tiap akun. */
@Composable
fun AccountSwitcher(
    accounts: List<Account>,
    activeId: String,
    info: (String) -> AccountInfo,
    onSelect: (Account) -> Unit,
    onAdd: () -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(
                stringResource(R.string.ux_switcher_title),
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            accounts.forEach { account ->
                val state = info(account.id)
                val detail = accountDetail(state)
                ListItem(
                    modifier = Modifier.clickable { onSelect(account) },
                    leadingContent = {
                        Avatar(
                            account.name,
                            null,
                            state.photo,
                            color = accountColor(account.id),
                        )
                    },
                    headlineContent = {
                        Text(account.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    supportingContent = if (detail != null) {
                        { Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    } else {
                        null
                    },
                    trailingContent = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StatusChip(state)
                            if (account.id == activeId) {
                                Icon(Icons.Default.Check, stringResource(R.string.ux_selected))
                            }
                        }
                    },
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(onClick = onAdd) { Text(stringResource(R.string.add_account)) }
                TextButton(onClick = onManage) { Text(stringResource(R.string.ux_switcher_manage)) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
