package com.example.notifications

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.DynamicIslandApp
import com.example.setup.crimsonSwitchColors
import com.example.system.IslandSettings
import com.example.ui.theme.CrimsonSquircleIcon
import com.example.ui.theme.IslandColors
import com.example.ui.theme.MockupScreenHeader
import com.example.ui.theme.ObsidianCrimsonBackground
import com.example.ui.theme.ObsidianGlassCard
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NotificationHistoryScreen(
    app: DynamicIslandApp,
    onBack: () -> Unit
) {
    val history by app.database.notificationDao().observeAll().collectAsState(initial = emptyList())
    val rules by app.database.appRuleDao().observeAll().collectAsState(initial = emptyList())
    val settings by app.settingsRepository.settingsFlow.collectAsState(initial = IslandSettings())
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    val expandedApps = remember { mutableStateMapOf<String, Boolean>() }
    val expandedRuleApps = remember { mutableStateMapOf<String, Boolean>() }
    var channelRefreshTick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    val formatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    val filteredHistory = remember(history, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) history
        else history.filter {
            it.appName.contains(q, ignoreCase = true) ||
                it.title.contains(q, ignoreCase = true) ||
                it.text.contains(q, ignoreCase = true)
        }
    }
    val groupedHistory = remember(filteredHistory) {
        filteredHistory.groupBy { it.packageName }
    }

    ObsidianCrimsonBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter)
        ) {
            MockupScreenHeader(
                title = "Notifications & Rules",
                subtitle = "Inbox history & per-app island previews",
                icon = Icons.Filled.Notifications,
                onBack = onBack,
                trailingAction = {
                    if (selectedTab == 0 && history.isNotEmpty()) {
                        IconButton(
                            onClick = { scope.launch { app.database.notificationDao().clearAll() } },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(IslandColors.ObsidianCard)
                                .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
                        ) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear history", tint = Color.White)
                        }
                    }
                }
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
            ) {
                ObsidianGlassCard(cornerRadius = 24.dp, contentPadding = PaddingValues(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("History (${history.size})", "App Rules (${rules.size})").forEachIndexed { idx, label ->
                            val active = selectedTab == idx
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .clip(CircleShape)
                                    .background(if (active) accent.copy(alpha = 0.24f) else Color.Transparent)
                                    .then(if (active) Modifier.border(1.dp, accent.copy(alpha = 0.72f), CircleShape) else Modifier)
                                    .clickable { selectedTab = idx }
                            ) {
                                Text(
                                    label,
                                    color = if (active) Color.White else IslandColors.TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (selectedTab == 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search inbox...", color = IslandColors.TextSecondary, fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = accent) },
                            singleLine = true,
                            shape = CircleShape,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = IslandColors.ObsidianCardElevated,
                                unfocusedContainerColor = IslandColors.ObsidianCard,
                                focusedBorderColor = accent.copy(alpha = 0.72f),
                                unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(44.dp)
                                .clip(CircleShape)
                                .background(if (settings.notifInboxGrouped) accent.copy(alpha = 0.24f) else IslandColors.ObsidianCard)
                                .border(1.dp, if (settings.notifInboxGrouped) accent else Color.White.copy(alpha = 0.14f), CircleShape)
                                .clickable {
                                    app.soundManager.playTap()
                                    scope.launch { app.settingsRepository.update { it.copy(notifInboxGrouped = !it.notifInboxGrouped) } }
                                }
                                .padding(horizontal = 12.dp)
                        ) {
                            Text(
                                text = if (settings.notifInboxGrouped) "Grouped" else "All",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    if (filteredHistory.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CrimsonSquircleIcon(icon = Icons.Filled.NotificationsNone, size = 56.dp, iconSize = 26.dp)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    if (searchQuery.isBlank()) "No notification previews captured yet" else "No matching notifications",
                                    color = Color.White,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    } else if (settings.notifInboxGrouped) {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            groupedHistory.forEach { (pkg, appItems) ->
                                val first = appItems.first()
                                val expanded = expandedApps[pkg] == true || searchQuery.isNotBlank()
                                item(key = "grp_$pkg") {
                                    ObsidianGlassCard(onClick = { expandedApps[pkg] = !expanded }) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${first.appName.ifBlank { pkg }} (${appItems.size})",
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = accent,
                                                    fontSize = 14.sp
                                                )
                                                if (!expanded) {
                                                    Text(first.title, color = Color.White, fontSize = 13.sp, maxLines = 1)
                                                }
                                            }
                                            Icon(
                                                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                                contentDescription = null,
                                                tint = IslandColors.TextSecondary
                                            )
                                        }
                                        if (expanded) {
                                            Spacer(Modifier.height(8.dp))
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                appItems.forEach { item ->
                                                    val otp = OtpExtractor.extract(item.title, item.text)
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(Color.White.copy(alpha = 0.05f))
                                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                                    ) {
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.SpaceBetween
                                                            ) {
                                                                Text(item.title, color = Color.White, fontWeight = FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                                                Spacer(Modifier.width(8.dp))
                                                                Text(formatter.format(Date(item.timestamp)), color = IslandColors.TextTertiary, fontSize = 11.sp)
                                                            }
                                                             if (item.text.isNotBlank()) {
                                                                 Text(item.text, color = IslandColors.TextSecondary, fontSize = 12.sp)
                                                             }
                                                             if (item.statusBadge.isNotBlank()) {
                                                                 Spacer(Modifier.height(4.dp))
                                                                 Box(
                                                                     modifier = Modifier
                                                                         .clip(CircleShape)
                                                                         .background(accent.copy(alpha = 0.20f))
                                                                         .border(0.75.dp, accent.copy(alpha = 0.55f), CircleShape)
                                                                         .padding(horizontal = 8.dp, vertical = 2.dp)
                                                                 ) {
                                                                     Text(item.statusBadge, color = accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                                                 }
                                                             }
                                                         }
                                                         if (otp != null) {
                                                             Spacer(Modifier.width(8.dp))
                                                             Row(
                                                                 verticalAlignment = Alignment.CenterVertically,
                                                                 modifier = Modifier
                                                                     .clip(CircleShape)
                                                                     .background(accent.copy(alpha = 0.24f))
                                                                     .clickable {
                                                                         app.soundManager.playCopy()
                                                                         app.clipboardMonitor.copySensitiveOtp(otp)
                                                                         Toast.makeText(context, "Copied OTP (clears in 60s)", Toast.LENGTH_SHORT).show()
                                                                     }
                                                                     .padding(horizontal = 10.dp, vertical = 6.dp)
                                                             ) {
                                                                 Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                                                                 Spacer(Modifier.width(4.dp))
                                                                 Text(otp, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                             }
                                                         }
                                                     }
                                                 }
                                             }
                                         }
                                     }
                                 }
                             }
                         }
                     } else {
                         LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                             items(filteredHistory, key = { it.id }) { item ->
                                 val otp = OtpExtractor.extract(item.title, item.text)
                                 ObsidianGlassCard {
                                     Row(
                                         modifier = Modifier.fillMaxWidth(),
                                         horizontalArrangement = Arrangement.SpaceBetween
                                     ) {
                                         Text(item.appName, fontWeight = FontWeight.SemiBold, color = accent, fontSize = 13.sp)
                                         Text(formatter.format(Date(item.timestamp)), color = IslandColors.TextTertiary, fontSize = 11.sp)
                                     }
                                     Spacer(Modifier.height(4.dp))
                                     Row(verticalAlignment = Alignment.CenterVertically) {
                                         Column(modifier = Modifier.weight(1f)) {
                                             Text(item.title, color = Color.White, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                             if (item.text.isNotBlank()) {
                                                 Text(item.text, color = IslandColors.TextSecondary, fontSize = 12.sp)
                                             }
                                             if (item.statusBadge.isNotBlank()) {
                                                 Spacer(Modifier.height(4.dp))
                                                 Box(
                                                     modifier = Modifier
                                                         .clip(CircleShape)
                                                         .background(accent.copy(alpha = 0.20f))
                                                         .border(0.75.dp, accent.copy(alpha = 0.55f), CircleShape)
                                                         .padding(horizontal = 8.dp, vertical = 2.dp)
                                                 ) {
                                                     Text(item.statusBadge, color = accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                                 }
                                             }
                                         }
                                         if (otp != null) {
                                             Spacer(Modifier.width(8.dp))
                                             Row(
                                                 verticalAlignment = Alignment.CenterVertically,
                                                 modifier = Modifier
                                                     .clip(CircleShape)
                                                     .background(accent.copy(alpha = 0.24f))
                                                     .clickable {
                                                         app.soundManager.playCopy()
                                                         app.clipboardMonitor.copySensitiveOtp(otp)
                                                         Toast.makeText(context, "Copied OTP (clears in 60s)", Toast.LENGTH_SHORT).show()
                                                     }
                                                     .padding(horizontal = 10.dp, vertical = 6.dp)
                                             ) {
                                                 Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                                                 Spacer(Modifier.width(4.dp))
                                                 Text(otp, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                             }
                                         }
                                     }
                                 }
                             }
                         }
                     }
                 } else {
                     Row(
                         modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                         horizontalArrangement = Arrangement.SpaceBetween,
                         verticalAlignment = Alignment.CenterVertically
                     ) {
                         Text("Tap an app to mute individual channels", color = IslandColors.TextSecondary, fontSize = 12.sp)
                         Row(
                             verticalAlignment = Alignment.CenterVertically,
                             modifier = Modifier
                                 .clip(CircleShape)
                                 .background(accent.copy(alpha = 0.20f))
                                 .border(0.85.dp, accent.copy(alpha = 0.60f), CircleShape)
                                 .clickable {
                                     app.soundManager.playTap()
                                     NotificationActionBridge.requestRebind(context)
                                     channelRefreshTick++
                                     Toast.makeText(context, "Rebinding notification listener…", Toast.LENGTH_SHORT).show()
                                 }
                                 .padding(horizontal = 10.dp, vertical = 6.dp)
                                 .testTag("rules_rebind_listener_btn")
                         ) {
                             Icon(Icons.Filled.Refresh, contentDescription = "Rebind listener", tint = accent, modifier = Modifier.size(14.dp))
                             Spacer(Modifier.width(4.dp))
                             Text("Rebind listener", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                         }
                     }
                     if (rules.isEmpty()) {
                         Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                             Text("Per-app preview rules appear here as apps post notifications.", color = IslandColors.TextSecondary)
                         }
                     } else {
                         LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                             items(rules, key = { it.packageName }) { rule ->
                                 val isExpanded = expandedRuleApps[rule.packageName] == true
                                 val channelRules by app.database.channelRuleDao()
                                     .observeForPackage(rule.packageName)
                                     .collectAsState(initial = emptyList())
                                 val mutedMap = remember(channelRules) {
                                     channelRules.associate { it.compoundKey to it.muted }
                                 }
                                 val channels = remember(rule.packageName, isExpanded, channelRefreshTick) {
                                     if (isExpanded) NotificationActionBridge.getChannelsForPackage(rule.packageName) else emptyList()
                                 }

                                 ObsidianGlassCard(
                                     contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                     onClick = { expandedRuleApps[rule.packageName] = !isExpanded }
                                 ) {
                                     Row(verticalAlignment = Alignment.CenterVertically) {
                                         Column(modifier = Modifier.weight(1f)) {
                                             Text(rule.appName, color = Color.White, fontWeight = FontWeight.SemiBold)
                                             Text(rule.packageName, color = IslandColors.TextTertiary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                         }
                                         Icon(
                                             imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                             contentDescription = if (isExpanded) "Collapse channels" else "Expand channels",
                                             tint = IslandColors.TextSecondary,
                                             modifier = Modifier.padding(end = 6.dp)
                                         )
                                         Switch(
                                             checked = rule.allowIslandPreview,
                                             onCheckedChange = { allowed ->
                                                 app.soundManager.playToggle(allowed)
                                                 scope.launch {
                                                     app.database.appRuleDao().setIslandPreviewAllowed(rule.packageName, allowed)
                                                 }
                                             },
                                             colors = crimsonSwitchColors()
                                         )
                                     }

                                     if (isExpanded) {
                                         Spacer(Modifier.height(8.dp))
                                         if (channels.isEmpty()) {
                                             val fallbackKey = "${rule.packageName}|"
                                             val fallbackMuted = mutedMap[fallbackKey] == true
                                             Row(
                                                 verticalAlignment = Alignment.CenterVertically,
                                                 modifier = Modifier
                                                     .fillMaxWidth()
                                                     .clip(RoundedCornerShape(10.dp))
                                                     .background(Color.White.copy(alpha = 0.05f))
                                                     .padding(horizontal = 10.dp, vertical = 6.dp)
                                             ) {
                                                 Column(modifier = Modifier.weight(1f)) {
                                                     Text("All notifications from this app", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                                     Text("No individual channels exposed by system", color = IslandColors.TextTertiary, fontSize = 10.sp)
                                                 }
                                                 Switch(
                                                     checked = fallbackMuted,
                                                     onCheckedChange = { mute ->
                                                         app.soundManager.playToggle(!mute)
                                                         scope.launch {
                                                             app.database.channelRuleDao().upsert(
                                                                 ChannelRuleEntity(
                                                                     compoundKey = fallbackKey,
                                                                     packageName = rule.packageName,
                                                                     channelId = "",
                                                                     channelName = "All notifications from this app",
                                                                     muted = mute,
                                                                     mutedAt = if (mute) System.currentTimeMillis() else 0L
                                                                 )
                                                             )
                                                         }
                                                     },
                                                     colors = crimsonSwitchColors()
                                                 )
                                             }
                                         } else {
                                             if (channels.size == 1) {
                                                 Text(
                                                     text = "Single channel — muting silences this app in the island",
                                                     color = IslandColors.AccentAmber,
                                                     fontSize = 10.5.sp,
                                                     modifier = Modifier.padding(bottom = 4.dp)
                                                 )
                                             }
                                             Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                 channels.forEach { ch ->
                                                     val isMuted = mutedMap[ch.compoundKey] == true
                                                     Row(
                                                         verticalAlignment = Alignment.CenterVertically,
                                                         modifier = Modifier
                                                             .fillMaxWidth()
                                                             .clip(RoundedCornerShape(10.dp))
                                                             .background(Color.White.copy(alpha = 0.05f))
                                                             .padding(horizontal = 10.dp, vertical = 6.dp)
                                                     ) {
                                                         Column(modifier = Modifier.weight(1f)) {
                                                             Text(
                                                                 text = ch.channelName,
                                                                 color = Color.White,
                                                                 fontSize = 12.5.sp,
                                                                 fontWeight = FontWeight.Medium,
                                                                 maxLines = 1,
                                                                 overflow = TextOverflow.Ellipsis
                                                             )
                                                             if (ch.isSystemBlocked) {
                                                                 Text(
                                                                     text = "Blocked in Android",
                                                                     color = IslandColors.AccentRed,
                                                                     fontSize = 10.sp,
                                                                     fontWeight = FontWeight.SemiBold
                                                                 )
                                                             } else {
                                                                 Text(
                                                                     text = if (isMuted) "Muted in Island" else "Channel active",
                                                                     color = IslandColors.TextTertiary,
                                                                     fontSize = 10.sp
                                                                 )
                                                             }
                                                         }
                                                         IconButton(
                                                             onClick = {
                                                                 app.soundManager.playTap()
                                                                 NotificationActionBridge.openSystemChannelSettings(context, rule.packageName, ch.channelId)
                                                             },
                                                             modifier = Modifier.size(34.dp)
                                                         ) {
                                                             Icon(
                                                                 imageVector = Icons.Filled.Settings,
                                                                 contentDescription = "Open system channel settings",
                                                                 tint = IslandColors.TextSecondary,
                                                                 modifier = Modifier.size(16.dp)
                                                             )
                                                         }
                                                         Switch(
                                                             checked = isMuted,
                                                             onCheckedChange = { mute ->
                                                                 app.soundManager.playToggle(!mute)
                                                                 scope.launch {
                                                                     app.database.channelRuleDao().upsert(
                                                                         ChannelRuleEntity(
                                                                             compoundKey = ch.compoundKey,
                                                                             packageName = rule.packageName,
                                                                             channelId = ch.channelId,
                                                                             channelName = ch.channelName,
                                                                             muted = mute,
                                                                             mutedAt = if (mute) System.currentTimeMillis() else 0L
                                                                         )
                                                                     )
                                                                 }
                                                             },
                                                             colors = crimsonSwitchColors()
                                                         )
                                                     }
                                                 }
                                             }
                                         }
                                     }
                                 }
                             }
                         }
                     }
                 }
             }
         }
     }
 }
