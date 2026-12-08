package com.example.island

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.view.View
import android.widget.Toast
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.animation.animateColorAsState
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.example.DynamicIslandApp
import com.example.notes.NoteEntity
import com.example.notifications.OtpExtractor
import com.example.ocr.MediaProjectionPromptActivity
import com.example.search.LaunchableApp
import com.example.search.SearchResults
import com.example.system.IslandSettings
import com.example.system.QuickToggleType
import com.example.system.ScreenRecorderManager
import com.example.system.TimerEngine
import com.example.ui.theme.IslandColors
import com.example.ui.theme.MotionTokens
import com.example.vault.VaultConstants
import com.example.vault.VaultItemEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private sealed interface SearchListRow {
    data class SectionHeader(val letter: Char) : SearchListRow
    data class AppItem(val app: LaunchableApp) : SearchListRow
}

private enum class VaultFilter(val label: String) {
    ALL("All"),
    SCREENSHOTS("Screenshots"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    TRASH("Trash")
}

@Composable
private fun ModuleGlassSurface(
    accentColor: Color,
    highlighted: Boolean = false,
    useGlass: Boolean = true,
    shape: Shape = RoundedCornerShape(16.dp),
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val bgBrush = when {
        highlighted -> Brush.linearGradient(
            colors = listOf(accentColor.copy(alpha = 0.28f), Color(0x1EFFFFFF), accentColor.copy(alpha = 0.14f))
        )
        !useGlass -> Brush.verticalGradient(colors = listOf(Color(0xFF1F222A), Color(0xFF15171F)))
        else -> Brush.linearGradient(
            colors = listOf(Color(0x1EFFFFFF), Color(0x140E111B), accentColor.copy(alpha = 0.10f))
        )
    }
    val borderBrush = Brush.linearGradient(
        colors = if (highlighted) {
            listOf(Color.White.copy(alpha = 0.56f), accentColor.copy(alpha = 0.86f))
        } else {
            listOf(Color.White.copy(alpha = 0.28f), accentColor.copy(alpha = 0.26f), Color.White.copy(alpha = 0.08f))
        }
    )
    Box(
        modifier = modifier
            .clip(shape)
            .background(bgBrush)
            .border(0.85.dp, borderBrush, shape),
        content = content
    )
}

@Composable
private fun ModuleGlassCapsule(
    text: String,
    icon: ImageVector? = null,
    accentColor: Color,
    active: Boolean = false,
    heightDp: Dp = 32.dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bgBrush = if (active) {
        Brush.radialGradient(colors = listOf(accentColor.copy(alpha = 0.44f), accentColor.copy(alpha = 0.20f)))
    } else {
        Brush.verticalGradient(colors = listOf(Color(0x22FFFFFF), Color(0x140E111B)))
    }
    val borderBrush = Brush.linearGradient(
        colors = if (active) {
            listOf(Color.White.copy(alpha = 0.56f), accentColor.copy(alpha = 0.84f))
        } else {
            listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.10f))
        }
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .height(heightDp)
            .clip(CircleShape)
            .background(bgBrush)
            .border(0.85.dp, borderBrush, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) Color.White else accentColor,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Rebuilt Liquid Glass Spotlight Search Panel (Round 7 Follow-up #6):
 * - Width-leads-height Spotlight capsule entrance with delayed field fade at handover
 * - Pinned + Recent glass chip strip preserved cleanly at top
 * - Newly structured Spotlight body: grouped/search results cards, action orbs, A-Z index rail & dock footer
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchIslandPanel(
    app: DynamicIslandApp,
    accentColor: Color,
    useGlass: Boolean = true,
    onCollapse: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf(SearchResults()) }
    var installedApps by remember { mutableStateOf<List<LaunchableApp>>(emptyList()) }
    var clipPreviewText by remember { mutableStateOf<String?>(null) }
    val recentPackageHistory = remember { mutableStateListOf<String>() }
    val appsCatalogVersion by app.searchEngine.appsVersion.collectAsState()
    val settings by app.settingsRepository.settingsState.collectAsState()
    val scrollState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val hostContext = LocalContext.current
    var scrubbedIndexLetter by remember { mutableStateOf<Char?>(null) }

    val capsuleScaleAnim = remember { Animatable(0.38f) }
    val inputOpacityAnim = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        app.islandController.setKeyboardFocusNeeded(true)
        clipPreviewText = runCatching {
            val cm = hostContext.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(hostContext)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
        launch { capsuleScaleAnim.animateTo(1f, animationSpec = tween(durationMillis = 165)) }
        launch {
            delay(85L)
            inputOpacityAnim.animateTo(1f, animationSpec = tween(durationMillis = 95))
        }
    }
    LaunchedEffect(appsCatalogVersion) {
        installedApps = app.searchEngine.getInstalledApps()
    }
    LaunchedEffect(searchQuery, appsCatalogVersion) {
        if (searchQuery.isNotEmpty()) delay(100L)
        searchResults = app.searchEngine.search(searchQuery)
    }

    val recordLaunchedPkg: (String) -> Unit = { pkg ->
        recentPackageHistory.remove(pkg)
        recentPackageHistory.add(0, pkg)
        if (recentPackageHistory.size > 6) recentPackageHistory.removeAt(recentPackageHistory.lastIndex)
    }

    var isFloatingSidebarOpen by remember { mutableStateOf(false) }
    val floatingPkgs = settings.floatingAppPackages
    val floatingSet = remember(floatingPkgs) { floatingPkgs.toSet() }
    val onToggleFloatingApp: (String) -> Unit = { pkg ->
        coroutineScope.launch {
            app.settingsRepository.update { current ->
                current.copy(floatingAppPackages = toggleFloatingAppPackage(current.floatingAppPackages, pkg))
            }
        }
    }

    val executeLaunch: (LaunchableApp, Boolean) -> Unit = { target, forceFloating ->
        recordLaunchedPkg(target.packageName)
        if (shouldLaunchAppFloating(target.packageName, settings, forceFloating)) {
            app.soundManager.playExpand()
            val launchResult = app.floatingWindowManager.launchAppInFloatingWindow(target.packageName)
            app.islandController.showTransientBanner("Floating: ${launchResult.pathUsed.title}")
        } else {
            app.soundManager.playTap()
            app.searchEngine.launchApp(target.packageName)
        }
        onCollapse()
    }

    val pinnedPkgs = settings.pinnedAppPackages
    val pinnedSet = remember(pinnedPkgs) { pinnedPkgs.toSet() }
    val appsLookup = remember(installedApps, searchResults.apps) {
        (installedApps + searchResults.apps).associateBy { it.packageName }
    }
    val pinnedApps = remember(appsLookup, pinnedPkgs, searchQuery) {
        val ordered = pinnedPkgs.mapNotNull { appsLookup[it] }
        val q = searchQuery.trim()
        if (q.isEmpty()) ordered else ordered.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }
    val recentApps = remember(appsLookup, recentPackageHistory.toList(), pinnedSet, installedApps, searchQuery) {
        val q = searchQuery.trim()
        val entries = recentPackageHistory.filter { it !in pinnedSet }.mapNotNull { appsLookup[it] }.toMutableList()
        if (entries.isEmpty() && q.isEmpty()) {
            entries.addAll(installedApps.filter { it.packageName !in pinnedSet }.take(4))
        }
        if (q.isEmpty()) entries else entries.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }

    val isQueryActive = searchQuery.isNotBlank()
    val visibleApps = remember(searchResults.apps, isQueryActive) {
        if (isQueryActive) searchResults.apps.take(4) else searchResults.apps
    }

    val (indexedRows, indexPositions, indexLetters) = remember(visibleApps, isQueryActive) {
        val rows = mutableListOf<SearchListRow>()
        val positions = mutableMapOf<Char, Int>()
        val letters = mutableListOf<Char>()
        if (isQueryActive) {
            visibleApps.forEach { rows.add(SearchListRow.AppItem(it)) }
        } else {
            val grouped = visibleApps.groupBy { it.sectionLetter }
            val orderedKeys = grouped.keys.sortedWith(compareBy<Char> { it == '#' }.thenBy { it })
            orderedKeys.forEach { letter ->
                positions[letter] = rows.size
                letters.add(letter)
                rows.add(SearchListRow.SectionHeader(letter))
                grouped[letter].orEmpty().forEach { rows.add(SearchListRow.AppItem(it)) }
            }
        }
        Triple(rows, positions, letters)
    }

    var previousPinnedSize by remember { mutableIntStateOf(pinnedPkgs.size) }
    LaunchedEffect(pinnedPkgs.size) {
        if (pinnedPkgs.size > previousPinnedSize) scrollState.scrollToItem(0)
        previousPinnedSize = pinnedPkgs.size
    }

    val onTogglePin: (String) -> Unit = { pkg ->
        app.soundManager.playToggle(isOn = pkg !in pinnedSet)
        coroutineScope.launch {
            app.settingsRepository.update { cur ->
                val updated = if (pkg in cur.pinnedAppPackages) {
                    cur.pinnedAppPackages.filterNot { it == pkg }
                } else {
                    (cur.pinnedAppPackages + pkg).take(12)
                }
                cur.copy(pinnedAppPackages = updated)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 152.dp, max = 216.dp)
            .drawBehind {
                if (useGlass) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accentColor.copy(alpha = 0.15f), Color.Transparent),
                            center = Offset(size.width * 0.24f, 16f),
                            radius = size.width * 0.45f
                        ),
                        center = Offset(size.width * 0.24f, 16f),
                        radius = size.width * 0.45f
                    )
                }
            }
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        SpotlightQueryCapsule(
            query = searchQuery,
            mathResult = searchResults.inlineMathResult,
            clipboardSnippet = clipPreviewText,
            accentColor = accentColor,
            useGlass = useGlass,
            widthScale = capsuleScaleAnim.value,
            contentOpacity = inputOpacityAnim.value,
            onQueryChanged = { searchQuery = it },
            onFocusInput = { app.islandController.setKeyboardFocusNeeded(true) },
            onSubmitWeb = {
                app.soundManager.playSearchOpen()
                app.searchEngine.launchWebSearch(searchQuery, preferFloating = false)
                onCollapse()
            },
            onCopyMath = { value ->
                app.soundManager.playTap()
                app.clipboardMonitor.copyToClipboard(value)
                app.islandController.showTransientBanner("Copied $value")
            },
            onPasteSnippet = { snippet ->
                app.soundManager.playTap()
                searchQuery = snippet.take(48)
            }
        )

        searchResults.conversionResult?.let { conv ->
            Spacer(Modifier.height(5.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(accentColor.copy(alpha = if (useGlass) 0.22f else 0.16f))
                    .border(0.75.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                    .clickable {
                        app.soundManager.playTap()
                        app.clipboardMonitor.copyToClipboard(conv.copyValue)
                        app.islandController.showTransientBanner("Copied ${conv.copyValue}")
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("island_search_conversion_pill")
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${conv.category} • ${conv.expressionLabel}",
                        color = accentColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (conv.detailHint != null) "${conv.formattedValue} (${conv.detailHint})" else conv.formattedValue,
                        color = IslandColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = "Copy ${conv.formattedValue}",
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        if (settings.floatingEnabled || pinnedApps.isNotEmpty() || recentApps.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .horizontalScroll(rememberScrollState())
                    .testTag("search_pinned_section")
            ) {
                if (settings.floatingEnabled) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (isFloatingSidebarOpen) accentColor else accentColor.copy(alpha = 0.22f)
                            )
                            .clickable {
                                app.soundManager.playTap()
                                isFloatingSidebarOpen = !isFloatingSidebarOpen
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("search_floating_sidebar_toggle")
                    ) {
                        val badge = if (floatingPkgs.isNotEmpty()) " ${floatingPkgs.size}" else ""
                        Text(
                            text = "FLOAT$badge",
                            color = if (isFloatingSidebarOpen) Color.Black else accentColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
                if (pinnedApps.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.20f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("PINNED", color = accentColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    pinnedApps.forEach { pinned ->
                        SearchQuickGlassChip(
                            launchApp = pinned,
                            accentColor = accentColor,
                            isPinned = true,
                            onTap = { executeLaunch(pinned, false) },
                            onLongPress = { executeLaunch(pinned, true) },
                            onUnpin = { onTogglePin(pinned.packageName) },
                            modifier = Modifier.testTag("search_pinned_chip_${pinned.packageName}")
                        )
                    }
                }
                if (recentApps.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (recentPackageHistory.isNotEmpty()) "RECENT" else "QUICK",
                            color = IslandColors.TextSecondary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    recentApps.forEach { recent ->
                        SearchQuickGlassChip(
                            launchApp = recent,
                            accentColor = accentColor,
                            isPinned = false,
                            onTap = { executeLaunch(recent, false) },
                            onLongPress = { executeLaunch(recent, true) },
                            onUnpin = null,
                            modifier = Modifier.testTag("search_recent_chip_${recent.packageName}")
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        if (isFloatingSidebarOpen && settings.floatingEnabled) {
            FloatingAppsPickerSidebar(
                apps = installedApps,
                floatingPackages = floatingPkgs,
                floatingSet = floatingSet,
                accentColor = accentColor,
                onTogglePackage = onToggleFloatingApp,
                onLaunchFloating = { target -> executeLaunch(target, false) },
                onClose = { isFloatingSidebarOpen = false },
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
        } else {
            SpotlightBodyDeck(
                modifier = Modifier.fillMaxWidth().weight(1f),
                isQueryActive = isQueryActive,
                query = searchQuery,
                searchResults = searchResults,
                indexedRows = indexedRows,
                indexPositions = indexPositions,
                indexLetters = indexLetters,
                pinnedSet = pinnedSet,
                floatingEnabled = settings.floatingEnabled,
                accentColor = accentColor,
                useGlass = useGlass,
                listState = scrollState,
                activeIndexLetter = scrubbedIndexLetter,
                onScrubLetterChanged = { letter ->
                    scrubbedIndexLetter = letter
                    if (letter != null) {
                        val targetRow = indexPositions[letter] ?: 0
                        coroutineScope.launch { scrollState.scrollToItem(targetRow) }
                    }
                },
                onLaunchWebSearch = {
                    app.soundManager.playSearchOpen()
                    app.searchEngine.launchWebSearch(searchQuery, preferFloating = false)
                    onCollapse()
                },
                onLaunchApp = { target, forceFloat -> executeLaunch(target, forceFloat) },
                onTogglePin = onTogglePin,
                onCopyNote = { note ->
                    app.soundManager.playTap()
                    app.clipboardMonitor.copyToClipboard(note.content)
                    app.islandController.showTransientBanner("Copied note")
                }
            )
        }

        Spacer(Modifier.height(3.dp))

        SpotlightDockFooter(
            isQueryActive = isQueryActive,
            matchCount = searchResults.apps.size + searchResults.notes.size + searchResults.contacts.size,
            totalAppsCount = installedApps.size,
            pinnedCount = pinnedApps.size,
            accentColor = accentColor
        )
    }
}

@Composable
private fun SpotlightQueryCapsule(
    query: String,
    mathResult: String?,
    clipboardSnippet: String?,
    accentColor: Color,
    useGlass: Boolean,
    widthScale: Float,
    contentOpacity: Float,
    onQueryChanged: (String) -> Unit,
    onFocusInput: () -> Unit,
    onSubmitWeb: () -> Unit,
    onCopyMath: (String) -> Unit,
    onPasteSnippet: (String) -> Unit
) {
    val capsuleFill = if (!useGlass) {
        Brush.verticalGradient(listOf(Color(0xFF21242E), Color(0xFF161822)))
    } else {
        Brush.linearGradient(listOf(Color(0x2AFFFFFF), Color(0x160E111B), accentColor.copy(alpha = 0.16f)))
    }
    val capsuleBorder = Brush.linearGradient(
        listOf(Color.White.copy(alpha = 0.48f), accentColor.copy(alpha = 0.64f), Color.White.copy(alpha = 0.14f))
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .graphicsLayer {
                scaleX = widthScale
                transformOrigin = TransformOrigin(0.5f, 0.5f)
            }
            .clip(CircleShape)
            .background(capsuleFill)
            .border(0.9.dp, capsuleBorder, CircleShape)
            .padding(horizontal = 8.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(21.dp)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(accentColor.copy(alpha = 0.48f), accentColor.copy(alpha = 0.18f))))
                .border(0.65.dp, accentColor.copy(alpha = 0.72f), CircleShape)
        ) {
            Icon(Icons.Filled.Search, contentDescription = "Search", tint = Color.White, modifier = Modifier.size(12.dp))
        }
        Spacer(Modifier.width(7.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .graphicsLayer { alpha = contentOpacity }
        ) {
            Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search apps, math, notes…",
                        color = IslandColors.TextTertiary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChanged,
                    singleLine = true,
                    textStyle = TextStyle(color = IslandColors.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(accentColor),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmitWeb() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) onFocusInput() }
                        .testTag("island_search_input")
                )
            }

            if (mathResult != null) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.30f))
                        .border(0.75.dp, accentColor.copy(alpha = 0.74f), CircleShape)
                        .clickable { onCopyMath(mathResult) }
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("= $mathResult", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(4.dp))
            } else if (query.isEmpty() && !clipboardSnippet.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .border(0.7.dp, accentColor.copy(alpha = 0.48f), CircleShape)
                        .clickable { onPasteSnippet(clipboardSnippet) }
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                        .testTag("search_paste_chip")
                ) {
                    Text("Paste", color = accentColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(4.dp))
            }

            if (query.isNotEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable { onQueryChanged("") }
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = IslandColors.TextSecondary, modifier = Modifier.size(12.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpotlightBodyDeck(
    modifier: Modifier,
    isQueryActive: Boolean,
    query: String,
    searchResults: SearchResults,
    indexedRows: List<SearchListRow>,
    indexPositions: Map<Char, Int>,
    indexLetters: List<Char>,
    pinnedSet: Set<String>,
    floatingEnabled: Boolean,
    accentColor: Color,
    useGlass: Boolean,
    listState: androidx.compose.foundation.lazy.LazyListState,
    activeIndexLetter: Char?,
    onScrubLetterChanged: (Char?) -> Unit,
    onLaunchWebSearch: () -> Unit,
    onLaunchApp: (LaunchableApp, Boolean) -> Unit,
    onTogglePin: (String) -> Unit,
    onCopyNote: (NoteEntity) -> Unit
) {
    Box(modifier = modifier) {
        AnimatedContent(
            targetState = isQueryActive,
            transitionSpec = { fadeIn(tween(130)) togetherWith fadeOut(tween(90)) },
            label = "spotlight_deck_mode"
        ) { activeSearch ->
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = if (!activeSearch && indexLetters.size > 1) 24.dp else 0.dp)
                        .testTag("search_app_opener_list")
                ) {
                    if (activeSearch) {
                        item(key = "spotlight_web_action") {
                            SpotlightWebQueryTile(
                                query = query,
                                accentColor = accentColor,
                                useGlass = useGlass,
                                onClick = onLaunchWebSearch
                            )
                        }
                        if (searchResults.apps.isEmpty() && searchResults.notes.isEmpty() && searchResults.contacts.isEmpty() && searchResults.inlineMathResult == null && searchResults.conversionResult == null) {
                            item(key = "spotlight_no_hits") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "No matches for \"$query\"",
                                        color = IslandColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    items(
                        items = indexedRows,
                        key = { entry ->
                            when (entry) {
                                is SearchListRow.SectionHeader -> "sec_${entry.letter}"
                                is SearchListRow.AppItem -> "pkg_${entry.app.packageName}"
                            }
                        }
                    ) { entry ->
                        when (entry) {
                            is SearchListRow.SectionHeader -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = entry.letter.toString(),
                                        color = accentColor,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(0.6.dp)
                                            .background(Color.White.copy(alpha = 0.12f))
                                    )
                                }
                            }
                            is SearchListRow.AppItem -> {
                                val targetApp = entry.app
                                SpotlightLauncherRow(
                                    launchApp = targetApp,
                                    isPinned = targetApp.packageName in pinnedSet,
                                    floatingEnabled = floatingEnabled,
                                    accentColor = accentColor,
                                    useGlass = useGlass,
                                    onTap = { onLaunchApp(targetApp, false) },
                                    onLongPress = { onLaunchApp(targetApp, true) },
                                    onFloatTap = { onLaunchApp(targetApp, true) },
                                    onPinTap = { onTogglePin(targetApp.packageName) }
                                )
                            }
                        }
                    }

                    if (searchResults.notes.isNotEmpty()) {
                        items(searchResults.notes.take(2), key = { "hit_note_${it.id}" }) { note ->
                            ModuleGlassSurface(
                                accentColor = IslandColors.AccentLime,
                                useGlass = useGlass,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onCopyNote(note) }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(IslandColors.AccentLime)
                                    )
                                    Text(
                                        text = "Note · ${note.title}",
                                        color = IslandColors.TextPrimary,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text("Copy", color = IslandColors.AccentLime, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    if (searchResults.contacts.isNotEmpty()) {
                        items(searchResults.contacts.take(2), key = { "hit_contact_${it.name}_${it.phone}" }) { contact ->
                            ModuleGlassSurface(
                                accentColor = accentColor,
                                useGlass = useGlass,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(contact.name, color = IslandColors.TextPrimary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(contact.phone, color = accentColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                if (!activeSearch && indexLetters.size > 1 && indexPositions.isNotEmpty()) {
                    SpotlightIndexRail(
                        letters = indexLetters,
                        activeLetter = activeIndexLetter,
                        accentColor = accentColor,
                        onScrub = onScrubLetterChanged,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 1.dp)
                    )
                }

                if (activeIndexLetter != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(40.dp)
                            .drawBehind {
                                drawCircle(
                                    brush = Brush.radialGradient(listOf(accentColor.copy(alpha = 0.52f), Color.Transparent)),
                                    radius = size.minDimension * 0.74f
                                )
                            }
                            .clip(CircleShape)
                            .background(accentColor)
                    ) {
                        Text(
                            text = activeIndexLetter.toString(),
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotlightWebQueryTile(
    query: String,
    accentColor: Color,
    useGlass: Boolean,
    onClick: () -> Unit
) {
    ModuleGlassSurface(
        accentColor = accentColor,
        highlighted = true,
        useGlass = useGlass,
        shape = RoundedCornerShape(13.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("search_google_row")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.30f))
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Google Search", tint = Color.White, modifier = Modifier.size(13.dp))
            }
            Text(
                text = "Google \"$query\"",
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text("Web", color = accentColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpotlightLauncherRow(
    launchApp: LaunchableApp,
    isPinned: Boolean,
    floatingEnabled: Boolean,
    accentColor: Color,
    useGlass: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onFloatTap: () -> Unit,
    onPinTap: () -> Unit
) {
    ModuleGlassSurface(
        accentColor = accentColor,
        highlighted = isPinned,
        useGlass = useGlass,
        shape = RoundedCornerShape(13.dp),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .testTag("search_app_row_${launchApp.packageName}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .border(
                        0.75.dp,
                        if (isPinned) accentColor.copy(alpha = 0.74f) else Color.White.copy(alpha = 0.22f),
                        CircleShape
                    )
            ) {
                val bmp = launchApp.iconBitmap
                if (bmp != null) {
                    Image(bitmap = bmp, contentDescription = launchApp.label, modifier = Modifier.size(22.dp).clip(CircleShape))
                } else {
                    Text(launchApp.label.take(1).uppercase(), color = accentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = launchApp.label,
                color = IslandColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (floatingEnabled) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable(onClick = onFloatTap)
                        .testTag("search_float_${launchApp.packageName}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Open ${launchApp.label} in floating window",
                        tint = accentColor,
                        modifier = Modifier.size(12.dp)
                    )
                }
                Spacer(Modifier.width(4.dp))
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (isPinned) accentColor.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.12f))
                    .clickable(onClick = onPinTap)
                    .testTag("search_pin_${launchApp.packageName}")
            ) {
                Icon(
                    imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = if (isPinned) "Unpin ${launchApp.label}" else "Pin ${launchApp.label}",
                    tint = if (isPinned) accentColor else IslandColors.TextSecondary,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

@Composable
private fun SpotlightIndexRail(
    letters: List<Char>,
    activeLetter: Char?,
    accentColor: Color,
    onScrub: (Char?) -> Unit,
    modifier: Modifier = Modifier
) {
    var railHeightPx by remember { mutableFloatStateOf(1f) }
    val selectAtY: (Float) -> Unit = { yPos ->
        val fraction = (yPos / railHeightPx).coerceIn(0f, 0.999f)
        val index = (fraction * letters.size).toInt().coerceIn(0, letters.lastIndex)
        val picked = letters[index]
        if (activeLetter != picked) onScrub(picked)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly,
        modifier = modifier
            .width(20.dp)
            .fillMaxHeight()
            .clip(CircleShape)
            .background(accentColor.copy(alpha = 0.16f))
            .border(0.75.dp, accentColor.copy(alpha = 0.44f), CircleShape)
            .onSizeChanged { railHeightPx = it.height.toFloat().coerceAtLeast(1f) }
            .pointerInput(letters) {
                detectVerticalDragGestures(
                    onDragStart = { offset -> selectAtY(offset.y) },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        selectAtY(change.position.y)
                    },
                    onDragEnd = { onScrub(null) },
                    onDragCancel = { onScrub(null) }
                )
            }
            .padding(vertical = 3.dp)
            .testTag("search_az_strip")
    ) {
        val visibleLetters = if (letters.size <= 7) {
            letters
        } else {
            val stride = (letters.size / 6).coerceAtLeast(2)
            letters.filterIndexed { i, _ -> i % stride == 0 || i == letters.lastIndex }.take(7)
        }
        visibleLetters.forEach { ch ->
            Text(
                text = ch.toString(),
                fontSize = 10.sp,
                fontWeight = if (activeLetter == ch) FontWeight.Bold else FontWeight.Medium,
                color = if (activeLetter == ch) Color.White else accentColor,
                lineHeight = 10.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SpotlightDockFooter(
    isQueryActive: Boolean,
    matchCount: Int,
    totalAppsCount: Int,
    pinnedCount: Int,
    accentColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .border(0.6.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .padding(horizontal = 9.dp)
            .testTag("search_bottom_status_bar")
    ) {
        Text(
            text = if (isQueryActive) {
                "$matchCount matches · Enter for Web"
            } else {
                "$totalAppsCount apps · Long-press to float"
            },
            color = IslandColors.TextSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (pinnedCount > 0) "$pinnedCount pinned" else "2+2 math",
            color = accentColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchQuickGlassChip(
    launchApp: LaunchableApp,
    accentColor: Color,
    isPinned: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onUnpin: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .height(24.dp)
            .clip(CircleShape)
            .background(
                if (isPinned) {
                    Brush.horizontalGradient(listOf(Color(0x26FFFFFF), accentColor.copy(alpha = 0.16f)))
                } else {
                    Brush.horizontalGradient(listOf(Color(0x1CFFFFFF), Color(0x100E111B)))
                }
            )
            .border(
                width = 0.8.dp,
                color = if (isPinned) accentColor.copy(alpha = 0.56f) else Color.White.copy(alpha = 0.22f),
                shape = CircleShape
            )
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(horizontal = 6.dp)
    ) {
        val bmp = launchApp.iconBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = launchApp.label,
                modifier = Modifier.size(14.dp).clip(CircleShape)
            )
        } else {
            Box(Modifier.size(14.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.30f)))
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = launchApp.label,
            color = IslandColors.TextPrimary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (onUnpin != null) {
            Spacer(Modifier.width(3.dp))
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Unpin ${launchApp.label}",
                tint = IslandColors.TextSecondary,
                modifier = Modifier
                    .size(11.dp)
                    .clickable(onClick = onUnpin)
            )
        }
    }
}

/**
 * Rebuilt Batch-3 Liquid Glass Tools Control Center Panel (new-08-tools & new-15-control-centre):
 * - Frosted squircle 3x2 toggle grid with radial active bloom & specular rims
 * - Glowing glass Brightness & Volume slider capsules
 * - Frosted Action Capsules (Shelf Snap / OCR / Record) positioned cleanly above dock without overlap
 */
@Composable
fun ToolsIslandPanel(
    app: DynamicIslandApp,
    settings: IslandSettings,
    accentColor: Color,
    isScreenRecording: Boolean = false,
    useGlass: Boolean = true,
    onHaptic: () -> Unit,
    onCollapse: () -> Unit
) {
    val toggleState by app.quickTogglesManager.state.collectAsState()
    val context = LocalContext.current
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val maxVolume = remember(audioManager) {
        (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
    }
    var currentVolume by remember {
        mutableIntStateOf(audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxVolume / 2))
    }
    var installedApps by remember { mutableStateOf<List<LaunchableApp>>(emptyList()) }

    LaunchedEffect(Unit) {
        app.quickTogglesManager.refreshSystemStates()
        currentVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: currentVolume
        installedApps = app.searchEngine.getInstalledApps()
    }

    val pinnedQuickApps = remember(installedApps, settings.pinnedAppPackages) {
        val byPkg = installedApps.associateBy { it.packageName }
        settings.pinnedAppPackages.mapNotNull { byPkg[it] }
    }

    val gridToggles = remember(settings.includedQuickToggles, settings.lockScreenActionEnabled) {
        resolveToolsGridToggles(settings.includedQuickToggles, settings.lockScreenActionEnabled)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        var tileSeq = 0
        gridToggles.chunked(3).forEach { rowItems ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                rowItems.forEach { type ->
                    val staggerIndex = tileSeq++
                    val (icon, active, onClick) = when (type) {
                        QuickToggleType.FLASHLIGHT -> Triple(Icons.Filled.FlashlightOn, toggleState.isTorchOn) {
                            onHaptic()
                            val nextOn = !toggleState.isTorchOn
                            app.soundManager.playToggle(isOn = nextOn)
                            app.quickTogglesManager.toggleFlashlight()
                            app.islandController.setFlashlightCardOpen(nextOn)
                        }
                        QuickToggleType.DND -> Triple(Icons.Filled.DoNotDisturbOn, toggleState.isDndOn) {
                            onHaptic()
                            app.soundManager.playToggle(isOn = !toggleState.isDndOn)
                            app.quickTogglesManager.toggleDoNotDisturb()
                            Unit
                        }
                        QuickToggleType.KEEP_AWAKE -> Triple(Icons.Filled.WbSunny, toggleState.isKeepAwakeOn) {
                            onHaptic()
                            val next = app.quickTogglesManager.toggleKeepAwake()
                            app.soundManager.playToggle(isOn = next)
                        }
                        QuickToggleType.BRIGHTNESS -> Triple(Icons.Filled.BrightnessHigh, toggleState.hasWriteSettingsPermission) {
                            onHaptic()
                            app.soundManager.playTap()
                            if (!toggleState.hasWriteSettingsPermission) app.quickTogglesManager.openWriteSettings()
                        }
                        QuickToggleType.WIFI -> Triple(Icons.Filled.Wifi, false) {
                            onHaptic()
                            app.soundManager.playTap()
                            app.quickTogglesManager.openWifiPanel()
                            onCollapse()
                        }
                        QuickToggleType.BLUETOOTH -> Triple(Icons.Filled.Bluetooth, false) {
                            onHaptic()
                            app.soundManager.playTap()
                            app.quickTogglesManager.openBluetoothPanel()
                            onCollapse()
                        }
                        QuickToggleType.SELECT_OCR -> Triple(Icons.Filled.SelectAll, false) {
                            onHaptic()
                            if (!settings.screenReadingEnabled) {
                                app.soundManager.playError()
                                app.islandController.showTransientBanner("Enable Screen Reading in Settings → Privacy first")
                            } else {
                                app.soundManager.playToggle(isOn = true)
                                app.islandController.setSelectMode(true)
                            }
                        }
                        QuickToggleType.VAULT_CAPTURE -> Triple(Icons.Filled.CameraAlt, false) {
                            onHaptic()
                            app.soundManager.playTap()
                            app.islandController.collapseToIdle()
                            MediaProjectionPromptActivity.launchForVaultScreenshot(context)
                        }
                        QuickToggleType.LOCK_SCREEN -> Triple(Icons.Filled.Lock, IslandService.isRunning.value) {
                            onHaptic()
                            val locked = IslandService.performLockScreenAction()
                            if (locked) {
                                app.soundManager.playTap()
                            } else {
                                app.soundManager.playError()
                                app.islandController.showTransientBanner("Lock screen needs Accessibility enabled")
                            }
                        }
                    }

                    val tileLabel = if (type == QuickToggleType.LOCK_SCREEN && !IslandService.isRunning.value) {
                        "Needs Access."
                    } else {
                        type.label
                    }
                    ToggleTile(
                        label = tileLabel,
                        icon = icon,
                        isActive = active,
                        accentColor = accentColor,
                        useGlass = useGlass,
                        staggerIndex = staggerIndex,
                        onClick = onClick,
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }

        // Quick Alert-Slider Pill: Ring | Vibrate | Silent (essential on phones without hardware slider)
        ModuleGlassSurface(
            accentColor = accentColor,
            useGlass = useGlass,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .testTag("island_tools_ringer_strip")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
            ) {
                val ringerOptions = remember {
                    listOf(
                        Triple(android.media.AudioManager.RINGER_MODE_NORMAL, "Ring", Icons.Filled.NotificationsActive),
                        Triple(android.media.AudioManager.RINGER_MODE_VIBRATE, "Vibrate", Icons.Filled.Vibration),
                        Triple(android.media.AudioManager.RINGER_MODE_SILENT, "Silent", Icons.Filled.NotificationsOff)
                    )
                }
                ringerOptions.forEach { (mode, label, icon) ->
                    val selected = toggleState.ringerMode == mode
                    val segBg by animateColorAsState(
                        targetValue = if (selected) accentColor.copy(alpha = 0.34f) else Color.Transparent,
                        animationSpec = MotionTokens.spatialFast(),
                        label = "ringer_seg_bg_$label"
                    )
                    val segFg by animateColorAsState(
                        targetValue = if (selected) Color.White else IslandColors.TextSecondary,
                        animationSpec = MotionTokens.spatialFast(),
                        label = "ringer_seg_fg_$label"
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(segBg)
                            .clickable {
                                onHaptic()
                                val applied = app.quickTogglesManager.setRingerMode(mode)
                                if (applied) {
                                    app.soundManager.playToggle(isOn = mode == android.media.AudioManager.RINGER_MODE_NORMAL)
                                } else {
                                    app.soundManager.playError()
                                    app.islandController.showTransientBanner("Allow Do Not Disturb access for Silent")
                                }
                            }
                            .testTag("island_ringer_${label.lowercase()}")
                    ) {
                        Icon(icon, contentDescription = "$label mode", tint = segFg, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = label,
                            color = segFg,
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Recessed Glass Brightness & Volume Capsule Sliders
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            // Brightness capsule
            ModuleGlassSurface(
                accentColor = accentColor,
                useGlass = useGlass,
                shape = CircleShape,
                modifier = Modifier.weight(1f).height(26.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)
                ) {
                    Icon(Icons.Filled.BrightnessHigh, contentDescription = "Brightness", tint = accentColor, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    if (toggleState.hasWriteSettingsPermission) {
                        var barWidthPx by remember { mutableFloatStateOf(1f) }
                        val frac = ((toggleState.brightness - 10f) / 245f).coerceIn(0f, 1f)
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier
                                .weight(1f)
                                .height(22.dp)
                                .onSizeChanged { barWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                                .pointerInput(Unit) {
                                    detectHorizontalDragGestures { change, _ ->
                                        change.consume()
                                        val f = (change.position.x / barWidthPx).coerceIn(0f, 1f)
                                        app.quickTogglesManager.setScreenBrightness((10 + f * 245f).toInt())
                                    }
                                }
                                .testTag("tools_brightness_slider")
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.16f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(frac.coerceAtLeast(0.06f))
                                        .clip(CircleShape)
                                        .background(Brush.horizontalGradient(listOf(accentColor, Color.White.copy(alpha = 0.90f))))
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "Brightness",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.clickable { app.soundManager.playTap(); app.quickTogglesManager.openWriteSettings() }
                        )
                    }
                    if (toggleState.isTorchOn) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Beam",
                            color = accentColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.24f))
                                .clickable {
                                    onHaptic()
                                    app.soundManager.playExpand()
                                    app.islandController.setFlashlightCardOpen(true)
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Volume capsule
            ModuleGlassSurface(
                accentColor = accentColor,
                useGlass = useGlass,
                shape = CircleShape,
                modifier = Modifier.weight(1f).height(26.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Media Volume", tint = accentColor, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    var volBarWidthPx by remember { mutableFloatStateOf(1f) }
                    val volFrac = (currentVolume.toFloat() / maxVolume.toFloat()).coerceIn(0f, 1f)
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier
                            .weight(1f)
                            .height(22.dp)
                            .onSizeChanged { volBarWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                            .pointerInput(maxVolume) {
                                detectHorizontalDragGestures { change, _ ->
                                    change.consume()
                                    val f = (change.position.x / volBarWidthPx).coerceIn(0f, 1f)
                                    val target = (f * maxVolume).toInt().coerceIn(0, maxVolume)
                                    if (target != currentVolume) {
                                        currentVolume = target
                                        runCatching { audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
                                    }
                                }
                            }
                            .testTag("tools_volume_slider")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.16f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(volFrac.coerceAtLeast(0.06f))
                                    .clip(CircleShape)
                                    .background(Brush.horizontalGradient(listOf(accentColor, Color.White.copy(alpha = 0.90f))))
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${(volFrac * 100).toInt()}%",
                        color = IslandColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Action Capsules: Shelf Snap / OCR / Record (fully visible without dock overlap)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (settings.vaultEnabled) {
                ModuleGlassCapsule(
                    text = "Shelf Snap",
                    icon = Icons.Filled.Screenshot,
                    accentColor = accentColor,
                    active = false,
                    heightDp = 34.dp,
                    modifier = Modifier.weight(1f).testTag("tools_screenshot_vault_btn")
                ) {
                    onHaptic()
                    app.soundManager.playShelfAdd()
                    app.islandController.collapseToIdle()
                    MediaProjectionPromptActivity.launchForVaultScreenshot(context)
                }
            }
            if (settings.ocrFeatureEnabled) {
                ModuleGlassCapsule(
                    text = "OCR",
                    icon = Icons.Filled.SelectAll,
                    accentColor = accentColor,
                    active = settings.screenReadingEnabled,
                    heightDp = 34.dp,
                    modifier = Modifier.weight(1f).testTag("tools_select_ocr_btn")
                ) {
                    onHaptic()
                    if (!settings.screenReadingEnabled) {
                        app.soundManager.playError()
                        app.islandController.showTransientBanner("Turn ON Screen Reading in Settings → Privacy")
                    } else {
                        app.soundManager.playToggle(isOn = true)
                        app.islandController.setSelectMode(true)
                    }
                }
            }
            ModuleGlassCapsule(
                text = if (isScreenRecording) "Stop Rec" else "Record",
                icon = if (isScreenRecording) Icons.Filled.Stop else Icons.Filled.Videocam,
                accentColor = if (isScreenRecording) IslandColors.AccentRed else accentColor,
                active = isScreenRecording,
                heightDp = 34.dp,
                modifier = Modifier.weight(1f).testTag("tools_screen_record_btn")
            ) {
                onHaptic()
                app.soundManager.playTap()
                if (isScreenRecording) {
                    ScreenRecorderManager.stopRecording(context)
                } else {
                    app.islandController.collapseToIdle()
                    ScreenRecorderManager.startRecording(context)
                }
            }
        }

        // Pinned Quick-Launch Apps Strip
        if (pinnedQuickApps.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tools_pinned_apps_strip")
            ) {
                items(pinnedQuickApps, key = { it.packageName }) { quickApp ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .height(30.dp)
                            .clip(CircleShape)
                            .background(Color(0x1EFFFFFF))
                            .border(0.75.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .clickable {
                                onHaptic()
                                app.soundManager.playTap()
                                app.searchEngine.launchApp(quickApp.packageName)
                                onCollapse()
                            }
                            .padding(horizontal = 9.dp)
                    ) {
                        val bmp = quickApp.iconBitmap
                        if (bmp != null) {
                            Image(bitmap = bmp, contentDescription = quickApp.label, modifier = Modifier.size(18.dp).clip(CircleShape))
                        } else {
                            Box(Modifier.size(18.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.35f)))
                        }
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = quickApp.label,
                            color = IslandColors.TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FlashlightBeamOverlayCard(
    app: DynamicIslandApp,
    accentColor: Color,
    onDismiss: () -> Unit
) {
    val toggleState by app.quickTogglesManager.state.collectAsState()
    var dragAccum by remember { mutableFloatStateOf(0f) }

    val beamGlow = if (toggleState.isTorchOn) 1.0f else 0.35f
    val strengthFraction = if (toggleState.maxTorchStrength > 1) {
        (toggleState.torchStrength.toFloat() / toggleState.maxTorchStrength.toFloat()).coerceIn(0.2f, 1f)
    } else 0.85f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .testTag("flashlight_beam_overlay"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(top = 8.dp, start = 16.dp, end = 16.dp)
                .width(280.dp)
                .heightIn(max = 152.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(Brush.verticalGradient(colors = listOf(Color(0x55181C26), Color(0xCC0D1018))))
                .border(
                    1.dp,
                    Brush.linearGradient(colors = listOf(Color.White.copy(alpha = 0.45f), accentColor.copy(alpha = 0.65f))),
                    RoundedCornerShape(30.dp)
                )
                .pointerInput(toggleState.maxTorchStrength, toggleState.torchStrength) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        dragAccum += dragAmount
                        if (abs(dragAccum) >= 24f && toggleState.maxTorchStrength > 1) {
                            val step = if (dragAccum < 0f) 1 else -1
                            dragAccum = 0f
                            app.quickTogglesManager.setTorchStrength(toggleState.torchStrength + step)
                        }
                    }
                }
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (toggleState.isTorchOn) "Flashlight Beam ON" else "Flashlight OFF",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (toggleState.maxTorchStrength > 1) {
                            "Swipe vertically · ${toggleState.torchStrength}/${toggleState.maxTorchStrength}"
                        } else {
                            "Compact pill torch control"
                        },
                        color = IslandColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close beam card", tint = IslandColors.TextSecondary, modifier = Modifier.size(15.dp))
                }
            }

            Spacer(Modifier.height(4.dp))

            Canvas(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                val topW = size.width * 0.22f
                val botW = size.width * (0.55f + 0.32f * strengthFraction)
                val cx = size.width / 2f
                val beamPath = Path().apply {
                    moveTo(cx - topW / 2f, 0f)
                    lineTo(cx + topW / 2f, 0f)
                    lineTo(cx + botW / 2f, size.height)
                    lineTo(cx - botW / 2f, size.height)
                    close()
                }
                drawPath(
                    path = beamPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFFFF4C7).copy(alpha = 0.85f * beamGlow * strengthFraction),
                            accentColor.copy(alpha = 0.26f * beamGlow),
                            Color.Transparent
                        )
                    )
                )
                drawCircle(color = Color(0xFFFFF8DF).copy(alpha = 0.9f), radius = 7.dp.toPx(), center = Offset(cx, 6.dp.toPx()))
            }

            Spacer(Modifier.height(6.dp))

            ModuleGlassCapsule(
                text = if (toggleState.isTorchOn) "Turn Torch Off" else "Turn Torch On",
                icon = Icons.Filled.FlashlightOn,
                accentColor = accentColor,
                active = toggleState.isTorchOn,
                heightDp = 34.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                app.soundManager.playToggle(isOn = !toggleState.isTorchOn)
                app.quickTogglesManager.toggleFlashlight()
                if (!app.quickTogglesManager.state.value.isTorchOn) {
                    onDismiss()
                }
            }
        }
    }
}

@Composable
private fun ToggleTile(
    label: String,
    icon: ImageVector,
    isActive: Boolean,
    accentColor: Color,
    useGlass: Boolean = true,
    staggerIndex: Int = 0,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay((staggerIndex * MotionTokens.TILE_STAGGER_MS).toLong())
        revealed = true
    }
    val popScaleState = animateFloatAsState(
        targetValue = when {
            !revealed -> 0.85f
            pressed -> MotionTokens.TAP_SQUISH_SCALE
            else -> 1.0f
        },
        animationSpec = MotionTokens.tilePopSpring(),
        label = "toggle_tile_scale"
    )
    val popAlphaState = animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = MotionTokens.effectsDefault(),
        label = "toggle_tile_alpha"
    )
    val tileShape = RoundedCornerShape(14.dp)
    val tileBackground = when {
        isActive -> Brush.radialGradient(colors = listOf(accentColor.copy(alpha = 0.46f), accentColor.copy(alpha = 0.18f)))
        !useGlass -> Brush.verticalGradient(colors = listOf(Color(0xFF21242D), Color(0xFF171921)))
        else -> Brush.linearGradient(colors = listOf(Color(0x20FFFFFF), Color(0x140E111B)))
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .height(42.dp)
            .graphicsLayer {
                scaleX = popScaleState.value
                scaleY = popScaleState.value
                alpha = popAlphaState.value
            }
            .drawBehind {
                if (isActive) {
                    drawCircle(
                        brush = Brush.radialGradient(colors = listOf(accentColor.copy(alpha = 0.28f), Color.Transparent)),
                        radius = size.maxDimension * 0.65f
                    )
                }
            }
            .clip(tileShape)
            .background(tileBackground)
            .border(
                width = 0.9.dp,
                brush = Brush.linearGradient(
                    colors = if (isActive) {
                        listOf(Color.White.copy(alpha = 0.62f), accentColor.copy(alpha = 0.88f))
                    } else {
                        listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.08f))
                    }
                ),
                shape = tileShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 3.dp, horizontal = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (isActive) Color.White else accentColor,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = IslandColors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

private sealed interface ShelfDeckStage {
    data class CropEditor(val item: VaultItemEntity) : ShelfDeckStage
    data class Inspector(val item: VaultItemEntity) : ShelfDeckStage
    data object VideoRecordings : ShelfDeckStage
    data object MediaGrid : ShelfDeckStage
}

/**
 * Rebuilt Liquid Glass Shelf / Vault Panel (Round 7 Follow-up #6):
 * - Cleanly decomposed into ShelfFilterPillStrip, ShelfMediaGridDeck, ShelfInspectorDeck, ShelfCropDeck & ShelfRecordingsDeck
 * - Staggered tile entrance (15ms per card fade + 8dp rise via Animatable) + single-tile spring pop on add
 * - F2 Screen Recordings deck with MediaStore thumbnail, Play / Share / Rename / Delete
 * - Interactive Crop canvas + Inspect drawer + Global Drag & Drop + Zero-permission Photo Picker
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultIslandPanel(
    app: DynamicIslandApp,
    accentColor: Color,
    useGlass: Boolean = true,
    onCollapse: () -> Unit
) {
    val activeItems by app.vaultManager.activeItems.collectAsState(initial = emptyList())
    val trashedItems by app.vaultManager.trashedItems.collectAsState(initial = emptyList())
    val settings by app.settingsRepository.settingsState.collectAsState()
    val activeForegroundPkg by IslandService.currentForegroundApp.collectAsState()

    var currentFilter by remember { mutableStateOf(VaultFilter.ALL) }
    var highlightedId by remember { mutableStateOf<Long?>(null) }
    var inspectedItem by remember { mutableStateOf<VaultItemEntity?>(null) }
    var cropTargetItem by remember { mutableStateOf<VaultItemEntity?>(null) }
    var cropRectL by remember { mutableFloatStateOf(0.10f) }
    var cropRectT by remember { mutableFloatStateOf(0.10f) }
    var cropRectR by remember { mutableFloatStateOf(0.90f) }
    var cropRectB by remember { mutableFloatStateOf(0.90f) }
    var recordings by remember { mutableStateOf<List<com.example.vault.VaultManager.ShelfVideoItem>>(emptyList()) }
    var videoBeingRenamed by remember { mutableStateOf<com.example.vault.VaultManager.ShelfVideoItem?>(null) }
    var videoRenameText by remember { mutableStateOf("") }
    var videoPendingDeleteUri by remember { mutableStateOf<Uri?>(null) }
    var clockNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var knownIds by remember { mutableStateOf(activeItems.map { it.id }.toSet()) }
    var freshTileId by remember { mutableStateOf<Long?>(null) }
    val freshPopScale = remember { Animatable(1f) }
    val coroutineScope = rememberCoroutineScope()
    val hostContext = LocalContext.current

    LaunchedEffect(activeItems) {
        val currentIds = activeItems.map { it.id }.toSet()
        val arrived = activeItems.firstOrNull { it.id !in knownIds }
        if (knownIds.isNotEmpty() && arrived != null) {
            app.soundManager.playShelfAdd()
            freshTileId = arrived.id
            freshPopScale.snapTo(1.14f)
            freshPopScale.animateTo(
                1f,
                animationSpec = spring(dampingRatio = 0.56f, stiffness = Spring.StiffnessMedium)
            )
            freshTileId = null
        }
        knownIds = currentIds
    }

    LaunchedEffect(activeItems.size) {
        while (isActive) {
            clockNowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    LaunchedEffect(currentFilter) {
        if (currentFilter == VaultFilter.VIDEOS) {
            recordings = app.vaultManager.queryShelfVideos()
        }
    }

    val registryOwner = LocalActivityResultRegistryOwner.current
    val mediaPicker = if (registryOwner != null) {
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                coroutineScope.launch {
                    val saved = app.vaultManager.saveFromUri(uri, sourceType = "PICKED")
                    if (saved == null) {
                        app.soundManager.playError()
                        app.islandController.showTransientBanner("Could not add image to Shelf")
                    }
                }
            }
        }
    } else null

    val folderTreePicker = if (registryOwner != null) {
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
            if (treeUri != null) {
                runCatching {
                    hostContext.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                coroutineScope.launch {
                    app.settingsRepository.update { it.copy(vaultScreenshotsTreeUri = treeUri.toString()) }
                    app.vaultManager.ingestRecentScreenshotFromTree(treeUri)
                    app.islandController.showTransientBanner("Auto-Shelf enabled for Screenshots")
                }
            }
        }
    } else null

    val visibleMedia = remember(activeItems, trashedItems, currentFilter) {
        when (currentFilter) {
            VaultFilter.ALL -> activeItems
            VaultFilter.SCREENSHOTS -> activeItems.filter { it.sourceType.contains("SCREENSHOT", ignoreCase = true) }
            VaultFilter.PHOTOS -> activeItems.filter { !it.sourceType.contains("SCREENSHOT", ignoreCase = true) }
            VaultFilter.VIDEOS -> emptyList()
            VaultFilter.TRASH -> trashedItems
        }
    }

    val activeStage: ShelfDeckStage = when {
        cropTargetItem != null -> ShelfDeckStage.CropEditor(cropTargetItem!!)
        inspectedItem != null -> ShelfDeckStage.Inspector(inspectedItem!!)
        currentFilter == VaultFilter.VIDEOS -> ShelfDeckStage.VideoRecordings
        else -> ShelfDeckStage.MediaGrid
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 152.dp, max = 216.dp)
            .drawBehind {
                if (useGlass) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accentColor.copy(alpha = 0.14f), Color.Transparent),
                            center = Offset(size.width * 0.80f, 20f),
                            radius = size.width * 0.44f
                        ),
                        center = Offset(size.width * 0.80f, 20f),
                        radius = size.width * 0.44f
                    )
                }
            }
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        AnimatedContent(
            targetState = activeStage,
            transitionSpec = { fadeIn(tween(145)) togetherWith fadeOut(tween(95)) },
            modifier = Modifier.fillMaxSize(),
            label = "vault_deck_stage"
        ) { stage ->
            when (stage) {
                is ShelfDeckStage.CropEditor -> {
                    ShelfCropDeck(
                        target = stage.item,
                        left = cropRectL,
                        top = cropRectT,
                        right = cropRectR,
                        bottom = cropRectB,
                        accentColor = accentColor,
                        onUpdateRect = { l, t, r, b ->
                            cropRectL = l; cropRectT = t; cropRectR = r; cropRectB = b
                        },
                        onTapPreset = { app.soundManager.playTap() },
                        onApplyCrop = {
                            coroutineScope.launch {
                                val cropped = app.vaultManager.cropVaultItem(stage.item.id, cropRectL, cropRectT, cropRectR, cropRectB)
                                if (cropped != null) {
                                    app.soundManager.playShelfAdd()
                                    inspectedItem = cropped
                                    app.islandController.showTransientBanner("Cropped photo saved")
                                } else {
                                    app.soundManager.playError()
                                    app.islandController.showTransientBanner("Could not crop image")
                                }
                                cropTargetItem = null
                            }
                        },
                        onCancelCrop = {
                            app.soundManager.playTap()
                            cropTargetItem = null
                        }
                    )
                }

                is ShelfDeckStage.Inspector -> {
                    ShelfInspectorDeck(
                        item = stage.item,
                        nowMs = clockNowMs,
                        accentColor = accentColor,
                        useGlass = useGlass,
                        onBack = {
                            app.soundManager.playTap()
                            inspectedItem = null
                        },
                        onOpenCrop = {
                            app.soundManager.playTap()
                            cropRectL = 0.10f; cropRectT = 0.10f; cropRectR = 0.90f; cropRectB = 0.90f
                            cropTargetItem = stage.item
                        },
                        onAttach = {
                            app.soundManager.playTap()
                            app.vaultManager.attachOrShareItem(stage.item, targetChatPackage = activeForegroundPkg)
                            inspectedItem = null
                            onCollapse()
                        },
                        onToggleTrash = {
                            app.soundManager.playTap()
                            coroutineScope.launch {
                                if (stage.item.isTrashed) app.vaultManager.restoreItem(stage.item.id)
                                else app.vaultManager.moveToTrash(stage.item.id)
                                inspectedItem = null
                            }
                        },
                        onSaveToGallery = {
                            app.soundManager.playTap()
                            coroutineScope.launch {
                                val ok = app.vaultManager.saveItemToGallery(stage.item)
                                if (!ok) app.soundManager.playError()
                                app.islandController.showTransientBanner(
                                    if (ok) "Saved to Pictures/DynamicIsland" else "Could not save image"
                                )
                            }
                        }
                    )
                }

                ShelfDeckStage.VideoRecordings -> {
                    ShelfRecordingsDeck(
                        selectedFilter = currentFilter,
                        activeItems = activeItems,
                        trashedItems = trashedItems,
                        videos = recordings,
                        renamingVideo = videoBeingRenamed,
                        renameDraft = videoRenameText,
                        confirmDeleteUri = videoPendingDeleteUri,
                        accentColor = accentColor,
                        useGlass = useGlass,
                        onSelectFilter = { filter ->
                            app.soundManager.playTap()
                            highlightedId = null
                            currentFilter = filter
                        },
                        onRenameTextChanged = { videoRenameText = it },
                        onRenameFocus = { app.islandController.setKeyboardFocusNeeded(true) },
                        onSaveRename = { target ->
                            coroutineScope.launch {
                                val renamed = app.vaultManager.renameShelfVideo(target.contentUri, videoRenameText)
                                if (renamed) {
                                    app.soundManager.playSuccess()
                                    recordings = app.vaultManager.queryShelfVideos()
                                } else {
                                    app.soundManager.playError()
                                }
                                videoBeingRenamed = null
                                app.islandController.setKeyboardFocusNeeded(false)
                            }
                        },
                        onCancelRename = {
                            videoBeingRenamed = null
                            app.islandController.setKeyboardFocusNeeded(false)
                        },
                        onPlayVideo = { vid ->
                            app.soundManager.playTap()
                            app.vaultManager.playShelfVideo(vid.contentUri)
                            onCollapse()
                        },
                        onShareVideo = { vid ->
                            app.soundManager.playTap()
                            app.vaultManager.shareShelfVideo(vid.contentUri, vid.displayName)
                            onCollapse()
                        },
                        onStartRename = { vid ->
                            app.soundManager.playTap()
                            videoBeingRenamed = vid
                            videoRenameText = vid.displayName.removeSuffix(".mp4")
                            app.islandController.setKeyboardFocusNeeded(true)
                        },
                        onRequestDelete = { uri -> videoPendingDeleteUri = uri },
                        onConfirmDelete = { vid ->
                            videoPendingDeleteUri = null
                            coroutineScope.launch {
                                val deleted = app.vaultManager.deleteShelfVideo(vid.contentUri)
                                if (deleted) {
                                    app.soundManager.playCollapse()
                                    recordings = app.vaultManager.queryShelfVideos()
                                } else {
                                    app.soundManager.playError()
                                }
                            }
                        }
                    )
                }

                ShelfDeckStage.MediaGrid -> {
                    ShelfMediaGridDeck(
                        app = app,
                        selectedFilter = currentFilter,
                        activeItems = activeItems,
                        trashedItems = trashedItems,
                        filteredItems = visibleMedia,
                        videosCount = recordings.size,
                        selectedId = highlightedId,
                        poppedId = freshTileId,
                        popScale = freshPopScale.value,
                        nowMs = clockNowMs,
                        autoCaptureConfigured = !settings.vaultScreenshotsTreeUri.isNullOrBlank(),
                        accentColor = accentColor,
                        useGlass = useGlass,
                        onSelectFilter = { filter ->
                            app.soundManager.playTap()
                            highlightedId = null
                            currentFilter = filter
                        },
                        onClearActive = {
                            app.soundManager.playCollapse()
                            highlightedId = null
                            coroutineScope.launch { app.vaultManager.clearAllActiveItemsImmediate() }
                        },
                        onPickAutoFolder = {
                            app.soundManager.playTap()
                            if (folderTreePicker != null) {
                                val initialUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    DocumentsContract.buildDocumentUri(
                                        "com.android.externalstorage.documents",
                                        "primary:DCIM/Screenshots"
                                    )
                                } else null
                                folderTreePicker.launch(initialUri)
                            }
                        },
                        onAddMedia = {
                            app.soundManager.playTap()
                            if (mediaPicker != null) {
                                mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            } else {
                                app.islandController.collapseToIdle()
                                MediaProjectionPromptActivity.launchForVaultScreenshot(hostContext)
                            }
                        },
                        onOpenItem = { item ->
                            app.soundManager.playTap()
                            highlightedId = null
                            inspectedItem = item
                        },
                        onToggleSelectItem = { item ->
                            app.soundManager.playTap()
                            highlightedId = if (highlightedId == item.id) null else item.id
                        },
                        onQuickCropItem = { item ->
                            app.soundManager.playTap()
                            cropRectL = 0.10f; cropRectT = 0.10f; cropRectR = 0.90f; cropRectB = 0.90f
                            cropTargetItem = item
                        },
                        onDeleteOrTrashItem = { item ->
                            app.soundManager.playCollapse()
                            highlightedId = null
                            coroutineScope.launch {
                                if (item.isTrashed) app.vaultManager.purgeItemNow(item.id)
                                else app.vaultManager.moveToTrash(item.id)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ShelfCropDeck(
    target: VaultItemEntity,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    accentColor: Color,
    onUpdateRect: (Float, Float, Float, Float) -> Unit,
    onTapPreset: () -> Unit,
    onApplyCrop: () -> Unit,
    onCancelCrop: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(26.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Crop · ${target.displayName}",
                color = IslandColors.TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val presets = listOf(
                    "Free" to { onUpdateRect(0.10f, 0.10f, 0.90f, 0.90f) },
                    "1:1" to { onUpdateRect(0.18f, 0.18f, 0.82f, 0.82f) },
                    "4:3" to { onUpdateRect(0.12f, 0.18f, 0.88f, 0.82f) }
                )
                presets.forEach { (label, apply) ->
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            .clickable { onTapPreset(); apply() }
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(label, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            var canvasW by remember { mutableFloatStateOf(1f) }
            var canvasH by remember { mutableFloatStateOf(1f) }
            var activeHandle by remember(target.id) { mutableIntStateOf(0) }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
                    .border(0.85.dp, Color.White.copy(alpha = 0.26f), RoundedCornerShape(14.dp))
                    .onSizeChanged {
                        canvasW = it.width.toFloat().coerceAtLeast(1f)
                        canvasH = it.height.toFloat().coerceAtLeast(1f)
                    }
                    .pointerInput(target.id) {
                        detectDragGestures(
                            onDragStart = { pos ->
                                val fx = (pos.x / canvasW).coerceIn(0f, 1f)
                                val fy = (pos.y / canvasH).coerceIn(0f, 1f)
                                val handles = listOf(
                                    1 to (abs(fx - left) + abs(fy - top)),
                                    2 to (abs(fx - right) + abs(fy - top)),
                                    3 to (abs(fx - left) + abs(fy - bottom)),
                                    4 to (abs(fx - right) + abs(fy - bottom))
                                )
                                val nearest = handles.minByOrNull { it.second }
                                activeHandle = if (nearest != null && nearest.second < 0.30f) nearest.first else 5
                            },
                            onDrag = { change, drag ->
                                change.consume()
                                val dx = drag.x / canvasW
                                val dy = drag.y / canvasH
                                val minSpan = 0.16f
                                when (activeHandle) {
                                    1 -> onUpdateRect((left + dx).coerceIn(0f, right - minSpan), (top + dy).coerceIn(0f, bottom - minSpan), right, bottom)
                                    2 -> onUpdateRect(left, (top + dy).coerceIn(0f, bottom - minSpan), (right + dx).coerceIn(left + minSpan, 1f), bottom)
                                    3 -> onUpdateRect((left + dx).coerceIn(0f, right - minSpan), top, right, (bottom + dy).coerceIn(top + minSpan, 1f))
                                    4 -> onUpdateRect(left, top, (right + dx).coerceIn(left + minSpan, 1f), (bottom + dy).coerceIn(top + minSpan, 1f))
                                    else -> {
                                        val w = right - left
                                        val h = bottom - top
                                        val nl = (left + dx).coerceIn(0f, 1f - w)
                                        val nt = (top + dy).coerceIn(0f, 1f - h)
                                        onUpdateRect(nl, nt, nl + w, nt + h)
                                    }
                                }
                            },
                            onDragEnd = { activeHandle = 0 },
                            onDragCancel = { activeHandle = 0 }
                        )
                    }
                    .testTag("shelf_crop_canvas")
            ) {
                Image(
                    painter = rememberAsyncImagePainter(File(target.filePath)),
                    contentDescription = target.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val l = left * size.width
                    val t = top * size.height
                    val r = right * size.width
                    val b = bottom * size.height
                    val cw = (r - l).coerceAtLeast(1f)
                    val ch = (b - t).coerceAtLeast(1f)
                    val mask = Color.Black.copy(alpha = 0.56f)
                    drawRect(mask, topLeft = Offset.Zero, size = Size(size.width, t))
                    drawRect(mask, topLeft = Offset(0f, b), size = Size(size.width, (size.height - b).coerceAtLeast(0f)))
                    drawRect(mask, topLeft = Offset(0f, t), size = Size(l, ch))
                    drawRect(mask, topLeft = Offset(r, t), size = Size((size.width - r).coerceAtLeast(0f), ch))
                    drawRect(color = accentColor, topLeft = Offset(l, t), size = Size(cw, ch), style = Stroke(width = 1.5.dp.toPx()))
                    drawLine(Color.White.copy(alpha = 0.30f), Offset(l + cw / 3f, t), Offset(l + cw / 3f, b), strokeWidth = 0.7.dp.toPx())
                    drawLine(Color.White.copy(alpha = 0.30f), Offset(l + 2f * cw / 3f, t), Offset(l + 2f * cw / 3f, b), strokeWidth = 0.7.dp.toPx())
                    drawLine(Color.White.copy(alpha = 0.30f), Offset(l, t + ch / 3f), Offset(r, t + ch / 3f), strokeWidth = 0.7.dp.toPx())
                    drawLine(Color.White.copy(alpha = 0.30f), Offset(l, t + 2f * ch / 3f), Offset(r, t + 2f * ch / 3f), strokeWidth = 0.7.dp.toPx())
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.width(74.dp)) {
                ModuleGlassCapsule(
                    text = "Apply",
                    accentColor = accentColor,
                    active = true,
                    heightDp = 30.dp,
                    modifier = Modifier.fillMaxWidth().testTag("shelf_crop_apply_btn"),
                    onClick = onApplyCrop
                )
                ModuleGlassCapsule(
                    text = "Cancel",
                    accentColor = accentColor,
                    active = false,
                    heightDp = 30.dp,
                    modifier = Modifier.fillMaxWidth().testTag("shelf_crop_cancel_btn"),
                    onClick = onCancelCrop
                )
            }
        }
    }
}

@Composable
private fun ShelfInspectorDeck(
    item: VaultItemEntity,
    nowMs: Long,
    accentColor: Color,
    useGlass: Boolean,
    onBack: () -> Unit,
    onOpenCrop: () -> Unit,
    onAttach: () -> Unit,
    onToggleTrash: () -> Unit,
    onSaveToGallery: () -> Unit
) {
    val ttlMs = (item.expiresAt - nowMs).coerceAtLeast(0L)
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .border(0.6.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .clickable(onClick = onBack)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Shelf", tint = accentColor, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text(item.displayName, color = IslandColors.TextPrimary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(120.dp))
            }
            Text(
                text = if (item.isTrashed) "Trash · 24h" else "Expires ${TimerEngine.formatDuration(ttlMs)}",
                color = if (item.isTrashed) IslandColors.AccentRed else accentColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(Modifier.height(6.dp))

        ModuleGlassSurface(
            accentColor = accentColor,
            highlighted = true,
            useGlass = useGlass,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = rememberAsyncImagePainter(File(item.filePath)),
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        if (!item.isTrashed) {
                            ModuleGlassCapsule(
                                text = "Crop",
                                icon = Icons.Filled.Crop,
                                accentColor = accentColor,
                                active = false,
                                heightDp = 32.dp,
                                modifier = Modifier.weight(1f).testTag("shelf_crop_open_btn"),
                                onClick = onOpenCrop
                            )
                            ModuleGlassCapsule(
                                text = "Attach",
                                icon = Icons.Filled.ContentCopy,
                                accentColor = accentColor,
                                active = true,
                                heightDp = 32.dp,
                                modifier = Modifier.weight(1f),
                                onClick = onAttach
                            )
                        }
                        ModuleGlassCapsule(
                            text = if (item.isTrashed) "Restore" else "Trash",
                            icon = if (item.isTrashed) Icons.Filled.Restore else Icons.Filled.Delete,
                            accentColor = if (item.isTrashed) IslandColors.AccentGreen else IslandColors.AccentRed,
                            active = false,
                            heightDp = 32.dp,
                            modifier = Modifier.weight(1f),
                            onClick = onToggleTrash
                        )
                    }
                    if (!item.isTrashed) {
                        ModuleGlassCapsule(
                            text = "Save to Gallery",
                            icon = Icons.Filled.Download,
                            accentColor = accentColor,
                            active = false,
                            heightDp = 30.dp,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onSaveToGallery
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfRecordingsDeck(
    selectedFilter: VaultFilter,
    activeItems: List<VaultItemEntity>,
    trashedItems: List<VaultItemEntity>,
    videos: List<com.example.vault.VaultManager.ShelfVideoItem>,
    renamingVideo: com.example.vault.VaultManager.ShelfVideoItem?,
    renameDraft: String,
    confirmDeleteUri: Uri?,
    accentColor: Color,
    useGlass: Boolean,
    onSelectFilter: (VaultFilter) -> Unit,
    onRenameTextChanged: (String) -> Unit,
    onRenameFocus: () -> Unit,
    onSaveRename: (com.example.vault.VaultManager.ShelfVideoItem) -> Unit,
    onCancelRename: () -> Unit,
    onPlayVideo: (com.example.vault.VaultManager.ShelfVideoItem) -> Unit,
    onShareVideo: (com.example.vault.VaultManager.ShelfVideoItem) -> Unit,
    onStartRename: (com.example.vault.VaultManager.ShelfVideoItem) -> Unit,
    onRequestDelete: (Uri) -> Unit,
    onConfirmDelete: (com.example.vault.VaultManager.ShelfVideoItem) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        ShelfFilterPillStrip(
            selectedFilter = selectedFilter,
            active = activeItems,
            trashed = trashedItems,
            videosCount = videos.size,
            accentColor = accentColor,
            onSelect = onSelectFilter
        )
        Spacer(Modifier.height(5.dp))

        if (renamingVideo != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(Color(0x22FFFFFF))
                    .border(0.85.dp, accentColor.copy(alpha = 0.72f), CircleShape)
                    .padding(horizontal = 10.dp)
            ) {
                BasicTextField(
                    value = renameDraft,
                    onValueChange = onRenameTextChanged,
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 12.sp),
                    cursorBrush = SolidColor(accentColor),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (it.isFocused) onRenameFocus() }
                        .testTag("shelf_video_rename_input")
                )
                Text(
                    text = "Save",
                    color = accentColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { onSaveRename(renamingVideo) }
                )
                Text(
                    text = "Cancel",
                    color = IslandColors.TextSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable(onClick = onCancelRename)
                )
            }
            Spacer(Modifier.height(5.dp))
        }

        if (videos.isEmpty()) {
            ModuleGlassSurface(
                accentColor = accentColor,
                useGlass = useGlass,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No screen recordings yet · Tap Record in Tools",
                        color = IslandColors.TextSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("vault_videos_list")
            ) {
                items(videos, key = { it.mediaStoreId }) { video ->
                    val awaitingConfirm = confirmDeleteUri == video.contentUri
                    val formattedSize = if (video.sizeBytes >= 1_048_576L) {
                        String.format(Locale.US, "%.1f MB", video.sizeBytes / 1_048_576.0)
                    } else {
                        "${(video.sizeBytes / 1024L).coerceAtLeast(1L)} KB"
                    }
                    ModuleGlassSurface(
                        accentColor = accentColor,
                        useGlass = useGlass,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x33000000))
                                    .border(0.75.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                                    .clickable { onPlayVideo(video) }
                            ) {
                                if (video.thumbnail != null && !video.thumbnail.isRecycled) {
                                    Image(
                                        bitmap = video.thumbnail.asImageBitmap(),
                                        contentDescription = video.displayName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Filled.Videocam, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = video.displayName,
                                    color = IslandColors.TextPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${TimerEngine.formatDuration(video.durationMs)} · $formattedSize",
                                    color = IslandColors.TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                                Spacer(Modifier.height(3.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    ModuleGlassCapsule("Play", accentColor = accentColor, active = true, heightDp = 23.dp) { onPlayVideo(video) }
                                    ModuleGlassCapsule("Share", accentColor = accentColor, active = false, heightDp = 23.dp) { onShareVideo(video) }
                                    ModuleGlassCapsule("Rename", accentColor = accentColor, active = false, heightDp = 23.dp) { onStartRename(video) }
                                    ModuleGlassCapsule(
                                        text = if (awaitingConfirm) "Confirm?" else "Delete",
                                        accentColor = IslandColors.AccentRed,
                                        active = awaitingConfirm,
                                        heightDp = 23.dp
                                    ) {
                                        if (!awaitingConfirm) onRequestDelete(video.contentUri)
                                        else onConfirmDelete(video)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfMediaGridDeck(
    app: DynamicIslandApp,
    selectedFilter: VaultFilter,
    activeItems: List<VaultItemEntity>,
    trashedItems: List<VaultItemEntity>,
    filteredItems: List<VaultItemEntity>,
    videosCount: Int,
    selectedId: Long?,
    poppedId: Long?,
    popScale: Float,
    nowMs: Long,
    autoCaptureConfigured: Boolean,
    accentColor: Color,
    useGlass: Boolean,
    onSelectFilter: (VaultFilter) -> Unit,
    onClearActive: () -> Unit,
    onPickAutoFolder: () -> Unit,
    onAddMedia: () -> Unit,
    onOpenItem: (VaultItemEntity) -> Unit,
    onToggleSelectItem: (VaultItemEntity) -> Unit,
    onQuickCropItem: (VaultItemEntity) -> Unit,
    onDeleteOrTrashItem: (VaultItemEntity) -> Unit
) {
    val density = LocalDensity.current

    Column(modifier = Modifier.fillMaxSize()) {
        ShelfFilterPillStrip(
            selectedFilter = selectedFilter,
            active = activeItems,
            trashed = trashedItems,
            videosCount = videosCount,
            accentColor = accentColor,
            onSelect = onSelectFilter
        )

        Spacer(Modifier.height(5.dp))

        Row(
            modifier = Modifier.fillMaxWidth().height(26.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectedFilter != VaultFilter.TRASH && activeItems.isNotEmpty()) {
                Text(
                    text = "Clear Active",
                    color = IslandColors.AccentRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(IslandColors.AccentRed.copy(alpha = 0.16f))
                        .border(0.7.dp, IslandColors.AccentRed.copy(alpha = 0.40f), CircleShape)
                        .clickable(onClick = onClearActive)
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0x1CFFFFFF))
                        .border(0.75.dp, IslandColors.AccentGreen.copy(alpha = 0.48f), CircleShape)
                        .clickable(onClick = onPickAutoFolder)
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = IslandColors.AccentGreen, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (autoCaptureConfigured) "Auto-Capture ON" else "Auto-Capture Folder",
                        color = IslandColors.AccentGreen,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }

            ModuleGlassCapsule(
                text = "+ Add",
                accentColor = accentColor,
                active = true,
                heightDp = 26.dp,
                onClick = onAddMedia
            )
        }

        Spacer(Modifier.height(5.dp))

        if (filteredItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                ModuleGlassSurface(
                    accentColor = accentColor,
                    useGlass = useGlass,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawRoundRect(
                                color = accentColor.copy(alpha = 0.34f),
                                style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)),
                                cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                            )
                        }
                        Text(
                            text = if (selectedFilter == VaultFilter.TRASH) {
                                "Trash empty (24h restore window)"
                            } else {
                                "Tap + Add · Items auto-delete after 10 min"
                            },
                            color = IslandColors.TextSecondary,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        } else {
            val risePx = with(density) { 8.dp.toPx() }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("vault_thumbnail_grid")
            ) {
                itemsIndexed(filteredItems, key = { _, item -> item.id }) { idx, item ->
                    val remainingMs = (item.expiresAt - nowMs).coerceAtLeast(0L)
                    val ttlFraction = (remainingMs.toFloat() / VaultConstants.EXPIRY_MILLIS.toFloat()).coerceIn(0f, 1f)
                    val isTileSelected = selectedId == item.id
                    val isTileFocused = isTileSelected || (selectedId == null && filteredItems.firstOrNull()?.id == item.id)
                    val isExpired = !item.isTrashed && remainingMs == 0L
                    val barTint = when {
                        item.isTrashed -> IslandColors.AccentRed
                        remainingMs < 60_000L -> IslandColors.AccentRed
                        remainingMs < 120_000L -> IslandColors.AccentAmber
                        else -> IslandColors.AccentLime
                    }

                    val fadeAnim = remember(item.id) { Animatable(0f) }
                    val riseAnim = remember(item.id) { Animatable(risePx) }
                    LaunchedEffect(item.id) {
                        delay(idx.coerceAtMost(10) * 15L)
                        launch { fadeAnim.animateTo(1f, tween(160)) }
                        launch { riseAnim.animateTo(0f, tween(175)) }
                    }

                    val tileScale by animateFloatAsState(
                        targetValue = when {
                            isExpired -> 0.72f
                            isTileSelected -> 1.04f
                            else -> 1.0f
                        },
                        animationSpec = MotionTokens.spatialFast(),
                        label = "vault_card_scale"
                    )
                    val tileOpacity by animateFloatAsState(
                        targetValue = if (isExpired) 0f else 1f,
                        animationSpec = MotionTokens.effectsDefault(),
                        label = "vault_card_opacity"
                    )
                    val popMultiplier = if (poppedId == item.id) popScale else 1f

                    val dragModifier = if (!item.isTrashed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        Modifier.dragAndDropSource(
                            drawDragDecoration = {},
                            block = {
                                detectDragGestures(
                                    onDragStart = {
                                        val clip = app.vaultManager.buildDragClipData(item)
                                        if (clip != null) {
                                            startTransfer(
                                                DragAndDropTransferData(
                                                    clipData = clip,
                                                    flags = View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ
                                                )
                                            )
                                        }
                                    },
                                    onDrag = { _, _ -> }
                                )
                            }
                        )
                    } else Modifier

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(98.dp)
                            .graphicsLayer {
                                val s = tileScale * popMultiplier
                                scaleX = s
                                scaleY = s
                                alpha = tileOpacity * fadeAnim.value
                                translationY = riseAnim.value
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(74.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0x20FFFFFF), Color(0x160E111B), accentColor.copy(alpha = 0.08f))
                                    )
                                )
                                .combinedClickable(
                                    onClick = { onOpenItem(item) },
                                    onLongClick = { onToggleSelectItem(item) }
                                )
                                .testTag("vault_grid_item_${item.id}")
                        ) {
                            Image(
                                painter = rememberAsyncImagePainter(File(item.filePath)),
                                contentDescription = item.displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(if (isTileFocused) 2.dp else 1.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .then(dragModifier)
                            )

                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val strokePx = if (isTileFocused) 2.dp.toPx() else 1.dp.toPx()
                                val inset = strokePx / 2f
                                val cornerPx = 12.dp.toPx()
                                drawRoundRect(
                                    color = if (isTileFocused) accentColor else Color.White.copy(alpha = 0.22f),
                                    topLeft = Offset(inset, inset),
                                    size = Size(size.width - strokePx, size.height - strokePx),
                                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                                    style = Stroke(width = strokePx)
                                )
                                val barLen = (size.width - strokePx) * ttlFraction
                                if (barLen > 2f && !isTileFocused) {
                                    drawLine(
                                        color = barTint,
                                        start = Offset(cornerPx * 0.4f, inset),
                                        end = Offset((cornerPx * 0.4f + barLen).coerceAtMost(size.width - cornerPx * 0.4f), inset),
                                        strokeWidth = strokePx,
                                        cap = StrokeCap.Round
                                    )
                                }
                            }

                            if (!item.isTrashed && isTileFocused) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.65f))
                                        .clickable { onQuickCropItem(item) }
                                ) {
                                    Icon(Icons.Filled.CropFree, contentDescription = "Quick crop ${item.displayName}", tint = Color.White, modifier = Modifier.size(11.dp))
                                }
                            } else if (!item.isTrashed) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.58f))
                                ) {
                                    Icon(Icons.Filled.DragIndicator, contentDescription = "Drag to attach", tint = Color.White, modifier = Modifier.size(10.dp))
                                }
                            }

                            if (isTileSelected) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(IslandColors.AccentRed)
                                        .clickable { onDeleteOrTrashItem(item) }
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Delete", tint = Color.White, modifier = Modifier.size(10.dp))
                                }
                            }
                        }

                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (item.isTrashed) "Trash" else TimerEngine.formatDuration(remainingMs),
                            style = TextStyle(
                                color = if (item.isTrashed || remainingMs < 60_000L) IslandColors.AccentRed else IslandColors.TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfFilterPillStrip(
    selectedFilter: VaultFilter,
    active: List<VaultItemEntity>,
    trashed: List<VaultItemEntity>,
    videosCount: Int,
    accentColor: Color,
    onSelect: (VaultFilter) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .horizontalScroll(rememberScrollState())
    ) {
        VaultFilter.entries.forEach { filter ->
            val selected = selectedFilter == filter
            val count = when (filter) {
                VaultFilter.ALL -> active.size
                VaultFilter.SCREENSHOTS -> active.count { it.sourceType.contains("SCREENSHOT", ignoreCase = true) }
                VaultFilter.PHOTOS -> active.count { !it.sourceType.contains("SCREENSHOT", ignoreCase = true) }
                VaultFilter.VIDEOS -> videosCount
                VaultFilter.TRASH -> trashed.size
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(25.dp)
                    .clip(CircleShape)
                    .background(if (selected) accentColor.copy(alpha = 0.30f) else Color(0x1CFFFFFF))
                    .border(
                        0.85.dp,
                        if (selected) accentColor.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.18f),
                        CircleShape
                    )
                    .clickable { onSelect(filter) }
                    .padding(horizontal = 10.dp)
                    .testTag("vault_filter_${filter.name.lowercase()}")
            ) {
                Text(
                    text = if (filter == VaultFilter.VIDEOS && videosCount == 0) filter.label else "${filter.label} ($count)",
                    color = if (selected) Color.White else IslandColors.TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Rebuilt Batch-3 Liquid Glass Clipboard History Panel
 */
@Composable
fun ClipsIslandPanel(
    app: DynamicIslandApp,
    accentColor: Color,
    useGlass: Boolean = true
) {
    val clips by app.clipboardMonitor.historyFlow.collectAsState(initial = emptyList())
    val status by app.clipboardMonitor.lastCaptureStatus.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 152.dp, max = 216.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(28.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(status, color = IslandColors.TextSecondary, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            ModuleGlassCapsule(text = "Capture", accentColor = accentColor, active = true, heightDp = 26.dp) {
                app.soundManager.playTap()
                app.clipboardMonitor.captureIfAllowed(isForeground = true)
            }
        }

        Spacer(Modifier.height(6.dp))

        if (clips.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text("No clips captured in foreground yet", color = IslandColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                itemsIndexed(clips, key = { _, c -> c.id }) { idx, clip ->
                    var visible by remember(clip.id) { mutableStateOf(false) }
                    LaunchedEffect(clip.id) {
                        delay((idx * (MotionTokens.CONTENT_STAGGER_MS / 4)).toLong().coerceAtMost(MotionTokens.CONTENT_STAGGER_MS.toLong()))
                        visible = true
                    }
                    AnimatedVisibility(
                        visible = visible,
                        enter = fadeIn(tween(140)) + slideInVertically(tween(150)) { it / 3 }
                    ) {
                        ModuleGlassSurface(
                            accentColor = accentColor,
                            useGlass = useGlass,
                            shape = RoundedCornerShape(13.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    app.soundManager.playTap()
                                    app.clipboardMonitor.copyToClipboard(clip.content)
                                    app.islandController.showTransientBanner("Copied to clipboard")
                                }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.size(26.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.20f))
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = accentColor, modifier = Modifier.size(14.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(clip.content, color = IslandColors.TextPrimary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Rebuilt Batch-3 Liquid Glass Notes & Saved Links Panel
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotesIslandPanel(
    app: DynamicIslandApp,
    accentColor: Color,
    useGlass: Boolean = true
) {
    val notes by app.database.noteDao().observeAll().collectAsState(initial = emptyList())
    val links by app.database.savedLinkDao().observeAll().collectAsState(initial = emptyList())
    val incompleteTasks by app.database.taskDao().observeIncomplete().collectAsState(initial = emptyList())
    var editingId by remember { mutableStateOf<Long?>(null) }
    var isEditing by remember { mutableStateOf(false) }
    var showTasksMode by remember { mutableStateOf(false) }
    var draftText by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LaunchedEffect(isEditing, showTasksMode) {
        app.islandController.setKeyboardFocusNeeded(isEditing || showTasksMode)
    }

    fun persistDraft(text: String) {
        val clean = text.trim()
        scope.launch {
            if (clean.isEmpty()) {
                val curId = editingId
                if (curId != null && curId > 0L) {
                    app.database.noteDao().deleteById(curId)
                    editingId = null
                }
                return@launch
            }
            val title = clean.lineSequence().firstOrNull().orEmpty().take(36).ifBlank { "Untitled Note" }
            val savedId = app.database.noteDao().upsert(
                NoteEntity(
                    id = editingId ?: 0L,
                    title = title,
                    content = text,
                    updatedAt = System.currentTimeMillis()
                )
            )
            if (editingId == null || editingId == 0L) editingId = savedId
        }
    }

    AnimatedContent(
        targetState = isEditing,
        label = "notes_mode_switch",
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 152.dp, max = 216.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) { editing ->
        if (editing) {
            Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(28.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModuleGlassCapsule(text = "Notes", icon = Icons.AutoMirrored.Filled.ArrowBack, accentColor = IslandColors.AccentLime, heightDp = 26.dp) {
                        app.soundManager.playTap()
                        isEditing = false
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(IslandColors.AccentRed.copy(alpha = 0.20f))
                            .clickable {
                                app.soundManager.playCollapse()
                                val curId = editingId
                                if (curId != null && curId > 0L) scope.launch { app.database.noteDao().deleteById(curId) }
                                editingId = null; draftText = ""; isEditing = false
                            }
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete note", tint = IslandColors.AccentRed, modifier = Modifier.size(14.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                ModuleGlassSurface(
                    accentColor = IslandColors.AccentLime,
                    highlighted = true,
                    useGlass = useGlass,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    Box(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        if (draftText.isEmpty()) {
                            Text("Start typing — auto-saved...", color = IslandColors.TextTertiary, fontSize = 13.sp)
                        }
                        BasicTextField(
                            value = draftText,
                            onValueChange = { next ->
                                draftText = next
                                persistDraft(next)
                            },
                            textStyle = TextStyle(color = IslandColors.TextPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(IslandColors.AccentLime),
                            maxLines = 6,
                            modifier = Modifier
                                .fillMaxSize()
                                .onFocusChanged { if (it.isFocused) app.islandController.setKeyboardFocusNeeded(true) }
                        )
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(28.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0x18FFFFFF))
                            .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                            .padding(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (!showTasksMode) accentColor.copy(alpha = 0.30f) else Color.Transparent)
                                .clickable {
                                    app.soundManager.playTap()
                                    showTasksMode = false
                                }
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                                .testTag("island_notes_tab_pill")
                        ) {
                            Text("Notes (${notes.size})", color = if (!showTasksMode) Color.White else IslandColors.TextSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (showTasksMode) accentColor.copy(alpha = 0.30f) else Color.Transparent)
                                .clickable {
                                    app.soundManager.playTap()
                                    showTasksMode = true
                                }
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                                .testTag("island_tasks_tab_pill")
                        ) {
                            Text("Tasks (${incompleteTasks.size})", color = if (showTasksMode) Color.White else IslandColors.TextSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (!showTasksMode) {
                        ModuleGlassCapsule(text = "New note", icon = Icons.Filled.Add, accentColor = IslandColors.AccentLime, active = true, heightDp = 28.dp) {
                            app.soundManager.playTap()
                            editingId = null; draftText = ""; isEditing = true
                        }
                    }
                }

                Spacer(Modifier.height(5.dp))

                if (showTasksMode) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                        com.example.notes.TasksIslandCompactSection(
                            app = app,
                            accentColor = accentColor,
                            useGlass = useGlass,
                            onOpenFullTasks = {
                                app.soundManager.playTap()
                                runCatching {
                                    context.startActivity(
                                        Intent(context, com.example.MainActivity::class.java).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                        }
                                    )
                                }
                            }
                        )
                    }
                } else if (notes.isEmpty() && links.isEmpty()) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text("No notes yet", color = IslandColors.TextSecondary, fontSize = 12.sp)
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    ) {
                        items(links.take(2), key = { "link_${it.id}" }) { link ->
                            ModuleGlassSurface(
                                accentColor = accentColor,
                                useGlass = useGlass,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        app.soundManager.playTap()
                                        if (link.urlOrUri.startsWith("http")) {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.urlOrUri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            }
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Link, contentDescription = null, tint = accentColor, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("${link.itemType}: ${link.title}", color = IslandColors.TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        items(notes, key = { "note_${it.id}" }) { note ->
                            ModuleGlassSurface(
                                accentColor = IslandColors.AccentLime,
                                useGlass = useGlass,
                                shape = RoundedCornerShape(13.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            app.soundManager.playTap()
                                            editingId = note.id; draftText = note.content; isEditing = true
                                        },
                                        onLongClick = {
                                            app.soundManager.playCollapse()
                                            scope.launch { app.database.noteDao().deleteById(note.id) }
                                        }
                                    )
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(end = 10.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.5.dp)
                                            .height(28.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(IslandColors.AccentLime)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(note.title.ifBlank { "Untitled" }, color = IslandColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(note.content, color = IslandColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(text = timeFmt.format(Date(note.updatedAt)), color = IslandColors.TextTertiary, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Rebuilt Batch-3 Liquid Glass Voice Memo Recorder Panel (new-16-recorder inspired)
 */
@Composable
fun MemoIslandPanel(
    app: DynamicIslandApp,
    accentColor: Color,
    useGlass: Boolean = true
) {
    val ui by app.voiceMemoManager.uiState.collectAsState()
    val memos by app.voiceMemoManager.memosFlow.collectAsState(initial = emptyList())
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 152.dp, max = 216.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        val recAccent = if (ui.isRecording) IslandColors.AccentRed else accentColor
        ModuleGlassSurface(
            accentColor = recAccent,
            highlighted = ui.isRecording,
            useGlass = useGlass,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clickable {
                    if (ui.isRecording) {
                        app.soundManager.playTap()
                        app.voiceMemoManager.stopRecording()
                    } else if (!app.voiceMemoManager.startRecording()) {
                        app.soundManager.playError()
                        app.islandController.showTransientBanner("Grant Microphone permission in Setup Wizard")
                        Toast.makeText(context, "Grant Microphone permission in Setup Wizard", Toast.LENGTH_SHORT).show()
                    } else {
                        app.soundManager.playTap()
                    }
                }
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(28.dp)
                            .drawBehind {
                                drawCircle(
                                    brush = Brush.radialGradient(colors = listOf(recAccent.copy(alpha = 0.42f), Color.Transparent)),
                                    radius = size.minDimension * 0.72f
                                )
                            }
                            .clip(CircleShape)
                            .background(recAccent.copy(alpha = 0.28f))
                            .border(0.8.dp, recAccent.copy(alpha = 0.80f), CircleShape)
                    ) {
                        Icon(
                            imageVector = if (ui.isRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = "Voice Memo",
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = if (ui.isRecording) "REC · ${TimerEngine.formatDuration(ui.recordingElapsedMs)}" else "Record Voice Memo",
                        color = if (ui.isRecording) IslandColors.AccentRed else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = if (ui.isRecording) "Tap to stop" else "Ready",
                    color = IslandColors.TextSecondary,
                    fontSize = 11.sp
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        if (memos.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text("No voice memos recorded yet", color = IslandColors.TextSecondary, fontSize = 12.sp)
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                items(memos, key = { it.id }) { memo ->
                    val isPlayingThis = ui.playingMemoId == memo.id && ui.isPlaying
                    ModuleGlassSurface(
                        accentColor = accentColor,
                        highlighted = isPlayingThis,
                        useGlass = useGlass,
                        shape = RoundedCornerShape(13.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(accentColor.copy(alpha = if (isPlayingThis) 0.34f else 0.18f))
                                    .clickable {
                                        app.soundManager.playTap()
                                        app.voiceMemoManager.togglePlayMemo(memo)
                                    }
                            ) {
                                Icon(
                                    imageVector = if (isPlayingThis) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = "Play memo",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(memo.title, color = IslandColors.TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(TimerEngine.formatDuration(memo.durationMs), color = IslandColors.TextSecondary, fontSize = 11.sp)
                            Spacer(Modifier.width(6.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable { app.soundManager.playTap(); app.voiceMemoManager.deleteMemo(memo) }
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete memo", tint = IslandColors.TextSecondary, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Rebuilt Batch-3 Liquid Glass Alerts / Notification Inbox Panel (new-09-inbox-otp mockup):
 * - Frosted search filter capsule + backlit unread count + Grouped/All & Clear capsules
 * - Hero frosted Download cards with glowing fill tracks
 * - Hero frosted Grouped & Flat Notification Cards with OTP 6-digit backlit Copy capsule & 64dp attachment preview
 */
@Composable
fun AlertsIslandPanel(
    app: DynamicIslandApp,
    state: IslandState,
    accentColor: Color,
    useGlass: Boolean = true
) {
    val settings by app.settingsRepository.settingsState.collectAsState()
    val scope = rememberCoroutineScope()
    val expandedApps = remember { mutableStateMapOf<String, Boolean>() }
    var searchQuery by remember { mutableStateOf("") }

    val downloads = remember(state.activityQueue) {
        state.activityQueue.filterIsInstance<IslandActivity.DownloadProgress>()
    }
    val filteredNotifs = remember(state.notificationsHistory, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) state.notificationsHistory
        else state.notificationsHistory.filter {
            it.appName.contains(q, ignoreCase = true) ||
                it.title.contains(q, ignoreCase = true) ||
                it.text.contains(q, ignoreCase = true)
        }
    }
    val filteredAlerts = remember(state.alertsHistory, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) state.alertsHistory
        else state.alertsHistory.filter {
            it.title.contains(q, ignoreCase = true) || it.subtitle.contains(q, ignoreCase = true)
        }
    }
    val groupedNotifs = remember(filteredNotifs) {
        filteredNotifs.groupBy { it.packageName }
    }
    val totalCount = filteredNotifs.size + filteredAlerts.size + downloads.size

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 152.dp, max = 216.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(26.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Inbox", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                if (totalCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.28f))
                            .border(0.75.dp, accentColor.copy(alpha = 0.70f), CircleShape)
                            .padding(horizontal = 7.dp, vertical = 1.dp)
                    ) {
                        Text(totalCount.toString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (settings.notifInboxGrouped) accentColor.copy(alpha = 0.26f) else Color(0x1CFFFFFF))
                        .border(
                            0.75.dp,
                            if (settings.notifInboxGrouped) accentColor.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.18f),
                            CircleShape
                        )
                        .clickable {
                            app.soundManager.playTap()
                            scope.launch { app.settingsRepository.update { it.copy(notifInboxGrouped = !it.notifInboxGrouped) } }
                        }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("alerts_grouped_toggle")
                ) {
                    Text(
                        text = if (settings.notifInboxGrouped) "Grouped" else "All",
                        color = if (settings.notifInboxGrouped) Color.White else IslandColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (state.undoableClearedInbox != null) {
                    Text(
                        text = "Undo",
                        color = IslandColors.AccentLime,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { app.islandController.undoInboxClear() }
                    )
                }
                if (state.notificationsHistory.isNotEmpty() || state.alertsHistory.isNotEmpty()) {
                    Text(
                        text = "Clear all",
                        color = IslandColors.AccentRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(IslandColors.AccentRed.copy(alpha = 0.14f))
                            .clickable { app.islandController.clearInboxWithUndo() }
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))

        // Frosted Inbox Search Capsule
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(CircleShape)
                .background(if (!useGlass) Color(0xFF1F222A) else Color(0x1CFFFFFF))
                .border(0.8.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                .padding(horizontal = 10.dp)
        ) {
            Icon(Icons.Filled.Search, contentDescription = "Filter inbox", tint = accentColor, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (searchQuery.isEmpty()) {
                    Text("Search notifications…", color = IslandColors.TextTertiary, fontSize = 12.sp)
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(color = IslandColors.TextPrimary, fontSize = 12.sp),
                    cursorBrush = SolidColor(accentColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) app.islandController.setKeyboardFocusNeeded(true) }
                        .testTag("alerts_search_input")
                )
            }
            if (searchQuery.isNotEmpty()) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Clear search",
                    tint = IslandColors.TextSecondary,
                    modifier = Modifier.size(14.dp).clickable { searchQuery = "" }
                )
            }
        }

        Spacer(Modifier.height(5.dp))

        if (totalCount == 0) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    text = if (searchQuery.isBlank()) "No notifications right now" else "No matching notifications",
                    color = IslandColors.TextSecondary,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                items(downloads, key = { "dl_${it.id}" }) { dl ->
                    val frac = if (dl.max > 0) (dl.progress.toFloat() / dl.max.toFloat()).coerceIn(0f, 1f) else 0f
                    val pct = (frac * 100).toInt()
                    ModuleGlassSurface(
                        accentColor = accentColor,
                        highlighted = true,
                        useGlass = useGlass,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Download, contentDescription = null, tint = accentColor, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(7.dp))
                                Text(dl.title, color = IslandColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(if (dl.max > 0) "$pct%" else "Saving", color = accentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            val speedOrEta = listOf(dl.speedText, dl.etaText).filter { it.isNotBlank() }.joinToString(" · ")
                            if (speedOrEta.isNotBlank()) {
                                Text(speedOrEta, color = IslandColors.TextSecondary, fontSize = 10.sp, maxLines = 1, modifier = Modifier.padding(start = 22.dp))
                            }
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(frac.coerceAtLeast(0.06f))
                                        .clip(CircleShape)
                                        .background(Brush.horizontalGradient(listOf(accentColor, Color.White.copy(alpha = 0.90f))))
                                )
                            }
                        }
                    }
                }

                if (settings.notifInboxGrouped) {
                    groupedNotifs.forEach { (pkg, itemsForApp) ->
                        val first = itemsForApp.first()
                        val isExpanded = expandedApps[pkg] == true || searchQuery.isNotBlank()
                        item(key = "grp_$pkg") {
                            ModuleGlassSurface(
                                accentColor = accentColor,
                                useGlass = useGlass,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 34.dp)
                                            .pointerInput(pkg) {
                                                var dx = 0f
                                                detectHorizontalDragGestures(
                                                    onDragStart = { dx = 0f },
                                                    onHorizontalDrag = { _, d -> dx += d },
                                                    onDragEnd = { if (dx < -72f) app.islandController.dismissAppGroup(pkg) }
                                                )
                                            }
                                            .clickable { expandedApps[pkg] = !isExpanded }
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.size(24.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.22f))
                                        ) {
                                            Icon(Icons.Filled.Notifications, contentDescription = null, tint = accentColor, modifier = Modifier.size(13.dp))
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${first.appName.ifBlank { pkg }} (${itemsForApp.size})",
                                                color = IslandColors.TextPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (!isExpanded) {
                                                Text(
                                                    text = first.title.ifBlank { first.text },
                                                    color = IslandColors.TextSecondary,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                            contentDescription = if (isExpanded) "Collapse" else "Expand",
                                            tint = IslandColors.TextSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }

                                    if (isExpanded) {
                                        Spacer(Modifier.height(4.dp))
                                        itemsForApp.forEach { n ->
                                            val otp = OtpExtractor.extract(n.title, n.text)
                                            val bigPic = remember(n.id, n.hasPicture) {
                                                if (n.hasPicture) NotificationMediaCache.getPicture(n.id)?.takeIf { !it.isRecycled } else null
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Color.White.copy(alpha = 0.05f))
                                                    .pointerInput(n.id) {
                                                        var dx = 0f
                                                        detectHorizontalDragGestures(
                                                            onDragStart = { dx = 0f },
                                                            onHorizontalDrag = { _, d -> dx += d },
                                                            onDragEnd = { if (dx < -64f) app.islandController.dismissNotificationById(n.id) }
                                                        )
                                                    }
                                                    .clickable {
                                                        app.soundManager.playTap()
                                                        app.searchEngine.launchApp(n.packageName)
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(n.title, color = IslandColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        if (n.text.isNotBlank()) {
                                                            Text(n.text, color = IslandColors.TextSecondary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                        }
                                                    }
                                                    if (otp != null) {
                                                        Spacer(Modifier.width(6.dp))
                                                        ModuleGlassCapsule(
                                                            text = "Copy $otp",
                                                            icon = Icons.Filled.ContentCopy,
                                                            accentColor = accentColor,
                                                            active = true,
                                                            heightDp = 28.dp
                                                        ) {
                                                             app.soundManager.playCopy()
                                                             app.clipboardMonitor.copySensitiveOtp(otp)
                                                             app.islandController.showTransientBanner("Sensitive verification code copied")
                                                        }
                                                    }
                                                }
                                                if (bigPic != null) {
                                                    Spacer(Modifier.height(4.dp))
                                                    Image(
                                                        bitmap = bigPic.asImageBitmap(),
                                                        contentDescription = "Notification attachment",
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(64.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .border(0.75.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.height(3.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(filteredNotifs, key = { "flat_${it.id}" }) { n ->
                        val otp = OtpExtractor.extract(n.title, n.text)
                        val bigPic = remember(n.id, n.hasPicture) {
                            if (n.hasPicture) NotificationMediaCache.getPicture(n.id)?.takeIf { !it.isRecycled } else null
                        }
                        ModuleGlassSurface(
                            accentColor = accentColor,
                            highlighted = otp != null,
                            useGlass = useGlass,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(n.id) {
                                    var dx = 0f
                                    detectHorizontalDragGestures(
                                        onDragStart = { dx = 0f },
                                        onHorizontalDrag = { _, d -> dx += d },
                                        onDragEnd = { if (dx < -64f) app.islandController.dismissNotificationById(n.id) }
                                    )
                                }
                                .clickable {
                                    app.soundManager.playTap()
                                    app.searchEngine.launchApp(n.packageName)
                                }
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.size(26.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.20f))
                                    ) {
                                        Icon(Icons.Filled.Notifications, contentDescription = null, tint = accentColor, modifier = Modifier.size(14.dp))
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(n.appName.ifBlank { n.packageName }, color = accentColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        Text(n.title, color = IslandColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (n.text.isNotBlank()) {
                                            Text(n.text, color = IslandColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (otp != null) {
                                        Spacer(Modifier.width(6.dp))
                                        ModuleGlassCapsule(
                                            text = "Copy $otp",
                                            icon = Icons.Filled.ContentCopy,
                                            accentColor = accentColor,
                                            active = true,
                                            heightDp = 28.dp
                                        ) {
                                            app.soundManager.playCopy()
                                            app.clipboardMonitor.copyToClipboard(otp)
                                            app.islandController.showTransientBanner("Copied OTP")
                                        }
                                    }
                                }
                                if (bigPic != null) {
                                    Spacer(Modifier.height(5.dp))
                                    Image(
                                        bitmap = bigPic.asImageBitmap(),
                                        contentDescription = "Notification attachment",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(64.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .border(0.75.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
                                    )
                                }
                            }
                        }
                    }
                }

                items(filteredAlerts, key = { it.id }) { alert ->
                    val aColor = if (alert.kind == AlertKind.LOW_BATTERY) IslandColors.AccentRed else accentColor
                    ModuleGlassSurface(
                        accentColor = aColor,
                        useGlass = useGlass,
                        shape = RoundedCornerShape(13.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(alert.id) {
                                var totalDrag = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { totalDrag = 0f },
                                    onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                                    onDragEnd = { if (totalDrag < -72f) app.islandController.dismissActiveNotification() }
                                )
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(24.dp).clip(CircleShape).background(aColor.copy(alpha = 0.20f))
                            ) {
                                Icon(Icons.Filled.Notifications, contentDescription = null, tint = aColor, modifier = Modifier.size(13.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(alert.title, color = IslandColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(alert.subtitle, color = IslandColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Follow-up #18 §1: Resolves the island Tools panel quick-toggle grid.
 * Always excludes [QuickToggleType.SELECT_OCR], [QuickToggleType.VAULT_CAPTURE], and
 * [QuickToggleType.LOCK_SCREEN] regardless of [lockScreenActionEnabled] so the default grid is
 * 6 tiles (2 aligned rows of 3, content height 170 dp <= 220 dp cap, zero scroll).
 * The lock action remains reachable from the app's Tools-tab "Lock Screen" bento tile and Settings toggle.
 */
internal fun resolveToolsGridToggles(
    includedQuickToggles: List<QuickToggleType>,
    lockScreenActionEnabled: Boolean
): List<QuickToggleType> {
    @Suppress("UNUSED_EXPRESSION")
    lockScreenActionEnabled
    return includedQuickToggles.filter {
        it != QuickToggleType.SELECT_OCR &&
            it != QuickToggleType.VAULT_CAPTURE &&
            it != QuickToggleType.LOCK_SCREEN
    }
}

/**
 * Follow-up #18 §4b: Pure helper toggling [packageName] in the saved floating-window apps list.
 */
internal fun toggleFloatingAppPackage(
    current: List<String>,
    packageName: String
): List<String> = if (packageName in current) {
    current.filterNot { it == packageName }
} else {
    current + packageName
}

/**
 * Follow-up #18 §4b: Returns true when tapping [packageName] should launch in a floating window.
 */
internal fun shouldLaunchAppFloating(
    packageName: String,
    settings: IslandSettings,
    forceFloating: Boolean = false
): Boolean = forceFloating || (settings.floatingEnabled && packageName in settings.floatingAppPackages)

/**
 * Follow-up #18 §4b: MIUI-style in-island floating-window apps sidebar & picker.
 * Lives behind the Search/Apps panel "FLOAT" chip (does not add a tile to the 6-tile Tools grid).
 */
@Composable
internal fun FloatingAppsPickerSidebar(
    apps: List<LaunchableApp>,
    floatingPackages: List<String>,
    floatingSet: Set<String>,
    accentColor: Color,
    onTogglePackage: (String) -> Unit,
    onLaunchFloating: (LaunchableApp) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pickedApps = remember(apps, floatingPackages) {
        val map = apps.associateBy { it.packageName }
        floatingPackages.mapNotNull { map[it] }
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("floating_apps_picker_sheet")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Floating Apps (${floatingPackages.size})",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Done",
                color = accentColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onClose)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("floating_apps_picker_done")
            )
        }
        if (pickedApps.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("floating_apps_launch_strip")
            ) {
                pickedApps.forEach { target ->
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.24f))
                            .border(0.8.dp, accentColor.copy(alpha = 0.6f), CircleShape)
                            .clickable { onLaunchFloating(target) }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("floating_launch_chip_${target.packageName}")
                    ) {
                        Text(
                            text = target.label,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            if (apps.isEmpty()) {
                Text(
                    text = "Loading installed apps…",
                    color = IslandColors.TextSecondary,
                    fontSize = 10.sp
                )
            } else {
                apps.forEach { item ->
                    val selected = item.packageName in floatingSet
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) accentColor.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.03f)
                            )
                            .clickable { onTogglePackage(item.packageName) }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                            .testTag("floating_pick_row_${item.packageName}")
                    ) {
                        Text(
                            text = item.label,
                            color = Color.White,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (selected) "FLOAT ON" else "ADD",
                            color = if (selected) accentColor else IslandColors.TextSecondary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}


