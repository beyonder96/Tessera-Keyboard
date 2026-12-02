package com.example.ui.lumina

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.example.ui.lumina.LuminaTokens.ObsidianDeep
import com.example.ui.lumina.LuminaTokens.ObsidianVoid

/**
 * Fundo atmosférico escuro suave com iluminação estática de zero consumo em repouso.
 */
@Composable
fun LuminaAtmosphere(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .drawWithCache {
                val width = size.width
                val height = size.height

                val orb1Center = Offset(x = width * 0.85f, y = height * 0.12f)
                val orb1Radius = width * 0.65f
                val orb1Brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFFFFF).copy(alpha = 0.032f),
                        Color(0xFFFFFFFF).copy(alpha = 0.008f),
                        Color.Transparent
                    ),
                    center = orb1Center,
                    radius = orb1Radius
                )

                val orb2Center = Offset(x = width * 0.12f, y = height * 0.48f)
                val orb2Radius = width * 0.55f
                val orb2Brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF38BDF8).copy(alpha = 0.024f),
                        Color(0xFF38BDF8).copy(alpha = 0.004f),
                        Color.Transparent
                    ),
                    center = orb2Center,
                    radius = orb2Radius
                )

                val baseGradient = Brush.verticalGradient(
                    colors = listOf(
                        ObsidianDeep.copy(alpha = 0.78f),
                        ObsidianVoid.copy(alpha = 0.96f),
                        ObsidianVoid
                    )
                )

                onDrawBehind {
                    drawRect(baseGradient)
                    drawCircle(brush = orb1Brush, center = orb1Center, radius = orb1Radius)
                    drawCircle(brush = orb2Brush, center = orb2Center, radius = orb2Radius)
                }
            }
    ) {
        content()
    }
}
