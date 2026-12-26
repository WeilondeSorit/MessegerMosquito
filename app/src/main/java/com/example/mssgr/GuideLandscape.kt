package com.example.mssgr

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import kotlin.random.Random

private data class Sky(val zenith: Color, val horizon: Color, val sun: Color, val x: Float)

private val skies = listOf(
    Sky(Color(0xFF082D32), Color(0xFF54C9A6), Color(0xFFFFF6CD), .7f),
    Sky(Color(0xFF2E2051), Color(0xFFFB9576), Color(0xFFFFDB93), .28f),
    Sky(Color(0xFF101940), Color(0xFF7778D3), Color(0xFFE1DDFF), .66f),
    Sky(Color(0xFF0D3043), Color(0xFF6AC6E6), Color(0xFFFFEBC0), .37f)
)

@Composable
internal fun GuideLandscape(scene: Int, static: Boolean) {
    val sky = skies[scene + 1]
    val drift = if (static) null else rememberInfiniteTransition(label = "Sky").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(11000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "Clouds"
    )
    val stars = remember(scene) {
        val random = Random(scene)
        List(72) { Offset(random.nextFloat(), random.nextFloat() * .34f) }
    }
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val w = size.width
        val h = size.height
        val sun = Offset(w * sky.x, h * .245f)
        val r = size.minDimension * .093f
        val background = Brush.verticalGradient(listOf(sky.zenith, sky.horizon, sky.zenith), endY = .8f * h)
        val halo = Brush.radialGradient(listOf(sky.sun.copy(alpha = .55f), Color.Transparent), sun, r * 3.6f)
        val shade = Brush.verticalGradient(0f to Color.Black.copy(alpha = .52f), .18f to Color.Transparent,
            .48f to Color.Transparent, 1f to Color(0xFF050F14))
        // Layered cut-paper ridges, with a different skyline for each question.
        val ridges = List(4) { layer ->
            val base = .34f + .062f * layer
            Path().apply {
                moveTo(0f, h)
                for (i in 0..60) {
                    val x = i / 60f
                    val phase = x * 8 + layer * 2.4f + scene
                    val y = base + .054f * sin(phase) + .016f * sin(phase * 2.7f)
                    lineTo(w * x, y * h)
                    if (layer == 1 && scene == 0) {
                        val roof = y - .02f - (i * 13 % 9) * .007f
                        lineTo(w * x, roof * h)
                        lineTo(w * (x + .016f), roof * h)
                    } else if (layer == 2 && scene != 1) {
                        lineTo(w * (x + .009f), (y - .018f - (i * 7 % 11) * .003f) * h)
                        lineTo(w * (x + .018f), y * h)
                    }
                }
                lineTo(w, h)
                close()
            }
        }
        // Only the sun and clouds move. Read animation state during drawing so
        // the paths and shaders survive every frame at this size.
        onDrawBehind {
            val travel = drift?.value ?: .5f
            drawRect(background)
            translate(top = h * .012f * travel) {
                drawCircle(halo, r * 3.6f, sun)
                drawCircle(sky.sun, r, sun)
            }
            stars.forEachIndexed { i, point ->
                drawCircle(Color.White.copy(alpha = .55f - point.y), (if (i % 5 == 0) 1.25f else .7f).dp.toPx(),
                    Offset(point.x * w, point.y * h))
            }
            repeat(8) { i ->
                val x = ((i * .37f) % 1f - .22f + travel * .17f) * w
                val y = (.19f + (i * .057f) % .15f) * h
                drawOval(sky.sun.copy(alpha = .18f), Offset(x, y), Size(w * (.21f + .03f * i), h * .008f))
            }
            ridges.forEachIndexed { layer, ridge ->
                drawPath(ridge, sky.zenith.copy(alpha = .34f + layer * .18f))
            }
            drawRect(shade)
        }
    })
}
