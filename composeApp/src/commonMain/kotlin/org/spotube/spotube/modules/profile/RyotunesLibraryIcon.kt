package org.spotube.spotube.modules.profile

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

internal val RyotunesLibraryIcon by lazy {
    ImageVector.Builder("RyotunesLibrary", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
            moveTo(4.5f, 4f); lineTo(4.5f, 20f)
            moveTo(10f, 4f); lineTo(10f, 20f)
            moveTo(15f, 5f); lineTo(20f, 19.5f)
        }
    }.build()
}
