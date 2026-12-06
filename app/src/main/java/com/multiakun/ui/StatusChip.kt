package com.multiakun.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.multiakun.AccountInfo
import com.multiakun.R
import com.multiakun.Status
import java.util.Date

/**
 * Warna penanda akun. Tetap untuk id yang sama, dipakai di avatar, app bar, dan daftar supaya
 * akun yang sedang dipakai mudah dikenali.
 */
fun accountColor(id: String): Color {
    val hue = ((id.hashCode() * -1640531535) ushr 8) % 360
    return Color.hsv(hue.toFloat(), 0.55f, 0.6f)
}

/** Status limit akun sebagai pil kecil. Teks selalu ikut, jadi tidak bergantung pada warna. */
@Composable
fun StatusChip(info: AccountInfo, modifier: Modifier = Modifier) {
    val resetPassed = info.status == Status.LIMITED &&
        info.resetAt > 0 && System.currentTimeMillis() > info.resetAt
    val label = when {
        resetPassed -> R.string.status_recheck
        info.status == Status.AVAILABLE -> R.string.status_available
        info.status == Status.LIMITED -> R.string.status_limited
        info.status == Status.LOGGED_OUT -> R.string.status_logged_out
        else -> R.string.status_unknown
    }
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when {
        resetPassed -> scheme.secondaryContainer to scheme.onSecondaryContainer
        info.status == Status.LIMITED -> scheme.errorContainer to scheme.onErrorContainer
        info.status == Status.AVAILABLE -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        else -> scheme.surfaceVariant to scheme.onSurfaceVariant
    }
    Surface(modifier, shape = RoundedCornerShape(8.dp), color = container, contentColor = content) {
        Text(
            stringResource(label),
            Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

/** Rincian kecil di bawah nama akun: jam reset, model yang limit, atau persentase terpakai. */
@Composable
fun accountDetail(info: AccountInfo): String? = when {
    info.status == Status.LIMITED && info.resetAt > 0 -> stringResource(
        R.string.detail_reset,
        DateFormat.format("dd/MM HH:mm", Date(info.resetAt)).toString(),
    )
    info.limitedModels.isNotEmpty() -> stringResource(R.string.detail_model, info.limitedModels)
    info.status == Status.AVAILABLE && info.percent >= 0 ->
        stringResource(R.string.detail_used, info.percent)
    else -> null
}
