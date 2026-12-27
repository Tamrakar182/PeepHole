package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.DefaultContextMenuRepresentation
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalContextMenuRepresentation
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import np.com.manjultamrakar.peephole.desktop.resources.Res
import np.com.manjultamrakar.peephole.desktop.resources.google_sans_flex
import np.com.manjultamrakar.peephole.engine.model.EntryKind
import np.com.manjultamrakar.peephole.engine.model.HttpEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkEntry
import np.com.manjultamrakar.peephole.engine.model.WsEntry
import org.jetbrains.compose.resources.Font

class SignalColors(
    val success: Color, val redirect: Color, val clientError: Color, val serverError: Color, val graphql: Color, val webSocket: Color,
    val name: Color, val string: Color, val number: Color, val keyword: Color,
)

private val light = SignalColors(
    Color(0xFF2E7D32), Color(0xFF1565C0), Color(0xFFB84300), Color(0xFFC62828), Color(0xFFB0238A), Color(0xFF00796B),
    Color(0xFF7A2E8E), Color(0xFF2B6B2F), Color(0xFF1750EB), Color(0xFF0033B3),
)
private val dark = SignalColors(
    Color(0xFF6FBF73), Color(0xFF64B5F6), Color(0xFFFFB74D), Color(0xFFEF6C6C), Color(0xFFE57CC4), Color(0xFF4DB6AC),
    Color(0xFFC79BD6), Color(0xFF8CC08F), Color(0xFF6FB3E8), Color(0xFFCF8E6D),
)

val LocalSignals = staticCompositionLocalOf { light }
val LocalTitleFont = staticCompositionLocalOf<FontFamily> { FontFamily.Default }
val Mono = FontFamily.Monospace

@OptIn(ExperimentalTextApi::class)
@Composable
private fun googleSansFlex(roundness: Float) = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
        Font(
            Res.font.google_sans_flex, it,
            variationSettings = FontVariation.Settings(FontVariation.weight(it.weight), FontVariation.Setting("ROND", roundness)),
        )
    },
)

private val darkColors = darkColorScheme(
    primary = Color(0xFFB2C98C), onPrimary = Color(0xFF1D2611), background = Color(0xFF141611), surface = Color(0xFF141611),
    surfaceVariant = Color(0xFF20231B), surfaceContainer = Color(0xFF1B1E17), surfaceContainerHigh = Color(0xFF262A20), surfaceContainerHighest = Color(0xFF30352A),
    inverseSurface = Color(0xFFE3E5DC), inverseOnSurface = Color(0xFF1B1D17),
    secondaryContainer = Color(0xFF38442A), onSecondaryContainer = Color(0xFFDCEBC2),
    onSurface = Color(0xFFE3E5DC), onSurfaceVariant = Color(0xFFA2A698), outlineVariant = Color(0xFF2E3227), outline = Color(0xFF5C6152),
)

private val lightColors = lightColorScheme(
    primary = Color(0xFF4F662B), onPrimary = Color.White, background = Color(0xFFFDFDFA), surface = Color(0xFFFDFDFA),
    surfaceVariant = Color(0xFFF1F3EA), surfaceContainer = Color(0xFFF1F3EA), surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE4E8D9),
    inverseSurface = Color(0xFF2C2F26), inverseOnSurface = Color(0xFFF1F3EA),
    secondaryContainer = Color(0xFFDCE8C6), onSecondaryContainer = Color(0xFF29370F),
    onSurface = Color(0xFF1B1D17), onSurfaceVariant = Color(0xFF5E6355), outlineVariant = Color(0xFFE0E3D6), outline = Color(0xFFB4B9A6),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PeepholeTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (darkTheme) darkColors else lightColors
    val text = googleSansFlex(roundness = 0f)
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(
            LocalSignals provides if (darkTheme) dark else light,
            LocalTitleFont provides googleSansFlex(roundness = 100f),
            LocalScrollbarStyle provides defaultScrollbarStyle().copy(
                unhoverColor = colors.onSurface.copy(alpha = 0.18f), hoverColor = colors.onSurface.copy(alpha = 0.45f),
            ),
            LocalContextMenuRepresentation provides DefaultContextMenuRepresentation(
                colors.surfaceContainerHigh, colors.onSurface, colors.onSurface.copy(alpha = 0.08f),
            ),
        ) {
            Surface(color = colors.surface, contentColor = colors.onSurface) {
                val style = TextStyle(fontFamily = text, fontSize = 13.sp, lineHeight = 18.sp, color = colors.onSurface, fontFeatureSettings = "tnum")
                CompositionLocalProvider(LocalTextStyle provides style, content = content)
            }
        }
    }
}

fun SignalColors.type(e: NetworkEntry): Color? = when (e.kind) {
    EntryKind.GRAPHQL -> graphql
    EntryKind.WEBSOCKET -> webSocket
    EntryKind.REST -> null
}

fun SignalColors.status(e: NetworkEntry): Color? = when (e) {
    is HttpEntry -> if (e.failure != null) serverError else when (e.response?.code) {
        in 200..299 -> success
        in 300..399 -> redirect
        in 400..499 -> clientError
        in 500..599 -> serverError
        else -> null
    }
    is WsEntry -> when {
        e.failure != null -> serverError
        e.isActive && e.open != null -> success
        else -> null
    }
}
