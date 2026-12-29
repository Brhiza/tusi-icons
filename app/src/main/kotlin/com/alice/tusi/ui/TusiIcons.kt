package com.alice.tusi.ui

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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun RefreshIcon(tint: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val s = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            color = tint,
            startAngle = -35f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(w * 0.18f, w * 0.18f),
            size = Size(w * 0.64f, w * 0.64f),
            style = s,
        )
        val arrow = Path().apply {
            moveTo(w * 0.68f, w * 0.16f)
            lineTo(w * 0.82f, w * 0.32f)
            lineTo(w * 0.62f, w * 0.36f)
        }
        drawPath(arrow, tint, style = s)
    }
}

@Composable
internal fun SearchIcon(tint: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val s = Stroke(width = w * 0.095f, cap = StrokeCap.Round)
        drawCircle(
            color = tint,
            radius = w * 0.27f,
            center = Offset(w * 0.44f, w * 0.44f),
            style = s,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.64f, w * 0.64f),
            end = Offset(w * 0.84f, w * 0.84f),
            strokeWidth = w * 0.1f,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
internal fun TuneIcon(tint: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.09f
        val rows = listOf(0.28f to 0.36f, 0.5f to 0.66f, 0.72f to 0.42f)
        rows.forEach { (y, x) ->
            drawLine(tint, Offset(w * 0.16f, w * y), Offset(w * 0.84f, w * y), strokeWidth = sw, cap = StrokeCap.Round)
            drawCircle(tint, radius = w * 0.085f, center = Offset(w * x, w * y))
        }
    }
}

@Composable
internal fun CheckIcon(tint: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val p = Path().apply {
            moveTo(w * 0.2f, w * 0.52f)
            lineTo(w * 0.42f, w * 0.73f)
            lineTo(w * 0.82f, w * 0.3f)
        }
        drawPath(p, tint, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun ThemeFileIcon(tint: Color, size: Dp = 20.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val s = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.18f, w * 0.12f),
            size = Size(w * 0.64f, w * 0.76f),
            cornerRadius = CornerRadius(w * 0.12f),
            style = s,
        )
        drawLine(tint, Offset(w * 0.32f, w * 0.38f), Offset(w * 0.68f, w * 0.38f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.32f, w * 0.56f), Offset(w * 0.60f, w * 0.56f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
        drawCircle(tint, radius = w * 0.055f, center = Offset(w * 0.66f, w * 0.70f))
    }
}

@Composable
internal fun PackageIcon(tint: Color, size: Dp = 20.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val s = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val p = Path().apply {
            moveTo(w * 0.5f, w * 0.14f)
            lineTo(w * 0.84f, w * 0.32f)
            lineTo(w * 0.84f, w * 0.68f)
            lineTo(w * 0.5f, w * 0.86f)
            lineTo(w * 0.16f, w * 0.68f)
            lineTo(w * 0.16f, w * 0.32f)
            close()
        }
        drawPath(p, tint, style = s)
        drawLine(tint, Offset(w * 0.16f, w * 0.32f), Offset(w * 0.5f, w * 0.5f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.84f, w * 0.32f), Offset(w * 0.5f, w * 0.5f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.5f, w * 0.5f), Offset(w * 0.5f, w * 0.86f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
    }
}
