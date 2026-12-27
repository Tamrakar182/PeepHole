package np.com.manjultamrakar.peephole.desktop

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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import np.com.manjultamrakar.peephole.engine.model.EntryKind
import np.com.manjultamrakar.peephole.engine.model.HttpEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkEntry
import np.com.manjultamrakar.peephole.engine.model.WsEntry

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
val Mono = FontFamily.Monospace

@Composable
fun PeepholeTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (darkTheme) {
        darkColorScheme(
            primary = Color(0xFFACC18A), onPrimary = Color(0xFF1D2611), background = Color(0xFF1E1F22), surface = Color(0xFF1E1F22),
            surfaceVariant = Color(0xFF2B2D30), surfaceContainer = Color(0xFF2B2D30), surfaceContainerHigh = Color(0xFF2B2D30), secondaryContainer = Color(0xFF3B4530),
            onSurface = Color(0xFFDFE1E5), onSurfaceVariant = Color(0xFF9DA0A8), outlineVariant = Color(0xFF3E4045), outline = Color(0xFF5A5D63),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF53692F), onPrimary = Color.White, background = Color.White, surface = Color.White,
            surfaceVariant = Color(0xFFF5F6F3), surfaceContainer = Color.White, surfaceContainerHigh = Color.White, secondaryContainer = Color(0xFFE2EAD5),
            onSurface = Color(0xFF1C1D1F), onSurfaceVariant = Color(0xFF63666E), outlineVariant = Color(0xFFE1E3DD), outline = Color(0xFFB9BDB2),
        )
    }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalSignals provides if (darkTheme) dark else light) {
            Surface(color = colors.surface, contentColor = colors.onSurface) {
                CompositionLocalProvider(LocalTextStyle provides TextStyle(fontSize = 13.sp, lineHeight = 18.sp, color = colors.onSurface), content = content)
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
