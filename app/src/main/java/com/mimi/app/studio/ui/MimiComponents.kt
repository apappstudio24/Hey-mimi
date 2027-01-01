package com.mimi.app.studio.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimi.app.studio.R
import com.mimi.app.studio.data.ChatMessageEntity
import com.mimi.app.studio.ui.theme.MimiAccentColors
import com.mimi.app.studio.ui.theme.MimiBlack
import com.mimi.app.studio.ui.theme.MimiBlue
import com.mimi.app.studio.ui.theme.MimiBubble
import com.mimi.app.studio.ui.theme.MimiCharcoal
import com.mimi.app.studio.ui.theme.MimiCyan
import com.mimi.app.studio.ui.theme.MimiGreen
import com.mimi.app.studio.ui.theme.MimiMagenta
import com.mimi.app.studio.ui.theme.MimiTextPrimary
import com.mimi.app.studio.ui.theme.MimiTextSecondary
import com.mimi.app.studio.ui.theme.MimiViolet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val MimiAccentBrush: Brush = Brush.horizontalGradient(MimiAccentColors)

@Composable
fun ModelChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(32.dp)
            .widthIn(max = 180.dp)
            .clip(RoundedCornerShape(50))
            .background(MimiCharcoal)
            .border(1.5.dp, MimiAccentBrush, RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = MimiTextPrimary,
            fontSize = 12.sp,
            fontStyle = FontStyle.Italic,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ActiveToggle(
    active: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(32.dp)
            .width(84.dp)
            .clip(RoundedCornerShape(50))
            .background(MimiCharcoal)
            .border(1.5.dp, MimiAccentBrush, RoundedCornerShape(50))
            .clickable(role = Role.Switch) { onToggle(!active) }
            .semantics { contentDescription = if (active) "Mimi Active on" else "Mimi Active off" }
            .padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (!active) {
            ToggleKnob(active = false)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = if (active) "Active" else "Inactive",
            color = if (active) MimiGreen else MimiTextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        if (active) {
            Spacer(Modifier.width(6.dp))
            ToggleKnob(active = true)
        }
    }
}

@Composable
private fun ToggleKnob(active: Boolean) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .then(
                if (active) {
                    Modifier.background(Brush.linearGradient(MimiAccentColors))
                } else {
                    Modifier.background(Color(0xFF3A3A3C))
                },
            )
            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
    )
}

@Composable
fun GradientGear(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Open settings" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp)) {
            val brush = Brush.linearGradient(
                colors = MimiAccentColors,
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            )
            val teeth = 8
            val steps = teeth * 4
            val outer = size.minDimension * 0.48f
            val root = size.minDimension * 0.34f
            val path = Path()
            for (i in 0 until steps) {
                val angle = (i.toFloat() / steps) * 2f * PI.toFloat()
                val radius = if (i % 4 < 2) outer else root
                val x = center.x + cos(angle) * radius
                val y = center.y + sin(angle) * radius
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, brush)
            drawCircle(color = MimiBlack, radius = size.minDimension * 0.15f, center = center)
        }
    }
}

@Composable
fun RobotAvatar(
    size: Dp,
    modifier: Modifier = Modifier,
    glow: Boolean = false,
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .then(
                    if (glow) {
                        Modifier.shadow(
                            elevation = 24.dp,
                            shape = CircleShape,
                            ambientColor = MimiBlue,
                            spotColor = MimiViolet,
                        )
                    } else {
                        Modifier
                    },
                )
                .clip(CircleShape)
                .background(Color(0xFF11162B))
                .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_mimi_robot_placeholder),
                contentDescription = "Mimi robot",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(size * 0.04f),
            )
        }
    }
}

@Composable
fun MimiWordmark(modifier: Modifier = Modifier) {
    Text(
        text = "MIMI",
        modifier = modifier,
        style = TextStyle(
            fontSize = 44.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 4.sp,
            brush = Brush.horizontalGradient(MimiAccentColors),
        ),
    )
}

private class ChatBubbleShape(private val fromUser: Boolean) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val radius = with(density) { 24.dp.toPx() }
        val tailHeight = with(density) { 11.dp.toPx() }
        val baseWidth = with(density) { 20.dp.toPx() }
        val leftBase = if (fromUser) {
            size.width - with(density) { 42.dp.toPx() }
        } else {
            with(density) { 22.dp.toPx() }
        }
        val rightBase = leftBase + baseWidth
        val tipX = if (fromUser) {
            size.width - with(density) { 15.dp.toPx() }
        } else {
            with(density) { 15.dp.toPx() }
        }
        val bodyHeight = (size.height - tailHeight).coerceAtLeast(radius)

        val path = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(0f, 0f, size.width, bodyHeight),
                    cornerRadius = CornerRadius(radius, radius),
                ),
            )
            moveTo(leftBase, bodyHeight)
            lineTo(tipX, size.height)
            lineTo(rightBase, bodyHeight)
            close()
        }
        return Outline.Generic(path)
    }
}

@Composable
fun ChatBubble(
    message: ChatMessageEntity,
    modifier: Modifier = Modifier,
) {
    val fromUser = message.role == "user"
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = if (fromUser) Alignment.TopEnd else Alignment.TopStart,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 312.dp)
                .background(MimiBubble, ChatBubbleShape(fromUser))
                .padding(start = 20.dp, end = 20.dp, top = 13.dp, bottom = 24.dp),
        ) {
            Text(
                text = message.text,
                color = MimiTextPrimary,
                fontSize = 16.sp,
                lineHeight = 22.sp,
            )
        }
    }
}

@Composable
fun GradientWaveform(
    active: Boolean,
    level: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val phase = if (active) {
        val transition = rememberInfiniteTransition(label = "waveform")
        val animatedPhase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "waveformPhase",
        )
        animatedPhase
    } else {
        0f
    }

    Canvas(modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val bars = 32
        val gap = size.width / bars
        val brush = Brush.horizontalGradient(
            colors = MimiAccentColors,
            startX = 0f,
            endX = size.width,
        )
        for (i in 0 until bars) {
            val norm = i / (bars - 1f)
            val envelope = 0.35f + 0.65f * sin(norm * PI).toFloat()
            val wave = sin(phase + i * 0.62f) * 0.5f + 0.5f
            val amplitude = if (active) {
                (0.20f + 0.80f * level.coerceIn(0f, 1f)) * (0.60f + 0.40f * wave)
            } else {
                0.12f + 0.30f * wave
            }
            val barHeight = (size.height * amplitude * envelope).coerceAtLeast(gap * 0.45f)
            val x = gap * (i + 0.5f)
            drawLine(
                brush = brush,
                start = Offset(x, (size.height - barHeight) / 2f),
                end = Offset(x, (size.height + barHeight) / 2f),
                strokeWidth = gap * 0.38f,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun VoicePill(
    greeting: String,
    active: Boolean,
    partialText: String = "",
    level: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(34.dp)
    Box(
        modifier = modifier
            .height(68.dp)
            .clip(shape)
            .background(MimiCharcoal)
            .border(1.dp, MimiCyan.copy(alpha = 0.28f), shape),
    ) {
        GradientWaveform(
            active = active,
            level = level,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(24.dp)
                .padding(horizontal = 46.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RobotAvatar(size = 34.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    !active -> greeting
                    partialText.isNotBlank() -> partialText
                    else -> "$greeting... (Listening)"
                },
                color = MimiTextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = null,
                tint = MimiCyan,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
fun MicButton(
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "micPulse")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "micPulseScale",
    )
    val scale = if (active) pulse else 1f

    Box(
        modifier = modifier
            .size(54.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(MimiCyan.copy(alpha = 0.14f))
            .border(1.dp, MimiCyan.copy(alpha = 0.50f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Mic,
            contentDescription = if (active) "Stop listening" else "Talk to Mimi",
            tint = MimiCyan,
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
fun GlassCapsule(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(50),
    borderWidth: Dp = 1.dp,
    glow: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val shadowModifier = if (glow) {
        Modifier.shadow(
            elevation = 22.dp,
            shape = shape,
            ambientColor = MimiBlue,
            spotColor = MimiViolet,
        )
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .then(shadowModifier)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.70f))
            .border(borderWidth, MimiAccentBrush, shape),
        content = content,
    )
}
