package com.folio.files.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.folio.files.data.AppThemeStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure Jetpack Compose Canvas vector seasonal icons & decorative motifs for:
 * - Christmas (Santa Hat, Pine Tree with Star & Baubles, Holly, Snowflakes)
 * - Spring (Sakura 5-Petal Blossom, Sprout Leaf, Drifting Petals)
 * - Summer (Radiant Sun, Layered Ocean Waves, Sea Sparkles)
 * - Autumn (Maple Leaf, Ginkgo Fan Leaf, Warm Dots)
 * - Winter (6-Point Crystal Snowflake, Cute Snowman with Red Scarf, Ice Stars)
 *
 * Zero image asset overhead, crisp at any screen DPI & 120Hz OLED.
 */

@Composable
fun ThemeStyleBadgeIcon(
    style: AppThemeStyle,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    if (style == AppThemeStyle.DEFAULT) return
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        when (style) {
            AppThemeStyle.CHRISTMAS -> drawChristmasTree(Offset(w * 0.5f, h * 0.54f), minOf(w, h) * 0.48f)
            AppThemeStyle.SPRING -> drawSakuraBlossom(Offset(w * 0.5f, h * 0.5f), minOf(w, h) * 0.44f)
            AppThemeStyle.SUMMER -> drawSummerSunAndWave(Offset(w * 0.5f, h * 0.5f), minOf(w, h) * 0.46f)
            AppThemeStyle.AUTUMN -> drawMapleLeaf(Offset(w * 0.5f, h * 0.52f), minOf(w, h) * 0.46f)
            AppThemeStyle.WINTER -> drawCrystalSnowflake(Offset(w * 0.5f, h * 0.5f), minOf(w, h) * 0.44f, Color(0xFF38BDF8))
            AppThemeStyle.DEFAULT -> Unit
        }
    }
}

/**
 * Playful mini seasonal ornament perched at the top-right corner of the Folio brand icon
 * (Santa Hat in Christmas, Sakura in Spring, Sun in Summer, Maple Leaf in Autumn, Snowflake in Winter).
 */
@Composable
fun BrandLogoSeasonalHat(
    style: AppThemeStyle,
    modifier: Modifier = Modifier
) {
    if (style == AppThemeStyle.DEFAULT) return
    Canvas(modifier = modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        when (style) {
            AppThemeStyle.CHRISTMAS -> drawSantaHat(Offset(w * 0.48f, h * 0.56f), minOf(w, h) * 0.48f)
            AppThemeStyle.SPRING -> drawSakuraBlossom(Offset(w * 0.54f, h * 0.46f), minOf(w, h) * 0.40f)
            AppThemeStyle.SUMMER -> drawMiniSun(Offset(w * 0.54f, h * 0.46f), minOf(w, h) * 0.36f)
            AppThemeStyle.AUTUMN -> rotate(18f, Offset(w * 0.5f, h * 0.5f)) {
                drawMapleLeaf(Offset(w * 0.52f, h * 0.5f), minOf(w, h) * 0.42f)
            }
            AppThemeStyle.WINTER -> drawCrystalSnowflake(Offset(w * 0.54f, h * 0.46f), minOf(w, h) * 0.38f, Color(0xFF7DD3FC))
            AppThemeStyle.DEFAULT -> Unit
        }
    }
}

/**
 * Tasteful decorative cluster displayed on the right side of the Sidebar Folio header.
 */
@Composable
fun SidebarHeaderSeasonalArt(
    style: AppThemeStyle,
    modifier: Modifier = Modifier
) {
    if (style == AppThemeStyle.DEFAULT) return
    Canvas(modifier = modifier.size(width = 76.dp, height = 42.dp)) {
        val w = size.width
        val h = size.height
        when (style) {
            AppThemeStyle.CHRISTMAS -> {
                drawCrystalSnowflake(Offset(w * 0.16f, h * 0.28f), 5.5.dp.toPx(), Color(0xFF93C5FD).copy(alpha = 0.72f))
                drawChristmasTree(Offset(w * 0.52f, h * 0.55f), 17.dp.toPx())
                drawGiftBox(Offset(w * 0.84f, h * 0.72f), 11.dp.toPx())
                drawCircle(Color(0xFFFACC15).copy(alpha = 0.75f), 1.8.dp.toPx(), Offset(w * 0.84f, h * 0.24f))
            }
            AppThemeStyle.SPRING -> {
                drawDriftingPetal(Offset(w * 0.18f, h * 0.34f), 4.5.dp.toPx(), -22f, Color(0xFFF9A8D4))
                drawSakuraBlossom(Offset(w * 0.54f, h * 0.54f), 13.dp.toPx())
                drawSproutLeaf(Offset(w * 0.84f, h * 0.64f), 9.dp.toPx())
                drawDriftingPetal(Offset(w * 0.82f, h * 0.24f), 3.6.dp.toPx(), 30f, Color(0xFFF472B6))
            }
            AppThemeStyle.SUMMER -> {
                drawMiniSun(Offset(w * 0.74f, h * 0.34f), 10.dp.toPx())
                drawOceanWaveStrip(Offset(w * 0.08f, h * 0.72f), w * 0.84f, 6.dp.toPx(), Color(0xFF0EA5E9).copy(alpha = 0.75f))
                drawOceanWaveStrip(Offset(w * 0.18f, h * 0.86f), w * 0.74f, 4.5.dp.toPx(), Color(0xFF14B8A6).copy(alpha = 0.60f))
            }
            AppThemeStyle.AUTUMN -> {
                rotate(-18f, Offset(w * 0.30f, h * 0.56f)) {
                    drawGinkgoLeaf(Offset(w * 0.30f, h * 0.56f), 11.dp.toPx())
                }
                rotate(14f, Offset(w * 0.72f, h * 0.52f)) {
                    drawMapleLeaf(Offset(w * 0.72f, h * 0.52f), 14.dp.toPx())
                }
                drawCircle(Color(0xFFF59E0B).copy(alpha = 0.65f), 2.dp.toPx(), Offset(w * 0.14f, h * 0.26f))
            }
            AppThemeStyle.WINTER -> {
                drawCrystalSnowflake(Offset(w * 0.22f, h * 0.34f), 8.dp.toPx(), Color(0xFF7DD3FC).copy(alpha = 0.85f))
                drawSnowman(Offset(w * 0.64f, h * 0.62f), 14.dp.toPx())
                drawCrystalSnowflake(Offset(w * 0.88f, h * 0.28f), 5.dp.toPx(), Color(0xFFBAE6FD).copy(alpha = 0.75f))
            }
            AppThemeStyle.DEFAULT -> Unit
        }
    }
}

/**
 * Subtle ambient seasonal garnish drawn softly in the TopBrowserBar background
 * so the theme feels alive across every folder without distracting from filenames.
 */
@Composable
fun TopBarSeasonalBackdrop(
    style: AppThemeStyle,
    modifier: Modifier = Modifier
) {
    if (style == AppThemeStyle.DEFAULT) return
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (style) {
            AppThemeStyle.CHRISTMAS -> {
                // Soft drifting snow dots & corner pine + holly glow
                drawCrystalSnowflake(Offset(w * 0.34f, h * 0.28f), 5.dp.toPx(), Color(0xFF93C5FD).copy(alpha = 0.24f))
                drawCrystalSnowflake(Offset(w * 0.56f, h * 0.74f), 4.5.dp.toPx(), Color(0xFF93C5FD).copy(alpha = 0.20f))
                drawCircle(Color(0xFFFACC15).copy(alpha = 0.25f), 2.2.dp.toPx(), Offset(w * 0.44f, h * 0.22f))
                drawChristmasTree(Offset(w * 0.94f, h * 0.60f), 18.dp.toPx(), alpha = 0.22f)
                drawHollyBerries(Offset(w * 0.05f, h * 0.22f), 7.dp.toPx(), alpha = 0.28f)
            }
            AppThemeStyle.SPRING -> {
                drawDriftingPetal(Offset(w * 0.36f, h * 0.30f), 5.dp.toPx(), -26f, Color(0xFFF472B6).copy(alpha = 0.22f))
                drawDriftingPetal(Offset(w * 0.54f, h * 0.76f), 4.5.dp.toPx(), 24f, Color(0xFFEC4899).copy(alpha = 0.18f))
                drawSakuraBlossom(Offset(w * 0.93f, h * 0.52f), 16.dp.toPx(), alpha = 0.22f)
                drawSproutLeaf(Offset(w * 0.06f, h * 0.26f), 8.dp.toPx(), alpha = 0.24f)
            }
            AppThemeStyle.SUMMER -> {
                drawMiniSun(Offset(w * 0.94f, h * 0.34f), 14.dp.toPx(), alpha = 0.22f)
                drawOceanWaveStrip(Offset(w * 0.28f, h * 0.88f), w * 0.68f, 4.5.dp.toPx(), Color(0xFF0EA5E9).copy(alpha = 0.18f))
                drawCircle(Color(0xFF14B8A6).copy(alpha = 0.20f), 2.5.dp.toPx(), Offset(w * 0.46f, h * 0.26f))
            }
            AppThemeStyle.AUTUMN -> {
                rotate(-20f, Offset(w * 0.38f, h * 0.32f)) {
                    drawGinkgoLeaf(Offset(w * 0.38f, h * 0.32f), 8.dp.toPx(), alpha = 0.22f)
                }
                rotate(18f, Offset(w * 0.93f, h * 0.54f)) {
                    drawMapleLeaf(Offset(w * 0.93f, h * 0.54f), 17.dp.toPx(), alpha = 0.22f)
                }
                rotate(-12f, Offset(w * 0.56f, h * 0.78f)) {
                    drawMapleLeaf(Offset(w * 0.56f, h * 0.78f), 7.dp.toPx(), alpha = 0.16f)
                }
            }
            AppThemeStyle.WINTER -> {
                drawCrystalSnowflake(Offset(w * 0.35f, h * 0.30f), 7.dp.toPx(), Color(0xFF7DD3FC).copy(alpha = 0.24f))
                drawCrystalSnowflake(Offset(w * 0.58f, h * 0.76f), 5.5.dp.toPx(), Color(0xFFBAE6FD).copy(alpha = 0.20f))
                drawCrystalSnowflake(Offset(w * 0.93f, h * 0.48f), 15.dp.toPx(), Color(0xFF38BDF8).copy(alpha = 0.24f))
                drawCircle(Color(0xFFE0F2FE).copy(alpha = 0.28f), 2.dp.toPx(), Offset(w * 0.48f, h * 0.24f))
            }
            AppThemeStyle.DEFAULT -> Unit
        }
    }
}

// ==================== Custom Canvas Vector Drawing Primitives ====================

private fun DrawScope.drawSantaHat(center: Offset, r: Float) {
    rotate(22f, center) {
        // Red conical body tilted gracefully
        val hatPath = Path().apply {
            moveTo(center.x - r * 0.85f, center.y + r * 0.42f)
            quadraticTo(center.x - r * 0.15f, center.y - r * 0.98f, center.x + r * 0.78f, center.y - r * 0.55f)
            quadraticTo(center.x + r * 0.48f, center.y - r * 0.05f, center.x + r * 0.78f, center.y + r * 0.42f)
            close()
        }
        drawPath(hatPath, Color(0xFFD92638))

        // White fluffy brim
        drawRoundRect(
            color = Color(0xFFFFFFFF),
            topLeft = Offset(center.x - r * 0.95f, center.y + r * 0.26f),
            size = Size(r * 1.82f, r * 0.36f),
            cornerRadius = CornerRadius(r * 0.18f, r * 0.18f)
        )
        // Subtle brim border so it stays crisp on white backgrounds too
        drawRoundRect(
            color = Color(0xFFE2E8F0),
            topLeft = Offset(center.x - r * 0.95f, center.y + r * 0.26f),
            size = Size(r * 1.82f, r * 0.36f),
            cornerRadius = CornerRadius(r * 0.18f, r * 0.18f),
            style = Stroke(width = r * 0.07f)
        )
        // White pom-pom ball at the hat tip
        drawCircle(Color(0xFFFFFFFF), r * 0.25f, Offset(center.x + r * 0.80f, center.y - r * 0.46f))
        drawCircle(Color(0xFFE2E8F0), r * 0.25f, Offset(center.x + r * 0.80f, center.y - r * 0.46f), style = Stroke(width = r * 0.06f))
    }
}

private fun DrawScope.drawChristmasTree(center: Offset, r: Float, alpha: Float = 1f) {
    // Trunk
    drawRoundRect(
        color = Color(0xFF92400E).copy(alpha = alpha),
        topLeft = Offset(center.x - r * 0.16f, center.y + r * 0.56f),
        size = Size(r * 0.32f, r * 0.34f),
        cornerRadius = CornerRadius(r * 0.06f, r * 0.06f)
    )
    // 3 layered evergreen tiers
    val tiers = listOf(
        Triple(-0.82f, -0.15f, 0.52f),
        Triple(-0.44f, 0.22f, 0.72f),
        Triple(-0.04f, 0.62f, 0.90f)
    )
    val greens = listOf(Color(0xFF22C55E), Color(0xFF16A34A), Color(0xFF15803D))
    tiers.forEachIndexed { idx, (topY, botY, halfW) ->
        val p = Path().apply {
            moveTo(center.x, center.y + r * topY)
            lineTo(center.x - r * halfW, center.y + r * botY)
            lineTo(center.x + r * halfW, center.y + r * botY)
            close()
        }
        drawPath(p, greens[idx].copy(alpha = alpha))
    }
    // Golden star topper
    drawStar(Offset(center.x, center.y - r * 0.84f), r * 0.22f, Color(0xFFFACC15).copy(alpha = alpha))
    // Festive baubles
    drawCircle(Color(0xFFEF4444).copy(alpha = alpha), r * 0.11f, Offset(center.x - r * 0.22f, center.y + r * 0.12f))
    drawCircle(Color(0xFFFACC15).copy(alpha = alpha), r * 0.10f, Offset(center.x + r * 0.24f, center.y + r * 0.38f))
    drawCircle(Color(0xFFEF4444).copy(alpha = alpha), r * 0.10f, Offset(center.x - r * 0.30f, center.y + r * 0.44f))
}

private fun DrawScope.drawGiftBox(center: Offset, r: Float) {
    drawRoundRect(
        color = Color(0xFFDC2626),
        topLeft = Offset(center.x - r * 0.55f, center.y - r * 0.45f),
        size = Size(r * 1.1f, r * 0.95f),
        cornerRadius = CornerRadius(r * 0.14f, r * 0.14f)
    )
    drawRect(Color(0xFFFACC15), Offset(center.x - r * 0.12f, center.y - r * 0.45f), Size(r * 0.24f, r * 0.95f))
    drawRect(Color(0xFFFACC15), Offset(center.x - r * 0.55f, center.y - r * 0.10f), Size(r * 1.1f, r * 0.22f))
    drawCircle(Color(0xFFFACC15), r * 0.16f, Offset(center.x - r * 0.16f, center.y - r * 0.54f))
    drawCircle(Color(0xFFFACC15), r * 0.16f, Offset(center.x + r * 0.16f, center.y - r * 0.54f))
}

private fun DrawScope.drawHollyBerries(center: Offset, r: Float, alpha: Float = 1f) {
    drawDriftingPetal(Offset(center.x - r * 0.6f, center.y + r * 0.2f), r * 0.7f, -35f, Color(0xFF15803D).copy(alpha = alpha))
    drawDriftingPetal(Offset(center.x + r * 0.6f, center.y + r * 0.2f), r * 0.7f, 35f, Color(0xFF16A34A).copy(alpha = alpha))
    drawCircle(Color(0xFFDC2626).copy(alpha = alpha), r * 0.26f, Offset(center.x, center.y + r * 0.12f))
    drawCircle(Color(0xFFEF4444).copy(alpha = alpha), r * 0.24f, Offset(center.x - r * 0.26f, center.y + r * 0.32f))
    drawCircle(Color(0xFFEF4444).copy(alpha = alpha), r * 0.24f, Offset(center.x + r * 0.26f, center.y + r * 0.32f))
}

private fun DrawScope.drawSakuraBlossom(center: Offset, r: Float, alpha: Float = 1f) {
    for (i in 0 until 5) {
        val deg = i * 72f - 90f
        rotate(deg, center) {
            val petal = Path().apply {
                moveTo(center.x, center.y - r * 0.12f)
                cubicTo(
                    center.x - r * 0.42f, center.y - r * 0.52f,
                    center.x - r * 0.30f, center.y - r * 1.02f,
                    center.x - r * 0.08f, center.y - r * 0.96f
                )
                lineTo(center.x, center.y - r * 0.80f) // signature sakura petal notch
                lineTo(center.x + r * 0.08f, center.y - r * 0.96f)
                cubicTo(
                    center.x + r * 0.30f, center.y - r * 1.02f,
                    center.x + r * 0.42f, center.y - r * 0.52f,
                    center.x, center.y - r * 0.12f
                )
                close()
            }
            drawPath(petal, Color(0xFFF472B6).copy(alpha = 0.88f * alpha))
        }
    }
    drawCircle(Color(0xFFDB2777).copy(alpha = alpha), r * 0.24f, center)
    drawCircle(Color(0xFFFDE047).copy(alpha = alpha), r * 0.12f, center)
}

private fun DrawScope.drawDriftingPetal(center: Offset, r: Float, angleDeg: Float, color: Color) {
    rotate(angleDeg, center) {
        val p = Path().apply {
            moveTo(center.x, center.y - r)
            quadraticTo(center.x + r * 0.72f, center.y, center.x, center.y + r)
            quadraticTo(center.x - r * 0.72f, center.y, center.x, center.y - r)
            close()
        }
        drawPath(p, color)
    }
}

private fun DrawScope.drawSproutLeaf(center: Offset, r: Float, alpha: Float = 1f) {
    drawDriftingPetal(Offset(center.x - r * 0.35f, center.y - r * 0.25f), r * 0.65f, -38f, Color(0xFF22C55E).copy(alpha = alpha))
    drawDriftingPetal(Offset(center.x + r * 0.35f, center.y - r * 0.15f), r * 0.58f, 40f, Color(0xFF16A34A).copy(alpha = alpha))
    drawLine(
        color = Color(0xFF15803D).copy(alpha = alpha),
        start = Offset(center.x, center.y + r * 0.75f),
        end = Offset(center.x, center.y - r * 0.05f),
        strokeWidth = r * 0.16f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawMiniSun(center: Offset, r: Float, alpha: Float = 1f) {
    val rayColor = Color(0xFFF59E0B).copy(alpha = alpha)
    for (i in 0 until 8) {
        val rad = (i * 45.0) * PI / 180.0
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        drawLine(
            color = rayColor,
            start = Offset(center.x + cosA * r * 0.68f, center.y + sinA * r * 0.68f),
            end = Offset(center.x + cosA * r * 1.05f, center.y + sinA * r * 1.05f),
            strokeWidth = r * 0.18f,
            cap = StrokeCap.Round
        )
    }
    drawCircle(Color(0xFFFBBF24).copy(alpha = alpha), r * 0.52f, center)
}

private fun DrawScope.drawSummerSunAndWave(center: Offset, r: Float) {
    drawMiniSun(Offset(center.x + r * 0.18f, center.y - r * 0.26f), r * 0.56f)
    drawOceanWaveStrip(Offset(center.x - r * 0.92f, center.y + r * 0.45f), r * 1.84f, r * 0.34f, Color(0xFF0284C7))
    drawOceanWaveStrip(Offset(center.x - r * 0.78f, center.y + r * 0.78f), r * 1.56f, r * 0.26f, Color(0xFF0D9488))
}

private fun DrawScope.drawOceanWaveStrip(start: Offset, width: Float, amp: Float, color: Color) {
    val p = Path().apply {
        moveTo(start.x, start.y)
        val seg = width / 3f
        for (i in 0 until 3) {
            val sx = start.x + i * seg
            quadraticTo(sx + seg * 0.25f, start.y - amp, sx + seg * 0.5f, start.y)
            quadraticTo(sx + seg * 0.75f, start.y + amp, sx + seg, start.y)
        }
    }
    drawPath(p, color, style = Stroke(width = (amp * 0.46f).coerceAtLeast(1.8f), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawMapleLeaf(center: Offset, r: Float, alpha: Float = 1f) {
    val leaf = Path().apply {
        moveTo(center.x, center.y - r * 0.96f)
        lineTo(center.x + r * 0.20f, center.y - r * 0.44f)
        lineTo(center.x + r * 0.78f, center.y - r * 0.54f)
        lineTo(center.x + r * 0.48f, center.y - r * 0.08f)
        lineTo(center.x + r * 0.88f, center.y + r * 0.14f)
        lineTo(center.x + r * 0.34f, center.y + r * 0.34f)
        lineTo(center.x + r * 0.44f, center.y + r * 0.62f)
        lineTo(center.x, center.y + r * 0.44f)
        lineTo(center.x - r * 0.44f, center.y + r * 0.62f)
        lineTo(center.x - r * 0.34f, center.y + r * 0.34f)
        lineTo(center.x - r * 0.88f, center.y + r * 0.14f)
        lineTo(center.x - r * 0.48f, center.y - r * 0.08f)
        lineTo(center.x - r * 0.78f, center.y - r * 0.54f)
        lineTo(center.x - r * 0.20f, center.y - r * 0.44f)
        close()
    }
    drawPath(leaf, Color(0xFFEA580C).copy(alpha = alpha))
    drawLine(
        color = Color(0xFF9A3412).copy(alpha = alpha),
        start = Offset(center.x, center.y + r * 0.38f),
        end = Offset(center.x, center.y + r * 0.92f),
        strokeWidth = r * 0.14f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawGinkgoLeaf(center: Offset, r: Float, alpha: Float = 1f) {
    val fan = Path().apply {
        moveTo(center.x, center.y + r * 0.55f)
        lineTo(center.x - r * 0.88f, center.y - r * 0.20f)
        quadraticTo(center.x - r * 0.48f, center.y - r * 0.95f, center.x - r * 0.08f, center.y - r * 0.72f)
        lineTo(center.x, center.y - r * 0.38f)
        lineTo(center.x + r * 0.08f, center.y - r * 0.72f)
        quadraticTo(center.x + r * 0.48f, center.y - r * 0.95f, center.x + r * 0.88f, center.y - r * 0.20f)
        close()
    }
    drawPath(fan, Color(0xFFF59E0B).copy(alpha = alpha))
    drawLine(
        color = Color(0xFFB45309).copy(alpha = alpha),
        start = Offset(center.x, center.y + r * 0.52f),
        end = Offset(center.x, center.y + r * 0.94f),
        strokeWidth = r * 0.13f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawCrystalSnowflake(center: Offset, r: Float, color: Color) {
    val strokeW = (r * 0.16f).coerceAtLeast(1.3f)
    for (i in 0 until 6) {
        val rad = (i * 60.0) * PI / 180.0
        val dx = cos(rad).toFloat()
        val dy = sin(rad).toFloat()
        val tip = Offset(center.x + dx * r, center.y + dy * r)
        drawLine(color, center, tip, strokeWidth = strokeW, cap = StrokeCap.Round)

        // Small V-branches at 62% of each arm
        val branchOrigin = Offset(center.x + dx * r * 0.60f, center.y + dy * r * 0.60f)
        for (side in listOf(-38.0, 38.0)) {
            val bRad = (i * 60.0 + side) * PI / 180.0
            val bTip = Offset(
                branchOrigin.x + cos(bRad).toFloat() * r * 0.34f,
                branchOrigin.y + sin(bRad).toFloat() * r * 0.34f
            )
            drawLine(color, branchOrigin, bTip, strokeWidth = strokeW * 0.85f, cap = StrokeCap.Round)
        }
    }
    drawCircle(color, r * 0.18f, center)
}

private fun DrawScope.drawSnowman(center: Offset, r: Float) {
    // Bottom & head snowballs
    drawCircle(Color(0xFFE0F2FE), r * 0.56f, Offset(center.x, center.y + r * 0.30f))
    drawCircle(Color(0xFFF0F9FF), r * 0.40f, Offset(center.x, center.y - r * 0.42f))
    // Festive red scarf
    drawRoundRect(
        color = Color(0xFFEF4444),
        topLeft = Offset(center.x - r * 0.36f, center.y - r * 0.12f),
        size = Size(r * 0.72f, r * 0.18f),
        cornerRadius = CornerRadius(r * 0.08f, r * 0.08f)
    )
    drawRoundRect(
        color = Color(0xFFDC2626),
        topLeft = Offset(center.x + r * 0.14f, center.y - r * 0.02f),
        size = Size(r * 0.16f, r * 0.36f),
        cornerRadius = CornerRadius(r * 0.06f, r * 0.06f)
    )
    // Eyes & carrot nose
    drawCircle(Color(0xFF0F172A), r * 0.06f, Offset(center.x - r * 0.13f, center.y - r * 0.48f))
    drawCircle(Color(0xFF0F172A), r * 0.06f, Offset(center.x + r * 0.13f, center.y - r * 0.48f))
    val nose = Path().apply {
        moveTo(center.x, center.y - r * 0.40f)
        lineTo(center.x + r * 0.24f, center.y - r * 0.34f)
        lineTo(center.x, center.y - r * 0.28f)
        close()
    }
    drawPath(nose, Color(0xFFF97316))
}

private fun DrawScope.drawStar(center: Offset, r: Float, color: Color) {
    val p = Path()
    for (i in 0 until 10) {
        val rad = (i * 36.0 - 90.0) * PI / 180.0
        val dist = if (i % 2 == 0) r else r * 0.44f
        val x = center.x + cos(rad).toFloat() * dist
        val y = center.y + sin(rad).toFloat() * dist
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    drawPath(p, color)
}
