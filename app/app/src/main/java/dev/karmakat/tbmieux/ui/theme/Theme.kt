package dev.karmakat.tbmieux.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

@Composable
fun TBMieuxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        // Couleurs dynamiques : Android 12+ (minSdk 31 : toujours vrai, test gardé par prudence).
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

/** Palette fixe façon TBM (spec 13, F5) : blanc, gris clair et bleu cyan ; équivalent sombre. Texte blanc sur cyan foncé (contraste 4,5). */
private val TbmLight = lightColorScheme(
    primary = Color(0xFF00749E), onPrimary = Color.White, primaryContainer = Color(0xFFD2EFFB), onPrimaryContainer = Color(0xFF00354A),
    secondary = Color(0xFF00749E), onSecondary = Color.White, secondaryContainer = Color(0xFFDDF1FA), onSecondaryContainer = Color(0xFF00354A),
    tertiary = Color(0xFF00749E), onTertiary = Color.White,
    background = Color(0xFFF2F5F7), onBackground = Color(0xFF191C1E), surface = Color.White, onSurface = Color(0xFF191C1E),
    surfaceVariant = Color(0xFFEBEFF2), onSurfaceVariant = Color(0xFF4A5258), surfaceTint = Color.White,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFF7F9FA),
    surfaceContainerHigh = Color(0xFFF2F5F7), surfaceContainerHighest = Color(0xFFEBEFF2),
    outline = Color(0xFF747C82), outlineVariant = Color(0xFFD5DBDF),
)

private val TbmDark = darkColorScheme(
    primary = Color(0xFF5BC8EF), onPrimary = Color(0xFF003547), primaryContainer = Color(0xFF004D68), onPrimaryContainer = Color(0xFFD2EFFB),
    secondary = Color(0xFF5BC8EF), onSecondary = Color(0xFF003547), secondaryContainer = Color(0xFF17404F), onSecondaryContainer = Color(0xFFD2EFFB),
    tertiary = Color(0xFF5BC8EF), onTertiary = Color(0xFF003547),
    background = Color(0xFF101315), onBackground = Color(0xFFE2E5E7), surface = Color(0xFF1B1F22), onSurface = Color(0xFFE2E5E7),
    surfaceVariant = Color(0xFF2A2F33), onSurfaceVariant = Color(0xFFBEC5CA), surfaceTint = Color(0xFF1B1F22),
    surfaceContainerLowest = Color(0xFF0C0F11), surfaceContainerLow = Color(0xFF1B1F22), surfaceContainer = Color(0xFF202427),
    surfaceContainerHigh = Color(0xFF272C2F), surfaceContainerHighest = Color(0xFF2F3438),
    outline = Color(0xFF8A9298), outlineVariant = Color(0xFF3E454A),
)

/** Thème de la carte, du volet et de la fiche : couleurs fixes, sans couleurs dynamiques (les widgets ne changent pas). */
@Composable
fun TbmMapTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) TbmDark else TbmLight, content = content)
}
