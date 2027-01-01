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
internal fun BackIcon(tint: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 24f
        val p = Path().apply {
            moveTo(15f * u, 5.5f * u)
            lineTo(8.5f * u, 12f * u)
            lineTo(15f * u, 18.5f * u)
        }
        drawPath(p, tint, style = Stroke(width = 2.1f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun RefreshIcon(tint: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 24f
        val s = Stroke(width = 2.1f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Lucide-style RotateCw: clean clockwise circular arc ending at top-right tangent
        drawArc(
            color = tint,
            startAngle = 0f,
            sweepAngle = 315f,
            useCenter = false,
            topLeft = Offset(3.5f * u, 3.5f * u),
            size = Size(17f * u, 17f * u),
            style = s,
        )
        drawLine(
            color = tint,
            start = Offset(18.01f * u, 5.99f * u),
            end = Offset(20.5f * u, 8.5f * u),
            strokeWidth = 2.1f * u,
            cap = StrokeCap.Round,
        )
        val arrow = Path().apply {
            moveTo(20.5f * u, 3.5f * u)
            lineTo(20.5f * u, 8.5f * u)
            lineTo(15.5f * u, 8.5f * u)
        }
        drawPath(arrow, tint, style = s)
    }
}

@Composable
internal fun InfoIcon(tint: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 24f
        val s = Stroke(width = 2.0f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(
            color = tint,
            radius = 8.8f * u,
            center = Offset(12f * u, 12f * u),
            style = s,
        )
        drawCircle(
            color = tint,
            radius = 1.15f * u,
            center = Offset(12f * u, 7.9f * u),
        )
        drawLine(
            color = tint,
            start = Offset(12f * u, 11.4f * u),
            end = Offset(12f * u, 16.3f * u),
            strokeWidth = 2.0f * u,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
internal fun SparkleIcon(tint: Color, size: Dp = 16.dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 24f
        val star = Path().apply {
            moveTo(10.5f * u, 3.5f * u)
            quadraticTo(11.3f * u, 11.2f * u, 19f * u, 12f * u)
            quadraticTo(11.3f * u, 12.8f * u, 10.5f * u, 20.5f * u)
            quadraticTo(9.7f * u, 12.8f * u, 2f * u, 12f * u)
            quadraticTo(9.7f * u, 11.2f * u, 10.5f * u, 3.5f * u)
            close()
        }
        drawPath(star, tint)
        val dot = Path().apply {
            moveTo(18.5f * u, 3.5f * u)
            quadraticTo(18.8f * u, 5.7f * u, 21f * u, 6f * u)
            quadraticTo(18.8f * u, 6.3f * u, 18.5f * u, 8.5f * u)
            quadraticTo(18.2f * u, 6.3f * u, 16f * u, 6f * u)
            quadraticTo(18.2f * u, 5.7f * u, 18.5f * u, 3.5f * u)
            close()
        }
        drawPath(dot, tint)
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

@Composable
internal fun HeartIcon(tint: Color, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 24f
        val p = Path().apply {
            moveTo(12f * u, 20.2f * u)
            cubicTo(11.4f * u, 19.7f * u, 3.2f * u, 14.1f * u, 3.2f * u, 8.6f * u)
            cubicTo(3.2f * u, 5.7f * u, 5.5f * u, 3.5f * u, 8.3f * u, 3.5f * u)
            cubicTo(10.0f * u, 3.5f * u, 11.4f * u, 4.4f * u, 12f * u, 5.6f * u)
            cubicTo(12.6f * u, 4.4f * u, 14.0f * u, 3.5f * u, 15.7f * u, 3.5f * u)
            cubicTo(18.5f * u, 3.5f * u, 20.8f * u, 5.7f * u, 20.8f * u, 8.6f * u)
            cubicTo(20.8f * u, 14.1f * u, 12.6f * u, 19.7f * u, 12f * u, 20.2f * u)
            close()
        }
        drawPath(p, tint, style = Stroke(width = 2.0f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
