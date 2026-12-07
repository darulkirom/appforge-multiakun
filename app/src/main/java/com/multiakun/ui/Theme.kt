package com.multiakun.ui

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.multiakun.AccountStore
import com.multiakun.Palette
import com.multiakun.R
import com.multiakun.ThemeSettings

/** Warna dinamis (Material You) hanya ada di Android 12 ke atas. */
val dynamicSupported: Boolean get() = Build.VERSION.SDK_INT >= 31

/**
 * Pengaturan tampilan yang sedang berlaku. Dimuat dari penyimpanan saat pertama dibaca, lalu
 * perubahan langsung menyusun ulang seluruh UI.
 */
object ThemeState {
    private var holder: MutableState<ThemeSettings>? = null

    fun state(context: Context): MutableState<ThemeSettings> =
        holder ?: mutableStateOf(AccountStore(context.applicationContext).themeSettings)
            .also { holder = it }

    fun update(context: Context, value: ThemeSettings) {
        AccountStore(context.applicationContext).themeSettings = value
        state(context).value = value
    }
}

/** Material 3 Expressive: skema gerak expressive, bentuk bersudut besar, tipografi lebih tebal. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings by ThemeState.state(context)
    val dark = isSystemInDarkTheme()
    val base = when {
        settings.dynamic && dynamicSupported ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> paletteScheme(settings.palette.hue, dark)
    }
    val colors = if (dark && settings.amoled) base.toAmoled() else base
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        shapes = ExpressiveShapes,
        typography = expressiveTypography(),
        content = content,
    )
}

private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/** Judul dan label dibuat lebih tebal supaya hierarki lebih tegas, ciri tipografi expressive. */
private fun expressiveTypography(): Typography {
    val base = Typography()
    return base.copy(
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

private fun c(h: Float, s: Float, l: Float): Color =
    Color.hsl(((h % 360f) + 360f) % 360f, s, l)

/** Warna contoh untuk pilihan palet. */
fun Palette.swatch(): Color = c(hue, .60f, .50f)

fun Palette.labelRes(): Int = when (this) {
    Palette.VIOLET -> R.string.palette_violet
    Palette.BLUE -> R.string.palette_blue
    Palette.TEAL -> R.string.palette_teal
    Palette.GREEN -> R.string.palette_green
    Palette.ORANGE -> R.string.palette_orange
    Palette.ROSE -> R.string.palette_rose
}

/**
 * Skema warna dari satu hue. Ini pendekatan sederhana berbasis HSL, bukan algoritma tonal
 * Material (HCT), jadi warnanya mirip tetapi tidak identik dengan hasil Material Theme Builder.
 */
private fun paletteScheme(h: Float, dark: Boolean): ColorScheme {
    val t = h + 60f
    return if (dark) {
        darkColorScheme(
            primary = c(h, .80f, .80f),
            onPrimary = c(h, .60f, .20f),
            primaryContainer = c(h, .45f, .30f),
            onPrimaryContainer = c(h, .85f, .90f),
            secondary = c(h, .30f, .78f),
            onSecondary = c(h, .30f, .20f),
            secondaryContainer = c(h, .22f, .30f),
            onSecondaryContainer = c(h, .40f, .90f),
            tertiary = c(t, .55f, .80f),
            onTertiary = c(t, .50f, .20f),
            tertiaryContainer = c(t, .35f, .30f),
            onTertiaryContainer = c(t, .70f, .90f),
            background = c(h, .15f, .08f),
            onBackground = c(h, .15f, .90f),
            surface = c(h, .15f, .08f),
            onSurface = c(h, .15f, .90f),
            surfaceVariant = c(h, .12f, .26f),
            onSurfaceVariant = c(h, .15f, .80f),
            outline = c(h, .10f, .60f),
            outlineVariant = c(h, .12f, .30f),
            surfaceDim = c(h, .15f, .06f),
            surfaceBright = c(h, .12f, .24f),
            surfaceContainerLowest = c(h, .15f, .05f),
            surfaceContainerLow = c(h, .15f, .10f),
            surfaceContainer = c(h, .15f, .12f),
            surfaceContainerHigh = c(h, .14f, .16f),
            surfaceContainerHighest = c(h, .13f, .20f),
            inverseSurface = c(h, .15f, .90f),
            inverseOnSurface = c(h, .15f, .20f),
            inversePrimary = c(h, .55f, .40f),
        )
    } else {
        lightColorScheme(
            primary = c(h, .55f, .40f),
            onPrimary = Color.White,
            primaryContainer = c(h, .80f, .90f),
            onPrimaryContainer = c(h, .60f, .15f),
            secondary = c(h, .25f, .40f),
            onSecondary = Color.White,
            secondaryContainer = c(h, .35f, .88f),
            onSecondaryContainer = c(h, .40f, .15f),
            tertiary = c(t, .45f, .40f),
            onTertiary = Color.White,
            tertiaryContainer = c(t, .60f, .90f),
            onTertiaryContainer = c(t, .60f, .15f),
            background = c(h, .25f, .98f),
            onBackground = c(h, .15f, .10f),
            surface = c(h, .25f, .98f),
            onSurface = c(h, .15f, .10f),
            surfaceVariant = c(h, .25f, .90f),
            onSurfaceVariant = c(h, .12f, .30f),
            outline = c(h, .10f, .50f),
            outlineVariant = c(h, .15f, .80f),
            surfaceDim = c(h, .15f, .87f),
            surfaceBright = c(h, .25f, .98f),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = c(h, .25f, .96f),
            surfaceContainer = c(h, .22f, .94f),
            surfaceContainerHigh = c(h, .20f, .92f),
            surfaceContainerHighest = c(h, .18f, .90f),
            inverseSurface = c(h, .15f, .20f),
            inverseOnSurface = c(h, .20f, .95f),
            inversePrimary = c(h, .80f, .80f),
        )
    }
}

/** Permukaan hitam murni; wadah bertingkat dibuat sedikit lebih terang agar tetap terlihat. */
private fun ColorScheme.toAmoled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0B0B0B),
    surfaceContainer = Color(0xFF111111),
    surfaceContainerHigh = Color(0xFF181818),
    surfaceContainerHighest = Color(0xFF202020),
)
