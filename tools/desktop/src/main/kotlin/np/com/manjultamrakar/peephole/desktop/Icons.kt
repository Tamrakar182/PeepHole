package np.com.manjultamrakar.peephole.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

object Icons {
    val Network = icon("M8 20V4 M4 8l4-4 4 4 M16 4v16 M12 16l4 4 4-4")
    val Database = icon("M4 6a8 3 0 1 0 16 0a8 3 0 1 0-16 0 M4 6v12c0 1.7 3.6 3 8 3s8-1.3 8-3V6 M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3")
    val Connect = icon("M9 3v5 M15 3v5 M6 8h12v3a6 6 0 0 1-12 0z M12 17v4")
    val Settings = icon("M4 7h9 M19 7h1 M13 7a3 3 0 1 0 6 0a3 3 0 1 0-6 0 M4 17h1 M11 17h9 M5 17a3 3 0 1 0 6 0a3 3 0 1 0-6 0")
    val Search = icon("M4 11a7 7 0 1 0 14 0a7 7 0 1 0-14 0 M16 16l4.5 4.5")
    val Refresh = icon("M20 12a8 8 0 1 1-2.3-5.7L20 8.5 M20 4v4.5h-4.5")
    val Pause = icon("M8 5v14 M16 5v14")
    val Play = icon("M7 5l12 7-12 7z")
    val Trash = icon("M4 7h16 M9 7V4h6v3 M6 7l1 13h10l1-13 M10 11v5 M14 11v5")
    val Export = icon("M12 4v11 M7.5 10.5L12 15l4.5-4.5 M4 19h16")
    val Close = icon("M6 6l12 12 M18 6L6 18")
    val Down = icon("M6 9.5l6 6 6-6")
    val Right = icon("M9.5 6l6 6-6 6")
    val Left = icon("M14.5 6l-6 6 6 6")
    val Up = icon("M6 14.5l6-6 6 6")
    val Table = icon("M4 5h16v14H4z M4 10h16 M10 10v9")
    val Device = icon("M7 3h10v18H7z M11 18h2")

    private fun icon(path: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()
}
