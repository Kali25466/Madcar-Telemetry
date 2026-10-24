package com.olzhasstik.madplus.hub.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.hub.i18n.AppStrings
import com.olzhasstik.madplus.hub.i18n.LocalStrings
import com.olzhasstik.madplus.hub.theme.*

private data class MoreItem(
    val label: (AppStrings) -> String,
    @androidx.annotation.DrawableRes val icon: Int,
    val badge: String? = null,
    
    val route: String? = null,
    val externalUrl: String? = null,
)

private val exploreItems = listOf(
    MoreItem({ it.navLeagues }, com.olzhasstik.madplus.R.drawable.ui_trophy, route = "leagues"),
    MoreItem({ "Leaderboard" }, com.olzhasstik.madplus.R.drawable.ui_ranking_star, route = "leaderboard"),
    MoreItem({ it.navTracks }, com.olzhasstik.madplus.R.drawable.ui_map, route = "tracks"),
    MoreItem({ "HUD Marketplace" }, com.olzhasstik.madplus.R.drawable.ui_apps, route = "hudMarket"),
    MoreItem({ it.uploadTelemetry }, com.olzhasstik.madplus.R.drawable.ui_upload),
).filter { it.route != "hudMarket" || com.olzhasstik.madplus.MadPlusVpnService.FEATURE_HUD_MARKETPLACE }

private val accountItems = listOf(
    MoreItem({ "Profile" }, com.olzhasstik.madplus.R.drawable.ui_user, route = "accounts"),
    MoreItem({ it.settings }, com.olzhasstik.madplus.R.drawable.ui_settings, route = "settings"),
)


private val developerItems = listOf(
    MoreItem({ "Developer Settings" }, com.olzhasstik.madplus.R.drawable.ui_code, route = "developerSettings"),
)

private val infoItems = listOf(
    MoreItem({ it.helpSupport }, com.olzhasstik.madplus.R.drawable.ui_help, externalUrl = "https://discord.gg/Rnk45eE5mb"),
    MoreItem({ it.aboutMadPlus }, com.olzhasstik.madplus.R.drawable.ui_info, route = "about"),
)

@Composable
fun MoreScreen(onItemClick: (String?) -> Unit = {}) {
    HubPage {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MoreSection(items = exploreItems, onItemClick = onItemClick)
            MoreSection(items = accountItems, onItemClick = onItemClick)
            MoreSection(items = developerItems, onItemClick = onItemClick)
            MoreSection(items = infoItems, onItemClick = onItemClick)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MoreSection(items: List<MoreItem>, onItemClick: (String?) -> Unit) {
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HubSurface)
            .border(1.dp, HubBorder, RoundedCornerShape(16.dp)),
    ) {
        items.forEachIndexed { index, item ->
            MoreRow(item, onClick = {
                val url = item.externalUrl
                if (url != null) uriHandler.openUri(url) else onItemClick(item.route)
            })
            if (index != items.lastIndex) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 52.dp)
                        .height(1.dp)
                        .background(HubBorder),
                )
            }
        }
    }
}

@Composable
private fun MoreRow(item: MoreItem, onClick: () -> Unit) {
    val strings = LocalStrings.current
    val enabled = item.route != null || item.externalUrl != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            androidx.compose.ui.res.painterResource(item.icon),
            contentDescription = null,
            tint = if (enabled) HubTextSecondary else HubTextTertiary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(
            item.label(strings),
            color = if (enabled) HubTextPrimary else HubTextSecondary,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        item.badge?.let { badge ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(HubPurpleDim)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    badge,
                    color = HubPurple,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        Icon(
            Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = HubTextTertiary,
            modifier = Modifier.size(20.dp),
        )
    }
}

