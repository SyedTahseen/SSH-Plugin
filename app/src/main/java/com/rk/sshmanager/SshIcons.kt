package com.rk.sshmanager

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object SshIcons {
    val Server: ImageVector by lazy {
        ImageVector.Builder(
                name = "SshServer",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
                    moveTo(3f, 4f)
                    lineTo(21f, 4f)
                    lineTo(21f, 10f)
                    lineTo(3f, 10f)
                    close()
                    moveTo(5.5f, 6f)
                    lineTo(7.5f, 6f)
                    lineTo(7.5f, 8f)
                    lineTo(5.5f, 8f)
                    close()
                    moveTo(3f, 14f)
                    lineTo(21f, 14f)
                    lineTo(21f, 20f)
                    lineTo(3f, 20f)
                    close()
                    moveTo(5.5f, 16f)
                    lineTo(7.5f, 16f)
                    lineTo(7.5f, 18f)
                    lineTo(5.5f, 18f)
                    close()
                }
            }
            .build()
    }
}
