package com.olzhasstik.madplus.hub.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun HubPage(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    HubBackdrop(modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

@Composable
fun HubPageHeader(
    title: String,
    subtitle: String? = null,
    eyebrow: String? = null,
    status: String? = null,
    statusColor: Color = HubGreen,
) {
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            if (eyebrow != null) {
                HubEyebrow(eyebrow, HubCyan)
                Spacer(Modifier.height(5.dp))
            }
            Text(
                title,
                color = HubTextPrimary,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Black,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(3.dp))
                Text(subtitle, color = HubTextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (status != null) {
            HubPill(status, statusColor)
        }
    }
}

@Composable
fun HubSectionHeader(
    title: String,
    detail: String? = null,
    accent: Color = HubCyan,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .width(4.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(accent),
        )
        Spacer(Modifier.width(9.dp))
        Text(title, color = HubTextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (detail != null) {
            Spacer(Modifier.weight(1f))
            Text(detail, color = HubTextTertiary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun HubActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accent: Color = HubCyan,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.98f else 1f,
        label = "hub-action-scale",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 124.dp)
            .scale(scale)
            .clip(shape)
            .background(HubSurface.copy(alpha = if (enabled) 0.94f else 0.55f))
            .border(1.dp, accent.copy(alpha = if (enabled) 0.5f else 0.2f), shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                role = Role.Button
                contentDescription = "$title. $subtitle"
            }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = if (enabled) accent else HubTextTertiary)
            }
            Spacer(Modifier.weight(1f))
            Icon(Icons.Filled.ArrowForward, contentDescription = null, tint = HubTextTertiary)
        }
        Column {
            Text(title, color = if (enabled) HubTextPrimary else HubTextTertiary, fontWeight = FontWeight.Bold)
            Text(subtitle, color = HubTextTertiary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun HubStatusBanner(
    title: String,
    message: String,
    status: HubBannerStatus,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val (accent, icon) = when (status) {
        HubBannerStatus.SUCCESS -> HubGreen to Icons.Filled.CheckCircle
        HubBannerStatus.INFO -> HubCyan to Icons.Filled.Info
        HubBannerStatus.WARNING -> HubAmber to Icons.Filled.ErrorOutline
        HubBannerStatus.ERROR -> HubRed to Icons.Filled.ErrorOutline
    }
    HubCard(accent = accent.copy(alpha = 0.58f)) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = HubTextPrimary, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text(message, color = HubTextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            if (actionLabel != null && onAction != null) {
                HubSmallAction(actionLabel, accent, onAction)
            }
        }
    }
}

@Composable
private fun HubSmallAction(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label.uppercase(),
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp)
            .semantics { role = Role.Button },
        color = color,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
fun HubEmptyState(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    HubCard(accent = HubBorder) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(HubSurfaceAlt), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = HubCyan)
            }
            Spacer(Modifier.height(10.dp))
            Text(title, color = HubTextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(message, color = HubTextSecondary, style = MaterialTheme.typography.bodySmall)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(12.dp))
                HubAccentButton(actionLabel, onAction, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

enum class HubBannerStatus {
    SUCCESS, INFO, WARNING, ERROR
}
