package com.example.ui.lumina

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.lumina.LuminaTokens.LuminaCyanGlow
import com.example.ui.lumina.LuminaTokens.ObsidianDeepShadow
import com.example.ui.lumina.LuminaTokens.TextMutedSecondary
import com.example.ui.lumina.LuminaTokens.TextPureLight

/**
 * Apresentação interativa do ícone do Tessera com inclinação suave ao toque.
 */
@Composable
fun MonolithKeycapVisualizer(
    modifier: Modifier = Modifier,
    onKeycapClick: (() -> Unit)? = null
) {
    var rawDragX by remember { mutableFloatStateOf(0f) }
    var rawDragY by remember { mutableFloatStateOf(0f) }

    val rotX by animateFloatAsState(
        targetValue = (-rawDragY / 16f).coerceIn(-16f, 16f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "RotX"
    )

    val rotY by animateFloatAsState(
        targetValue = (rawDragX / 16f).coerceIn(-20f, 20f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "RotY"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .graphicsLayer {
                    rotationX = rotX
                    rotationY = rotY
                    cameraDistance = 14f * density
                }
                .shadow(
                    elevation = 16.dp,
                    shape = RoundedCornerShape(26.dp),
                    ambientColor = ObsidianDeepShadow,
                    spotColor = LuminaCyanGlow
                )
                .clip(RoundedCornerShape(26.dp))
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF232836),
                            Color(0xFF151822),
                            Color(0xFF0E1016)
                        ),
                        center = Offset(48f + rotY * 2f, 48f - rotX * 2f),
                        radius = 115f
                    )
                )
                .border(
                    1.dp,
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0x40FFFFFF),
                            Color(0x2238BDF8),
                            Color(0x10000000)
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(96f, 96f)
                    ),
                    RoundedCornerShape(26.dp)
                )
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDrag = { change, dragAmount ->
                            change.consume()
                            rawDragX += dragAmount.x
                            rawDragY += dragAmount.y
                        },
                        onDragEnd = {
                            rawDragX = 0f
                            rawDragY = 0f
                        },
                        onDragCancel = {
                            rawDragX = 0f
                            rawDragY = 0f
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_tessera_logo),
                contentDescription = "Tessera Keyboard",
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(18.dp))
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Tessera",
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.2).sp
            ),
            color = TextPureLight
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = "Leve, preciso e feito para o seu ritmo",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = TextMutedSecondary
        )
    }
}
