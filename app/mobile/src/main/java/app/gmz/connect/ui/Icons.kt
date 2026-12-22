// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The app's own icons, drawn with the round strokes of the logo. */
object Icons {
    private fun icon(name: String, lines: String = "", fill: String = "", mirrored: Boolean = false): Lazy<ImageVector> = lazy {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirrored).apply {
            if (lines.isNotEmpty()) {
                addPath(
                    addPathNodes(lines), stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
            if (fill.isNotEmpty()) addPath(addPathNodes(fill), fill = SolidColor(Color.Black))
        }.build()
    }

    private fun circle(x: Double, y: Double, r: Double) = "M${x - r},${y}a$r,$r 0,1 1,${2 * r} 0a$r,$r 0,1 1,${-2 * r} 0z"

    val Gauge by icon("gauge", "M5.4,18.6A9.2,9.2 0,1 1,18.6 18.6M12,12.2L15.8 8.4", circle(12.0, 12.2, 1.9))
    val Body by icon("body", circle(12.0, 6.6, 3.4) + "M5.6,20.6V18a5,5 0,0 1,5 -5h2.8a5,5 0,0 1,5 5v2.6")
    val Timer by icon("timer", circle(12.0, 13.6, 7.6) + "M12,13.6V9.4M9.6,2.6h4.8M18.2,6.9L19.6 5.5")
    val Device by icon(
        "device",
        "M7.4,2.6h9.2a2.4,2.4 0,0 1,2.4 2.4v14a2.4,2.4 0,0 1,-2.4 2.4H7.4a2.4,2.4 0,0 1,-2.4 -2.4V5a2.4,2.4 0,0 1,2.4 -2.4zM8.8,12a3.4,3.4 0,1 1,6.4 0M9.4,16.8h5.2",
    )
    val Sliders by icon("sliders", "M3.6,7.2h7.8M16.6,7.2h3.8M3.6,16.8h3.8M12.6,16.8h7.8" + circle(14.0, 7.2, 2.4) + circle(10.0, 16.8, 2.4))
    val Bluetooth by icon("bluetooth", "M7,7.6L17 16.4L12 20.8V3.2L17 7.6L7 16.4")
    val Wifi by icon("wifi", "M2.9,9.4a13.2,13.2 0,0 1,18.2 0M6.2,13a8.4,8.4 0,0 1,11.6 0M9.4,16.4a3.8,3.8 0,0 1,5.2 0", circle(12.0, 19.6, 1.3))
    val Card by icon("card", "M6.4,21h11.2a2.2,2.2 0,0 0,2.2 -2.2V8.6L14 2.8H6.4A2.2,2.2 0,0 0,4.2 5v13.8A2.2,2.2 0,0 0,6.4 21zM8.6,6.8v3.4M12,6.8v3.4")
    val File by icon("file", "M6.4,2.8h7.4l5.6 5.6v10.6a2.2,2.2 0,0 1,-2.2 2.2H6.4a2.2,2.2 0,0 1,-2.2 -2.2V5a2.2,2.2 0,0 1,2.2 -2.2zM13.6,3v5.6h5.6M8.2,13h7.4M8.2,16.8h4.6")
    val Share by icon("share", circle(17.6, 5.6, 2.6) + circle(6.4, 12.0, 2.6) + circle(17.6, 18.4, 2.6) + "M8.7,10.7L15.3 6.9M8.7,13.3L15.3 17.1")
    val Trash by icon(
        "trash",
        "M4.4,6.4h15.2M9.4,6.2V4.8a1.8,1.8 0,0 1,1.8 -1.8h1.6a1.8,1.8 0,0 1,1.8 1.8v1.4M6.4,6.8l0.8,12.1a2.2,2.2 0,0 0,2.2 2.1h5.2a2.2,2.2 0,0 0,2.2 -2.1l0.8,-12.1M10.2,10.8v6M13.8,10.8v6",
    )
    val Chevron by icon("chevron", "M9.4,5.6L15.8 12L9.4 18.4", mirrored = true)
    val Back by icon("back", "M19.4,12H4.8M11.2,5.4L4.6 12L11.2 18.6", mirrored = true)
    val Close by icon("close", "M6,6L18 18M18,6L6 18")
    val Check by icon("check", "M4.8,12.8L9.8 17.8L19.4 6.8")
    val Play by icon("play", fill = "M7.6,5.3v13.4a1,1 0,0 0,1.5 0.86l11,-6.7a1,1 0,0 0,0 -1.72l-11,-6.7A1,1 0,0 0,7.6 5.3z")
    val Stop by icon("stop", fill = "M8.4,6.2h7.2a2.2,2.2 0,0 1,2.2 2.2v7.2a2.2,2.2 0,0 1,-2.2 2.2H8.4a2.2,2.2 0,0 1,-2.2 -2.2V8.4a2.2,2.2 0,0 1,2.2 -2.2z")
    val Record by icon("record", circle(12.0, 12.0, 8.6), circle(12.0, 12.0, 4.4))
    val Reset by icon("reset", "M4.3,12.4a7.7,7.7 0,1 0,2.3 -5.9L4.2 8.7M4.2,4.2v4.5h4.5")
    val Download by icon("download", "M12,3.6v11.6M7,10.4l5,5l5,-5M4.6,20.2h14.8")
    val Chip by icon(
        "chip",
        "M9,6.4h6a2.6,2.6 0,0 1,2.6 2.6v6a2.6,2.6 0,0 1,-2.6 2.6H9a2.6,2.6 0,0 1,-2.6 -2.6V9a2.6,2.6 0,0 1,2.6 -2.6zM9.6,3v3.2M14.4,3v3.2M9.6,17.8v3.2M14.4,17.8v3.2M3,9.6h3.2M3,14.4h3.2M17.8,9.6h3.2M17.8,14.4h3.2",
    )
    val Power by icon("power", "M12,3v8.4M6.7,6.8a7.9,7.9 0,1 0,10.6 0")
    val Search by icon("search", circle(10.6, 10.6, 6.8) + "M15.6,15.6L20.6 20.6")
    val Info by icon("info", circle(12.0, 12.0, 9.0) + "M12,11.2v5", circle(12.0, 7.8, 1.2))
    val Warning by icon("warning", "M10.7,4.1L2.9 18a1.5,1.5 0,0 0,1.3 2.2h15.6a1.5,1.5 0,0 0,1.3 -2.2L13.3 4.1a1.5,1.5 0,0 0,-2.6 0zM12,9.4v4.4", circle(12.0, 16.9, 1.2))
    val Globe by icon("globe", circle(12.0, 12.0, 9.0) + "M3.2,12h17.6M12,3c2.5,2.6 3.8,5.6 3.8,9s-1.3,6.4 -3.8,9c-2.5,-2.6 -3.8,-5.6 -3.8,-9s1.3,-6.4 3.8,-9z")
    val Tube by icon("tube", "M7.6,8h8.8a4,4 0,0 1,0 8H7.6a4,4 0,0 1,0 -8zM3.6,12H1.6M22.4,12h-2M8,12h8")
    val Balance by icon("balance", "M12,3.4v17M7.6,20.6h8.8M4.8,6.6h14.4M4.8,6.8L2 13.2a3,3 0,0 0,5.6 0zM19.2,6.8L16.4 13.2a3,3 0,0 0,5.6 0z")
    val Chart by icon("chart", "M4,3.8v13.8a2.4,2.4 0,0 0,2.4 2.4H20.2M7.8,14.4l3.4,-4.4l3.2,3l4.8,-6.6")
    val Bell by icon("bell", "M6,10.2a6,6 0,0 1,12 0c0,4.8 2,6.4 2,6.4H4s2,-1.6 2,-6.4zM10,20.2a2.4,2.4 0,0 0,4 0")
    val Sound by icon("sound", "M11,4.8L6.8 8.6H3.4v6.8h3.4L11 19.2zM14.8,9.2a4,4 0,0 1,0 5.6M17.6,6.4a8,8 0,0 1,0 11.2")
    val Mute by icon("mute", "M11,4.8L6.8 8.6H3.4v6.8h3.4L11 19.2zM15.8,9.6l4.8,4.8M20.6,9.6l-4.8,4.8")
    val Sun by icon("sun", circle(12.0, 12.0, 4.2) + "M12,2.4v2M12,19.6v2M2.4,12h2M19.6,12h2M5.2,5.2l1.4,1.4M17.4,17.4l1.4,1.4M5.2,18.8l1.4,-1.4M17.4,6.6l1.4,-1.4")
    val Battery by icon("battery", "M5.2,7.4h10.6a2.4,2.4 0,0 1,2.4 2.4v4.4a2.4,2.4 0,0 1,-2.4 2.4H5.2a2.4,2.4 0,0 1,-2.4 -2.4V9.8a2.4,2.4 0,0 1,2.4 -2.4zM21.4,10.6v2.8")
    val Bolt by icon("bolt", fill = "M13.2,2.4L5.2 13.4a0.6,0.6 0,0 0,0.5 1h4.6l-0.9,6.6a0.4,0.4 0,0 0,0.7 0.3L18.4 10.4a0.6,0.6 0,0 0,-0.5 -1h-4.5l0.6,-6.7a0.4,0.4 0,0 0,-0.8 -0.3z")
    val Clock by icon("clock", circle(12.0, 12.0, 9.0) + "M12,6.8v5.4l3.4,2")
    val Lock by icon("lock", "M6.6,11h10.8a2,2 0,0 1,2 2v5.6a2,2 0,0 1,-2 2H6.6a2,2 0,0 1,-2 -2V13a2,2 0,0 1,2 -2zM8,10.8V7.6a4,4 0,0 1,8 0v3.2")
    val Open by icon("open", "M13.6,4.4h6v6M19.2,4.8L11.2 12.8M17.4,14v3.8a2.2,2.2 0,0 1,-2.2 2.2H6.2a2.2,2.2 0,0 1,-2.2 -2.2V8.8a2.2,2.2 0,0 1,2.2 -2.2h3.8")
    val Edit by icon("edit", "M4.4,19.6l1,-4.2L16 4.8a2.3,2.3 0,0 1,3.2 3.2L8.6 18.6zM13.8,7l3.2,3.2")
    val Phone by icon("phone", "M8.2,2.6h7.6a2.4,2.4 0,0 1,2.4 2.4v14a2.4,2.4 0,0 1,-2.4 2.4H8.2a2.4,2.4 0,0 1,-2.4 -2.4V5a2.4,2.4 0,0 1,2.4 -2.4zM10.8,18.2h2.4")
    val Shield by icon("shield", "M12,2.8l7.2,2.8v5.8c0,4.6 -3,8 -7.2,9.8c-4.2,-1.8 -7.2,-5.2 -7.2,-9.8V5.6zM8.8,11.8l2.4,2.4l4,-4.2")
    val Plus by icon("plus", "M12,5v14M5,12h14")
    val Minus by icon("minus", "M5,12h14")
}
