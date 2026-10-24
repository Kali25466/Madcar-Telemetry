package com.olzhasstik.madplus.hub.theme

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun HubBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "hub-backdrop")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(8_000), RepeatMode.Reverse),
        label = "hub-backdrop-phase",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(4_800), RepeatMode.Reverse),
        label = "hub-backdrop-pulse",
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val glow = Color(0xFF102832).copy(alpha = 0.34f + phase * 0.08f)
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            HubBackground,
                            Color(0xFF0D111A),
                            HubBackground,
                        ),
                        start = androidx.compose.ui.geometry.Offset(0f, 0f),
                        end = androidx.compose.ui.geometry.Offset(size.width, size.height),
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(glow, Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.88f, 0f),
                        radius = size.maxDimension * 0.9f * pulse,
                    ),
                )
                val sweepX = size.width * (0.12f + phase * 0.76f)
                drawLine(
                    color = HubCyan.copy(alpha = 0.035f),
                    start = androidx.compose.ui.geometry.Offset(sweepX, 0f),
                    end = androidx.compose.ui.geometry.Offset(sweepX - size.height * 0.32f, size.height),
                    strokeWidth = 2f,
                    cap = StrokeCap.Round,
                )
                val gridStep = 42.dp.toPx()
                var x = -gridStep
                while (x < size.width + gridStep) {
                    drawLine(
                        color = HubCyan.copy(alpha = 0.018f),
                        start = androidx.compose.ui.geometry.Offset(x, 0f),
                        end = androidx.compose.ui.geometry.Offset(x, size.height),
                        strokeWidth = 1f,
                    )
                    x += gridStep
                }
                val arcCenter = androidx.compose.ui.geometry.Offset(size.width * 0.18f, size.height * 0.82f)
                drawArc(
                    color = HubGreen.copy(alpha = 0.045f),
                    startAngle = 205f,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(
                        arcCenter.x - size.minDimension * 0.62f,
                        arcCenter.y - size.minDimension * 0.62f,
                    ),
                    size = androidx.compose.ui.geometry.Size(
                        size.minDimension * 1.24f,
                        size.minDimension * 1.24f,
                    ),
                    style = Stroke(width = 2.dp.toPx()),
                )
                drawLine(
                    color = HubGreen.copy(alpha = 0.10f),
                    start = androidx.compose.ui.geometry.Offset(22.dp.toPx(), size.height - 18.dp.toPx()),
                    end = androidx.compose.ui.geometry.Offset(size.width * 0.42f, size.height - 18.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            },
        content = content,
    )
}

@Composable
fun HubCard(
    modifier: Modifier = Modifier,
    accent: Color = HubBorder,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .drawBehind {
                drawLine(
                    color = accent.copy(alpha = 0.68f),
                    start = androidx.compose.ui.geometry.Offset(20.dp.toPx(), 0f),
                    end = androidx.compose.ui.geometry.Offset(size.width * 0.38f, 0f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            .background(
                Brush.linearGradient(
                    listOf(HubSurface, Color(0xFF12151D)),
                ),
            )
            .border(1.dp, accent.copy(alpha = 0.82f), RoundedCornerShape(22.dp))
            .padding(18.dp),
        content = content,
    )
}

@Composable
fun HubEyebrow(text: String, tint: Color = HubCyan) {
    Text(
        text = text.uppercase(),
        color = tint,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
    )
}

@Composable
fun HubAccentButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val shape = RoundedCornerShape(15.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val buttonScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.72f,
            stiffness = 700f,
        ),
        label = "hub-button-scale",
    )
    val container = if (destructive) HubRed else HubGreen
    val content = if (destructive) HubTextPrimary else HubTextOnAccent
    Surface(
        modifier = modifier
            .heightIn(min = 52.dp)
            .scale(buttonScale)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                role = Role.Button
                contentDescription = text
            },
        shape = shape,
        color = Color.Transparent,
        contentColor = content,
        tonalElevation = 0.dp,
        shadowElevation = if (enabled) 10.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clip(shape)
                .background(
                    if (enabled) {
                        Brush.horizontalGradient(listOf(container, if (destructive) Color(0xFFB91C1C) else HubCyan))
                    } else {
                        Brush.horizontalGradient(listOf(HubSurfaceAlt, HubSurfaceAlt))
                    },
                )
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(9.dp))
            }
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) content else HubTextTertiary,
            )
        }
    }
}

@Composable
fun HubPill(
    text: String,
    color: Color = HubGreen,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.34f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(text, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun HubMetric(
    label: String,
    value: String,
    unit: String? = null,
    accent: Color = HubTextPrimary,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(HubSurfaceAlt.copy(alpha = 0.7f))
            .padding(12.dp),
    ) {
        Text(label.uppercase(), color = HubTextTertiary, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = accent, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
            if (unit != null) {
                Spacer(Modifier.width(4.dp))
                Text(unit, color = HubTextTertiary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
    }
}

@Composable
fun HubLinkRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val rowScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.78f,
            stiffness = 650f,
        ),
        label = "hub-link-scale",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .scale(rowScale)
            .clip(RoundedCornerShape(16.dp))
            .background(HubSurface)
            .border(1.dp, HubBorder, RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(HubCyanDim),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = HubCyan, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = HubTextPrimary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Text(subtitle, color = HubTextTertiary, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.Filled.ArrowForward, contentDescription = null, tint = HubTextTertiary, modifier = Modifier.size(19.dp))
    }
}
