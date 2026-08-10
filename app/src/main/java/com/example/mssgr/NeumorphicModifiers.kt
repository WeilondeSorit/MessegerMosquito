package com.example.mssgr.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt

object NeumorphicShapes {
    val small = 8.dp
    val medium = 12.dp
    val large = 16.dp
}

@Composable
fun Modifier.neumorphic(
    cornerRadius: Dp = 12.dp,
    isPressed: Boolean = false,
    lightColor: Color = Color.Gray.copy(alpha = 0.8f),   // чуть ярче для лучшего контраста
    darkColor: Color = Color.Black.copy(alpha = 0.4f),    // чуть темнее для выразительности
    elevation: Dp = 8.dp,          // не используется напрямую, оставлен для совместимости
    shadowBlur: Dp = 8.dp
): Modifier = composed {
    this
        .clip(RoundedCornerShape(cornerRadius))
        .graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
        }
        .drawBehind {
            val cornerRadiusPx = with(density) { cornerRadius.toPx() }
            val diagonal = sqrt(size.width * size.width + size.height * size.height)
            // Радиус градиента делаем равным диагонали * 1.8 – тогда тени покрывают всю площадь
            // и плавно затухают к центру
            val gradientRadius = diagonal * 1.8f

            val shadowColor = if (isPressed) darkColor else lightColor
            val highlightColor = if (isPressed) lightColor else darkColor

            // Тёмная тень – из правого нижнего угла, но с небольшим смещением внутрь,
            // чтобы не обрезалась в углах (отступ 5% от размера)
            val offsetX = size.width * 0.05f
            val offsetY = size.height * 0.05f

            drawRoundRect(
                brush = Brush.radialGradient(
                    colors = listOf(shadowColor, Color.Transparent),
                    radius = gradientRadius,
                    center = Offset(size.width - offsetX, size.height - offsetY)
                ),
                blendMode = BlendMode.Darken,
                cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
            )

            // Светлая тень – из левого верхнего угла с аналогичным смещением
            drawRoundRect(
                brush = Brush.radialGradient(
                    colors = listOf(highlightColor, Color.Transparent),
                    radius = gradientRadius,
                    center = Offset(offsetX, offsetY)
                ),
                blendMode = BlendMode.Lighten,
                cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
            )
        }
}

@Composable
fun Modifier.neumorphicElevated(
    cornerRadius: Dp = 12.dp,
    lightColor: Color = Color.Gray.copy(alpha = 0.8f),
    darkColor: Color = Color.Black.copy(alpha = 0.4f),
    elevation: Dp = 8.dp,
    shadowBlur: Dp = 8.dp
): Modifier = neumorphic(
    cornerRadius = cornerRadius,
    isPressed = false,
    lightColor = lightColor,
    darkColor = darkColor,
    elevation = elevation,
    shadowBlur = shadowBlur
)

@Composable
fun Modifier.neumorphicPressed(
    cornerRadius: Dp = 12.dp,
    lightColor: Color = Color.Gray.copy(alpha = 0.8f),
    darkColor: Color = Color.Black.copy(alpha = 0.4f),
    elevation: Dp = 8.dp,
    shadowBlur: Dp = 8.dp
): Modifier = neumorphic(
    cornerRadius = cornerRadius,
    isPressed = true,
    lightColor = lightColor,
    darkColor = darkColor,
    elevation = elevation,
    shadowBlur = shadowBlur
)