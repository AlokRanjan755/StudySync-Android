package com.studysync.android

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val StudyOrange = Color(0xFFFF622E)

private val typography = Typography(
    displayMedium = TextStyle(fontFamily = FontFamily.Serif, fontSize = 44.sp, lineHeight = 46.sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.Serif, fontSize = 34.sp, lineHeight = 38.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.Serif, fontSize = 24.sp, lineHeight = 30.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
)

@Composable
internal fun StudyTheme(content: @Composable () -> Unit) {
    val scheme = lightColorScheme(
        primary = Color.Black, onPrimary = Color.White,
        primaryContainer = Color(0xFFFFE5DA), onPrimaryContainer = Color.Black,
        secondary = Color.Black, onSecondary = Color.White,
        background = Color.White, onBackground = Color.Black,
        surface = Color.White, onSurface = Color.Black,
        surfaceVariant = Color(0xFFF4F4F4), onSurfaceVariant = Color(0xFF4A4A4A),
        surfaceContainer = Color(0xFFFAFAFA), surfaceContainerHigh = Color(0xFFF4F4F4),
        outline = Color(0xFF686868), outlineVariant = Color(0xFFD8D8D8),
        error = Color(0xFF982921), onError = Color.White,
    )
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}

@Composable
internal fun Paper(
    modifier: Modifier = Modifier,
    recessed: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    val light = colors.background.red > 0.5f
    val surface = if (recessed) colors.surfaceContainerHigh else colors.surface
    val upper = if (light && !recessed) Color.White.copy(alpha = .85f) else colors.outlineVariant.copy(alpha = .5f)
    val lower = colors.onSurface.copy(alpha = if (light) .13f else .35f)
    Surface(
        color = surface,
        shape = shape,
        modifier = modifier.drawBehind {
            val radius = CornerRadius(20.dp.toPx())
            val spread = 2.dp.toPx()
            drawRoundRect(upper, Offset(-spread, -spread), Size(size.width, size.height), radius)
            drawRoundRect(lower, Offset(spread, spread), Size(size.width, size.height), radius)
        },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun Section(title: String, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
        action?.invoke()
    }
}

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun NotebookMotion(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val motion by animateFloatAsState(if (started) 1f else 0f, tween(390), label = "Notebook opens")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(width = 212.dp, height = 128.dp)) {
            val w = size.width
            val h = size.height
            val x = w * .10f
            val y = h * .16f
            val bookWidth = w * .70f
            val bookHeight = h * .64f
            val radius = CornerRadius(8.dp.toPx())
            drawRoundRect(colors.onSurface.copy(alpha = .13f), Offset(x + 3.dp.toPx(), y + 5.dp.toPx()), Size(bookWidth, bookHeight), radius)
            drawRoundRect(colors.surfaceContainerHigh, Offset(x, y), Size(bookWidth, bookHeight), radius)
            drawRoundRect(colors.surface, Offset(x + 4.dp.toPx(), y + 3.dp.toPx()), Size(bookWidth - 8.dp.toPx(), bookHeight - 8.dp.toPx()), radius)
            val spine = x + bookWidth * .48f
            drawLine(colors.outline, Offset(spine, y + 6.dp.toPx()), Offset(spine, y + bookHeight - 8.dp.toPx()), 1.dp.toPx())
            for (i in 1..5) {
                val lineY = y + bookHeight * (.15f + i * .115f)
                drawLine(colors.outlineVariant, Offset(x + 14.dp.toPx(), lineY), Offset(spine - 8.dp.toPx(), lineY), 1.dp.toPx())
                drawLine(colors.outlineVariant, Offset(spine + 8.dp.toPx(), lineY), Offset(x + bookWidth - 12.dp.toPx(), lineY), 1.dp.toPx())
            }
            val lift = (1f - motion) * bookWidth * .40f
            val page = Path().apply {
                moveTo(spine, y + 6.dp.toPx())
                quadraticTo(spine + bookWidth * .23f, y - lift * .50f, x + bookWidth - 6.dp.toPx() - lift, y + 5.dp.toPx())
                lineTo(x + bookWidth - 6.dp.toPx() - lift, y + bookHeight - 9.dp.toPx())
                quadraticTo(spine + bookWidth * .20f, y + bookHeight - 15.dp.toPx() - lift * .37f, spine, y + bookHeight - 8.dp.toPx())
                close()
            }
            drawPath(page, colors.surface.copy(alpha = .70f * (1f - motion)))
            val mark = Offset(spine + bookWidth * .17f, y + bookHeight * .62f)
            drawLine(colors.onSurface.copy(alpha = motion), mark, mark + Offset(6.dp.toPx(), 5.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
            drawLine(colors.onSurface.copy(alpha = motion), mark + Offset(6.dp.toPx(), 5.dp.toPx()), mark + Offset(17.dp.toPx(), -8.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
            val pencilTop = Offset(w * .88f, h * .18f)
            val pencilEnd = Offset(w * .91f, h * .73f)
            drawLine(colors.onPrimaryContainer, pencilTop, pencilEnd, 5.dp.toPx(), StrokeCap.Round)
            drawLine(colors.outline, pencilEnd, Offset(w * .92f, h * .79f), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

/**
 * Returns a placement offset lambda that performs a subtle horizontal wiggle whenever [trigger] increments.
 */
@Composable
internal fun rememberWiggleOffset(trigger: Int): Density.() -> IntOffset {
    val offsetX = remember { Animatable(0f) }
    LaunchedEffect(trigger) {
        if (trigger <= 0) return@LaunchedEffect
        offsetX.snapTo(0f)
        offsetX.animateTo(
            targetValue = 0f,
            animationSpec = keyframes {
                durationMillis = 320
                -6f at 45
                6f at 105
                -4.5f at 165
                3.5f at 220
                -1.5f at 270
                0f at 320
            },
        )
    }
    return { IntOffset(offsetX.value.dp.roundToPx(), 0) }
}

@Composable
internal fun InkButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) = androidx.compose.material3.TextButton(
    onClick = onClick, modifier = modifier, enabled = enabled,
    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    content = content,
)

@Composable
internal fun OrangeButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) = androidx.compose.material3.Button(
    onClick = onClick, modifier = modifier, enabled = enabled,
    shape = RoundedCornerShape(12.dp),
    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
        containerColor = StudyOrange, contentColor = Color.Black,
    ),
    content = content,
)
