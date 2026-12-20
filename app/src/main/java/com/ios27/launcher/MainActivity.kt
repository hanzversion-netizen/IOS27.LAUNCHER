package com.ios27.launcher

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            IOS27LauncherRoot()
        }
    }
}

@Composable
fun IOS27LauncherRoot() {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var tick by remember { mutableStateOf(0L) }
    var phase by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick = System.currentTimeMillis()
            phase += 0.18f
        }
    }
    val timeStr = remember(tick) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(tick)) }

    var allApps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    LaunchedEffect(Unit) {
        allApps = AppScanner.scan(context)
    }

    // Preferences
    var wallpaperId by remember { mutableStateOf(Prefs.getInt(context, "wallpaper", 7)) }
    var homeWallpaperFile by remember { mutableStateOf(Prefs.getString(context, "home_wallpaper_file", "")) }
    var iconStyle by remember { mutableStateOf(Prefs.getString(context, "icon_style", "IOS27_GLASS")) }
    var iconPackPkg by remember { mutableStateOf(Prefs.getString(context, "icon_pack_pkg", "default")) }
    var iconSizeDp by remember { mutableStateOf(Prefs.getInt(context, "icon_size", 54)) }
    var gridCols by remember { mutableStateOf(Prefs.getInt(context, "grid_cols", 4)) }
    var showLabels by remember { mutableStateOf(Prefs.getBool(context, "show_labels", true)) }
    var textSizeSp by remember { mutableStateOf(Prefs.getInt(context, "text_size", 11)) }
    var glassAlpha by remember { mutableStateOf(Prefs.getFloat(context, "glass_alpha", 0.18f)) }
    var darkMode by remember { mutableStateOf(Prefs.getBool(context, "dark_mode", true)) }
    var showWidgets by remember { mutableStateOf(Prefs.getBool(context, "show_widgets", true)) }
    var assistiveTouch by remember { mutableStateOf(Prefs.getBool(context, "assistive_touch", false)) }
    var hiddenApps by remember { mutableStateOf(Prefs.getStringSet(context, "hidden_apps")) }
    var folderApps by remember {
        mutableStateOf(
            Prefs.getStringSet(
                context,
                "folder_apps",
                setOf(
                    "com.android.dialer", "com.android.mms", "com.android.camera",
                    "com.android.settings", "com.android.calculator2", "com.android.deskclock",
                    "com.android.calendar", "com.android.gallery3d", "com.android.documentsui",
                    "com.android.contacts"
                )
            )
        )
    }
    var customNamesRaw by remember { mutableStateOf(Prefs.getString(context, "custom_names", "")) }
    var dockRaw by remember { mutableStateOf(Prefs.getString(context, "dock_packages", "")) }
    var iconPackRefresh by remember { mutableStateOf(0) }

    val customNames = remember(customNamesRaw) {
        val m = HashMap<String, String>()
        customNamesRaw.split("\n").forEach { line ->
            val idx = line.indexOf('=')
            if (idx > 0) m[line.substring(0, idx)] = line.substring(idx + 1)
        }
        m
    }

    fun updateHidden(pkg: String, hide: Boolean) {
        val next = hiddenApps.toMutableSet()
        if (hide) next.add(pkg) else next.remove(pkg)
        hiddenApps = next
        Prefs.putStringSet(context, "hidden_apps", next)
    }

    fun renameApp(pkg: String, newName: String) {
        val m = HashMap(customNames)
        if (newName.isBlank()) m.remove(pkg) else m[pkg] = newName
        val out = m.entries.joinToString("\n") { "${it.key}=${it.value}" }
        customNamesRaw = out
        Prefs.putString(context, "custom_names", out)
    }

    fun toggleFolderApp(pkg: String) {
        val next = folderApps.toMutableSet()
        if (next.contains(pkg)) next.remove(pkg) else next.add(pkg)
        folderApps = next
        Prefs.putStringSet(context, "folder_apps", next)
    }

    val dockApps = remember(allApps, dockRaw) {
        resolveDockApps(allApps, dockRaw)
    }

    fun setDockApps(pkgs: List<String>) {
        val raw = pkgs.take(4).joinToString(",")
        dockRaw = raw
        Prefs.putString(context, "dock_packages", raw)
    }

    var showControlCenter by remember { mutableStateOf(false) }
    var showNotificationCenter by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showCalculator by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }
    var showClockApp by remember { mutableStateOf(false) }
    var showWeatherApp by remember { mutableStateOf(false) }
    var showFilesApp by remember { mutableStateOf(false) }
    var showSpotlight by remember { mutableStateOf(false) }
    var spotlightQuery by remember { mutableStateOf("") }
    var openFolder by remember { mutableStateOf(false) }
    var contextApp by remember { mutableStateOf<AppEntry?>(null) }
    var islandExpanded by remember { mutableStateOf(false) }

    var pendingIconApp by remember { mutableStateOf<AppEntry?>(null) }
    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null && pendingIconApp != null) {
            try {
                val bmp = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it)
                }
                if (bmp != null) {
                    IconEngine.saveCustomIcon(context, pendingIconApp!!.packageName, bmp)
                    iconPackRefresh++
                }
            } catch (_: Exception) {}
        }
        pendingIconApp = null
    }

    val homeWpPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val saved = saveWallpaperToInternal(context, uri, "home_wallpaper.png")
            if (saved != null) {
                homeWallpaperFile = saved
                Prefs.putString(context, "home_wallpaper_file", saved)
            }
        }
    }

    val lockWpPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            saveWallpaperToInternal(context, uri, "lock_wallpaper.png")
        }
    }

    val visibleApps = remember(allApps, hiddenApps, customNamesRaw, folderApps) {
        allApps.filter { it.packageName !in hiddenApps }
            .map { app ->
                val renamed = customNames[app.packageName]
                if (renamed.isNullOrBlank()) app else app.copy(label = renamed)
            }
    }
    val homeGridApps = remember(visibleApps, folderApps, dockApps) {
        val dockPkgs = dockApps.map { it.packageName }.toSet()
        visibleApps.filter { it.packageName !in folderApps && it.packageName !in dockPkgs }
    }

    BackHandler(enabled = showControlCenter || showNotificationCenter || showSettings || showSpotlight || openFolder || contextApp != null || showCalculator || showNotes || showClockApp || showWeatherApp || showFilesApp) {
        when {
            contextApp != null -> contextApp = null
            openFolder -> openFolder = false
            showControlCenter -> showControlCenter = false
            showNotificationCenter -> showNotificationCenter = false
            showSpotlight -> { showSpotlight = false; spotlightQuery = "" }
            showCalculator -> showCalculator = false
            showNotes -> showNotes = false
            showClockApp -> showClockApp = false
            showWeatherApp -> showWeatherApp = false
            showFilesApp -> showFilesApp = false
            showSettings -> showSettings = false
            else -> {}
        }
    }

    Box(Modifier.fillMaxSize()) {
        // WALLPAPER
        val customBmp = remember(homeWallpaperFile) {
            if (homeWallpaperFile.isNotBlank() && File(homeWallpaperFile).exists()) {
                try { BitmapFactory.decodeFile(homeWallpaperFile)?.asImageBitmap() } catch (_: Exception) { null }
            } else null
        }
        if (customBmp != null) {
            Image(
                bitmap = customBmp,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                WallpaperEngine.drawGradient(
                    drawContext.canvas.nativeCanvas,
                    size.width,
                    size.height,
                    wallpaperId,
                    phase
                )
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = if (darkMode) 0.25f else 0.08f),
                            Color.Transparent,
                            Color.Black.copy(alpha = if (darkMode) 0.40f else 0.16f)
                        )
                    )
                )
        )

        // MAIN CONTENT
        Column(Modifier.fillMaxSize()) {
            TopBarIsland(
                timeStr = timeStr,
                islandExpanded = islandExpanded,
                onIslandClick = {
                    islandExpanded = !islandExpanded
                    if (islandExpanded) showControlCenter = true
                },
                onLeftClick = { showNotificationCenter = true },
                onRightClick = { showControlCenter = true }
            )

            val pagerState = rememberPagerState(pageCount = { 2 })

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f)
            ) { page ->
                if (page == 0) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridCols),
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (showWidgets) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                ClockCalendarWidget(timeStr = timeStr)
                            }
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    BatteryStatusWidget(Modifier.weight(1f))
                                    NotesMusicWidget(
                                        modifier = Modifier.weight(1f),
                                        onNotesClick = { showNotes = true },
                                        onMusicClick = { showControlCenter = true }
                                    )
                                }
                            }
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                BuiltInAppsRow(
                                    onClock = { showClockApp = true },
                                    onWeather = { showWeatherApp = true },
                                    onCalc = { showCalculator = true },
                                    onFiles = { showFilesApp = true },
                                    onLock = {
                                        try {
                                            context.startActivity(
                                                Intent(context, LockScreenActivity::class.java)
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        } catch (_: Exception) {}
                                    }
                                )
                            }
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Spacer(Modifier.height(2.dp))
                            }
                        }

                        item {
                            FolderIcon(count = folderApps.size, onClick = { openFolder = true })
                        }

                        items(homeGridApps, key = { it.packageName }) { app ->
                            AppIconView(
                                app = app,
                                style = iconStyle,
                                packPkg = iconPackPkg,
                                sizeDp = iconSizeDp,
                                labelSizeSp = textSizeSp,
                                showLabel = showLabels,
                                refreshKey = iconPackRefresh,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    AppScanner.launch(context, app)
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    contextApp = app
                                }
                            )
                        }

                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridCols),
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column {
                                Spacer(Modifier.height(4.dp))
                                Text("App Library", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                Text("${visibleApps.size} aplikasi terpasang", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                        items(visibleApps, key = { "lib_${it.packageName}" }) { app ->
                            AppIconView(
                                app = app,
                                style = iconStyle,
                                packPkg = iconPackPkg,
                                sizeDp = iconSizeDp,
                                labelSizeSp = textSizeSp,
                                showLabel = showLabels,
                                refreshKey = iconPackRefresh,
                                onClick = { AppScanner.launch(context, app) },
                                onLongClick = { contextApp = app }
                            )
                        }
                    }
                }
            }

            // Page dots
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(6.dp).clip(CircleShape)
                        .background(if (pagerState.currentPage == 0) Color.White else Color.White.copy(alpha = 0.4f))
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(6.dp).clip(CircleShape)
                        .background(if (pagerState.currentPage == 1) Color.White else Color.White.copy(alpha = 0.4f))
                )
            }

            // Spotlight pill
            Box(
                Modifier
                    .padding(horizontal = 48.dp)
                    .fillMaxWidth()
                    .height(34.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White.copy(alpha = glassAlpha + 0.06f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
                    .clickable { showSpotlight = true },
                contentAlignment = Alignment.Center
            ) {
                Text("🔍  Search", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
            }

            DockBar(
                dockApps = dockApps,
                style = iconStyle,
                packPkg = iconPackPkg,
                sizeDp = 52,
                glassAlpha = glassAlpha,
                refreshKey = iconPackRefresh,
                onAppClick = { AppScanner.launch(context, it) },
                onAppLongClick = { contextApp = it }
            )
        }

        // ASSISTIVE TOUCH
        if (assistiveTouch) {
            AssistiveTouchButton(
                onOpenControl = { showControlCenter = true },
                onOpenNotif = { showNotificationCenter = true },
                onOpenSettings = { showSettings = true },
                onOpenLock = {
                    try {
                        context.startActivity(
                            Intent(context, LockScreenActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Exception) {}
                },
                onOpenCalc = { showCalculator = true },
                onOpenNotes = { showNotes = true }
            )
        }

        // FOLDER OVERLAY
        AnimatedVisibility(visible = openFolder, enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.9f), exit = fadeOut(tween(150))) {
            GlassOverlay(title = "Folder iOS", onClose = { openFolder = false }) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val inFolder = visibleApps.filter { it.packageName in folderApps }
                    items(inFolder, key = { "fold_${it.packageName}" }) { app ->
                        AppIconView(
                            app = app,
                            style = iconStyle,
                            packPkg = iconPackPkg,
                            sizeDp = iconSizeDp,
                            labelSizeSp = textSizeSp,
                            showLabel = showLabels,
                            refreshKey = iconPackRefresh,
                            onClick = { AppScanner.launch(context, app) },
                            onLongClick = { contextApp = app }
                        )
                    }
                    if (inFolder.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                "Folder kosong. Tekan lama ikon aplikasi lalu pilih 'Masukkan ke Folder'.",
                                color = Color.White.copy(alpha = 0.7f),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        // SPOTLIGHT
        AnimatedVisibility(visible = showSpotlight, enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.92f), exit = fadeOut(tween(140))) {
            val results = visibleApps.filter {
                spotlightQuery.isBlank() || it.label.contains(spotlightQuery, true) || it.packageName.contains(spotlightQuery, true)
            }.take(40)
            GlassOverlay(title = "Spotlight Search", onClose = { showSpotlight = false; spotlightQuery = "" }) {
                OutlinedTextField(
                    value = spotlightQuery,
                    onValueChange = { spotlightQuery = it },
                    placeholder = { Text("Cari aplikasi...", color = Color.White.copy(alpha = 0.6f)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = Color.White.copy(alpha = 0.1f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.1f),
                        cursorColor = Color.White
                    )
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(results) { app ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .clickable {
                                    AppScanner.launch(context, app)
                                    showSpotlight = false
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val bmp = remember(app.packageName, iconPackRefresh) {
                                IconEngine.loadIcon(context, app, iconStyle, iconPackPkg, 96)
                            }
                            Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(40.dp))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(app.label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Text(app.packageName, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // CONTEXT MENU
        contextApp?.let { app ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { contextApp = null },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    Modifier
                        .padding(24.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(Color(0xEE1C1C1E))
                        .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(28.dp))
                        .clickable(enabled = false) {}
                        .padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val bmp = remember(app.packageName, iconPackRefresh) {
                            IconEngine.loadIcon(context, app, iconStyle, iconPackPkg, 144)
                        }
                        Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(56.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(app.label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text(app.packageName, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    ContextAction("Buka Aplikasi") { contextApp = null; AppScanner.launch(context, app) }
                    ContextAction("Ganti Ikon (dari Galeri)") {
                        pendingIconApp = app
                        contextApp = null
                        iconPicker.launch("image/*")
                    }
                    ContextAction("Ganti Nama") {
                        val newName = if (app.label.endsWith(" ✎")) app.label.removeSuffix(" ✎") else app.label + " ✎"
                        renameApp(app.packageName, newName)
                        contextApp = null
                    }
                    ContextAction(if (app.packageName in folderApps) "Keluarkan dari Folder" else "Masukkan ke Folder") {
                        toggleFolderApp(app.packageName)
                        contextApp = null
                    }
                    ContextAction("Sembunyikan dari Home") {
                        updateHidden(app.packageName, true)
                        contextApp = null
                    }
                    ContextAction("Info Aplikasi") {
                        contextApp = null
                        AppScanner.openAppInfo(context, app.packageName)
                    }
                    ContextAction("Uninstall") {
                        contextApp = null
                        AppScanner.uninstall(context, app.packageName)
                    }
                }
            }
        }

        // CONTROL CENTER
        AnimatedVisibility(visible = showControlCenter, enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.94f), exit = fadeOut(tween(150))) {
            ControlCenterOverlay(
                glassAlpha = glassAlpha,
                onClose = { showControlCenter = false },
                onOpenSettings = { showControlCenter = false; showSettings = true },
                onOpenLock = {
                    showControlCenter = false
                    try {
                        context.startActivity(
                            Intent(context, LockScreenActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Exception) {}
                }
            )
        }

        // NOTIFICATION CENTER
        AnimatedVisibility(visible = showNotificationCenter, enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.95f), exit = fadeOut(tween(150))) {
            NotificationCenterOverlay(glassAlpha = glassAlpha, onClose = { showNotificationCenter = false })
        }

        // SETTINGS
        AnimatedVisibility(visible = showSettings, enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.94f), exit = fadeOut(tween(150))) {
            SettingsOverlay(
                wallpaperId = wallpaperId,
                onWallpaperSelect = { id ->
                    wallpaperId = id
                    homeWallpaperFile = ""
                    Prefs.putInt(context, "wallpaper", id)
                    Prefs.putString(context, "home_wallpaper_file", "")
                },
                onPickHomeWallpaper = { homeWpPicker.launch("image/*") },
                onPickLockWallpaper = { lockWpPicker.launch("image/*") },
                iconStyle = iconStyle,
                onIconStyleChange = {
                    iconStyle = it
                    Prefs.putString(context, "icon_style", it)
                    IconEngine.clearCache()
                    iconPackRefresh++
                },
                iconPackPkg = iconPackPkg,
                onIconPackChange = {
                    iconPackPkg = it
                    Prefs.putString(context, "icon_pack_pkg", it)
                    IconEngine.clearCache()
                    iconPackRefresh++
                },
                iconSizeDp = iconSizeDp,
                onIconSizeChange = { iconSizeDp = it; Prefs.putInt(context, "icon_size", it) },
                textSizeSp = textSizeSp,
                onTextSizeChange = { textSizeSp = it; Prefs.putInt(context, "text_size", it) },
                gridCols = gridCols,
                onGridColsChange = { gridCols = it; Prefs.putInt(context, "grid_cols", it) },
                showLabels = showLabels,
                onShowLabelsChange = { showLabels = it; Prefs.putBool(context, "show_labels", it) },
                glassAlpha = glassAlpha,
                onGlassAlphaChange = { glassAlpha = it; Prefs.putFloat(context, "glass_alpha", it) },
                darkMode = darkMode,
                onDarkModeChange = { darkMode = it; Prefs.putBool(context, "dark_mode", it) },
                showWidgets = showWidgets,
                onShowWidgetsChange = { showWidgets = it; Prefs.putBool(context, "show_widgets", it) },
                assistiveTouch = assistiveTouch,
                onAssistiveTouchChange = { assistiveTouch = it; Prefs.putBool(context, "assistive_touch", it) },
                allApps = allApps,
                dockApps = dockApps,
                onSetDock = { setDockApps(it) },
                hiddenApps = hiddenApps,
                onRestoreHidden = {
                    hiddenApps = emptySet()
                    Prefs.putStringSet(context, "hidden_apps", emptySet())
                },
                onOpenControlCenter = { showSettings = false; showControlCenter = true },
                onOpenNotifCenter = { showSettings = false; showNotificationCenter = true },
                onOpenLockScreen = {
                    showSettings = false
                    try {
                        context.startActivity(
                            Intent(context, LockScreenActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Exception) {}
                },
                onOpenCalculator = { showSettings = false; showCalculator = true },
                onOpenNotes = { showSettings = false; showNotes = true },
                onClose = { showSettings = false }
            )
        }

        // BUILT-IN APPS
        AnimatedVisibility(visible = showCalculator, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
            CalculatorOverlay(onClose = { showCalculator = false })
        }
        AnimatedVisibility(visible = showNotes, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
            NotesOverlay(onClose = { showNotes = false })
        }
        AnimatedVisibility(visible = showClockApp, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
            ClockOverlay(onClose = { showClockApp = false })
        }
        AnimatedVisibility(visible = showWeatherApp, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
            WeatherOverlay(onClose = { showWeatherApp = false })
        }
        AnimatedVisibility(visible = showFilesApp, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
            FilesOverlay(allApps = allApps, onClose = { showFilesApp = false })
        }
    }
}

// ============================================================
// COMPONENTS
// ============================================================

@Composable
private fun TopBarIsland(
    timeStr: String,
    islandExpanded: Boolean,
    onIslandClick: () -> Unit,
    onLeftClick: () -> Unit,
    onRightClick: () -> Unit
) {
    val battery = rememberBatteryPercent()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            timeStr,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable { onLeftClick() }
        )
        Box(
            Modifier
                .width(if (islandExpanded) 160.dp else 108.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color.Black)
                .border(0.8.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(18.dp))
                .clickable { onIslandClick() },
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF30D158)))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (islandExpanded) "iOS 27 Ultra • $battery%" else "⚡ $battery%",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable { onRightClick() }
        ) {
            Text("5G  ▮▮▮  $battery%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun GlassCard(modifier: Modifier = Modifier, alpha: Float = 0.18f, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White.copy(alpha = alpha))
            .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(24.dp))
            .padding(14.dp),
        content = content
    )
}

@Composable
private fun ClockCalendarWidget(timeStr: String) {
    val dateStr = remember { SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date()) }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(timeStr, color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                Text(dateStr, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("iOS 27", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("Ultra Glass", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Text("☀ 27°", color = Color(0xFFFFD60A), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun BatteryStatusWidget(modifier: Modifier = Modifier) {
    val pct = rememberBatteryPercent()
    GlassCard(modifier) {
        Text("Baterai", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Text("$pct%", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White.copy(alpha = 0.2f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(pct / 100f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (pct <= 20) Color(0xFFFF453A) else Color(0xFF30D158))
            )
        }
    }
}

@Composable
private fun NotesMusicWidget(
    modifier: Modifier = Modifier,
    onNotesClick: () -> Unit,
    onMusicClick: () -> Unit
) {
    GlassCard(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.clickable { onNotesClick() }) {
                Text("📝 Notes", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("Catatan cepat", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
            }
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.clickable { onMusicClick() }
            ) {
                Text("🎵 Music", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("Control Center", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun BuiltInAppsRow(
    onClock: () -> Unit,
    onWeather: () -> Unit,
    onCalc: () -> Unit,
    onFiles: () -> Unit,
    onLock: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(22.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        BuiltInChip("🕒 Jam") { onClock() }
        BuiltInChip("⛅ Cuaca") { onWeather() }
        BuiltInChip("🧮 Calc") { onCalc() }
        BuiltInChip("📁 File") { onFiles() }
        BuiltInChip("🔒 Lock") { onLock() }
    }
}

@Composable
private fun BuiltInChip(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(label, color = Color.White, fontSize = 11.sp)
    }
}

@Composable
private fun FolderIcon(count: Int, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable { onClick() }
    ) {
        Box(
            Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.18f))
                .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("📁", fontSize = 24.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text("Folder ($count)", color = Color.White, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun AppIconView(
    app: AppEntry,
    style: String,
    packPkg: String,
    sizeDp: Int,
    labelSizeSp: Int,
    showLabel: Boolean,
    refreshKey: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val bitmap: ImageBitmap = remember(app.packageName, style, packPkg, refreshKey, sizeDp) {
        IconEngine.loadIcon(context, app, style, packPkg, 144)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(app.packageName) {
                detectTapGestures(
                    onTap = { onClick() },
                    onLongPress = { onLongClick() }
                )
            }
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = app.label,
            modifier = Modifier.size(sizeDp.dp)
        )
        if (showLabel) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = app.label,
                color = Color.White,
                fontSize = labelSizeSp.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DockBar(
    dockApps: List<AppEntry>,
    style: String,
    packPkg: String,
    sizeDp: Int,
    glassAlpha: Float,
    refreshKey: Int,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit
) {
    val context = LocalContext.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(Color.White.copy(alpha = (glassAlpha + 0.08f).coerceAtMost(0.45f)))
            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(30.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        dockApps.forEach { app ->
            val bmp = remember(app.packageName, style, packPkg, refreshKey) {
                IconEngine.loadIcon(context, app, style, packPkg, 144)
            }
            Image(
                bitmap = bmp,
                contentDescription = app.label,
                modifier = Modifier
                    .size(sizeDp.dp)
                    .pointerInput(app.packageName) {
                        detectTapGestures(
                            onTap = { onAppClick(app) },
                            onLongPress = { onAppLongClick(app) }
                        )
                    }
            )
        }
    }
}

@Composable
private fun ContextAction(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 12.dp, horizontal = 8.dp)
    ) {
        Text(label, color = Color.White, fontSize = 15.sp)
    }
}

@Composable
private fun GlassOverlay(
    title: String,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable { onClose() }
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.82f)
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xF0141418))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(30.dp))
                .clickable(enabled = false) {}
                .padding(16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Tutup",
                    color = Color(0xFF0A84FF),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { onClose() }
                )
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun ControlCenterOverlay(
    glassAlpha: Float,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLock: () -> Unit
) {
    val context = LocalContext.current
    var wifi by remember { mutableStateOf(SystemController.isWifiEnabled(context)) }
    var torch by remember { mutableStateOf(SystemController.getTorchState()) }
    var volume by remember { mutableStateOf(SystemController.getVolumePercent(context)) }
    var brightness by remember { mutableStateOf(0.7f) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable { onClose() }
            .padding(12.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .clip(RoundedCornerShape(34.dp))
                .background(Color(0xE6141418))
                .border(1.2.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(34.dp))
                .clickable(enabled = false) {}
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Control Center", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Selesai",
                    color = Color(0xFF0A84FF),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { onClose() }
                )
            }
            Spacer(Modifier.height(12.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassCard(Modifier.weight(1f), alpha = glassAlpha + 0.08f) {
                    Text("Konektivitas", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CCTile("Wi-Fi ${if (wifi) "ON" else "OFF"}", wifi) {
                            wifi = SystemController.toggleWifi(context)
                            if (!wifi) SystemController.openWifi(context)
                        }
                        CCTile("BT", false) { SystemController.openBluetooth(context) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CCTile("Airplane", false) { SystemController.openAirplane(context) }
                        CCTile("Data", false) { SystemController.openDataUsage(context) }
                    }
                }
                GlassCard(Modifier.weight(1f), alpha = glassAlpha + 0.08f) {
                    Text("Musik", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                    Text("🎵 Media Player", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Volume & kontrol", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CCTile("⏮", false) {}
                        CCTile("▶", true) {}
                        CCTile("⏭", false) {}
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            GlassCard(Modifier.fillMaxWidth(), alpha = glassAlpha + 0.08f) {
                Text("☀ Kecerahan", color = Color.White, fontSize = 13.sp)
                Slider(
                    value = brightness,
                    onValueChange = {
                        brightness = it
                        SystemController.setBrightnessPercent(context, it)
                    },
                    valueRange = 0.05f..1f
                )
                Text("🔊 Volume", color = Color.White, fontSize = 13.sp)
                Slider(
                    value = volume,
                    onValueChange = {
                        volume = it
                        SystemController.setVolumePercent(context, it)
                    },
                    valueRange = 0f..1f
                )
            }

            Spacer(Modifier.height(12.dp))

            GlassCard(Modifier.fillMaxWidth(), alpha = glassAlpha + 0.08f) {
                Text("Kontrol Cepat", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    CCTile(if (torch) "🔦 ON" else "🔦", torch) {
                        torch = SystemController.toggleTorch(context)
                    }
                    CCTile("🔒 Lock", false) { onClose(); onOpenLock() }
                    CCTile("🔕 Focus", false) { SystemController.toggleDnd(context) }
                    CCTile("🔋 Hemat", false) { SystemController.openBatterySaver(context) }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    CCTile("🔄 Rotasi", false) { SystemController.openDisplay(context) }
                    CCTile("🔔 Notif", false) { SystemController.openNotificationAccess(context) }
                    CCTile("⚙ Set", false) { onClose(); onOpenSettings() }
                    CCTile("⏺ Rekam", false) {
                        try {
                            context.startActivity(
                                Intent(android.provider.Settings.ACTION_CAST_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) {}
                    }
                }
            }
        }
    }
}

@Composable
private fun CCTile(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Color(0xFF0A84FF) else Color.White.copy(alpha = 0.14f))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun NotificationCenterOverlay(
    glassAlpha: Float,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val notifs by NotificationRepository.items.collectAsState()
    val grouped = remember(notifs) { notifs.groupBy { it.packageName } }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable { onClose() }
            .padding(14.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.8f)
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xEE141418))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(30.dp))
                .clickable(enabled = false) {}
                .padding(16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Notification Center", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Tutup",
                    color = Color(0xFF0A84FF),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { onClose() }
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .clickable { SystemController.openNotificationAccess(context) }
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Aktifkan akses notifikasi", color = Color.White, fontSize = 12.sp)
                Text("Pengaturan →", color = Color(0xFF0A84FF), fontSize = 12.sp)
            }
            Spacer(Modifier.height(10.dp))
            if (grouped.isEmpty()) {
                Text(
                    "Belum ada notifikasi. Aktifkan izin Notification Access lalu notifikasi aplikasi akan tampil di sini.",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 13.sp
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    grouped.forEach { (_, list) ->
                        item(key = "grp_${list.first().packageName}") {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White.copy(alpha = glassAlpha + 0.08f))
                                    .padding(12.dp)
                            ) {
                                Text(
                                    "${list.first().appLabel} • ${list.size} notifikasi",
                                    color = Color.White.copy(alpha = 0.75f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(4.dp))
                                list.take(3).forEach { n ->
                                    if (n.title.isNotBlank()) Text(n.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    if (n.text.isNotBlank()) Text(n.text, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsOverlay(
    wallpaperId: Int,
    onWallpaperSelect: (Int) -> Unit,
    onPickHomeWallpaper: () -> Unit,
    onPickLockWallpaper: () -> Unit,
    iconStyle: String,
    onIconStyleChange: (String) -> Unit,
    iconPackPkg: String,
    onIconPackChange: (String) -> Unit,
    iconSizeDp: Int,
    onIconSizeChange: (Int) -> Unit,
    textSizeSp: Int,
    onTextSizeChange: (Int) -> Unit,
    gridCols: Int,
    onGridColsChange: (Int) -> Unit,
    showLabels: Boolean,
    onShowLabelsChange: (Boolean) -> Unit,
    glassAlpha: Float,
    onGlassAlphaChange: (Float) -> Unit,
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    showWidgets: Boolean,
    onShowWidgetsChange: (Boolean) -> Unit,
    assistiveTouch: Boolean,
    onAssistiveTouchChange: (Boolean) -> Unit,
    allApps: List<AppEntry>,
    dockApps: List<AppEntry>,
    onSetDock: (List<String>) -> Unit,
    hiddenApps: Set<String>,
    onRestoreHidden: () -> Unit,
    onOpenControlCenter: () -> Unit,
    onOpenNotifCenter: () -> Unit,
    onOpenLockScreen: () -> Unit,
    onOpenCalculator: () -> Unit,
    onOpenNotes: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val packs = remember { IconPackManager.listInstalledIconPacks(context) }
    var showDockPicker by remember { mutableStateOf(false) }

    GlassOverlay(title = "Pengaturan iOS 27 Ultra", onClose = onClose) {
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Wallpaper Home (4K Liquid Glass)", color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WallpaperEngine.titles.forEachIndexed { idx, title ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { onWallpaperSelect(idx) }
                        ) {
                            Box(
                                Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(
                                        if (wallpaperId == idx) 2.dp else 1.dp,
                                        if (wallpaperId == idx) Color(0xFF0A84FF) else Color.White.copy(alpha = 0.3f),
                                        RoundedCornerShape(16.dp)
                                    )
                            ) {
                                Canvas(Modifier.fillMaxSize()) {
                                    WallpaperEngine.drawGradient(
                                        drawContext.canvas.nativeCanvas,
                                        size.width,
                                        size.height,
                                        idx
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(title, color = Color.White, fontSize = 10.sp)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CCTile("Galeri Home", false) { onPickHomeWallpaper() }
                    CCTile("Galeri Lock", false) { onPickLockWallpaper() }
                }
            }

            GlassCard(Modifier.fillMaxWidth()) {
                Text("Gaya Ikon (Icon Pack)", color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CCTile("iOS 27 Glass", iconStyle == "IOS27_GLASS") { onIconStyleChange("IOS27_GLASS") }
                    CCTile("Asli Squircle", iconStyle == "ORIGINAL_SQUIRCLE") { onIconStyleChange("ORIGINAL_SQUIRCLE") }
                    CCTile("Icon Pack APK", iconStyle == "ICON_PACK") { onIconStyleChange("ICON_PACK") }
                }
                if (iconStyle == "ICON_PACK") {
                    Spacer(Modifier.height(8.dp))
                    Text("Icon Pack terpasang (${packs.size}):", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                    if (packs.isEmpty()) {
                        Text(
                            "Belum ada icon pack APK terpasang di HP ini. Pasang aplikasi icon pack (ADW/Lawnicons/Nova) lalu buka menu ini lagi.",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 11.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            packs.forEach { pack ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (iconPackPkg == pack.packageName) Color(0xFF0A84FF)
                                            else Color.White.copy(alpha = 0.12f)
                                        )
                                        .clickable { onIconPackChange(pack.packageName) }
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(pack.label, color = Color.White, fontSize = 13.sp)
                                    Text(
                                        if (iconPackPkg == pack.packageName) "✓ Aktif" else "Pilih",
                                        color = Color.White,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            GlassCard(Modifier.fillMaxWidth()) {
                Text("Ukuran Ikon: ${iconSizeDp}dp", color = Color.White, fontWeight = FontWeight.Bold)
                Slider(
                    value = iconSizeDp.toFloat(),
                    onValueChange = { onIconSizeChange(it.toInt()) },
                    valueRange = 40f..68f
                )
                Text("Ukuran Teks: ${textSizeSp}sp", color = Color.White, fontWeight = FontWeight.Bold)
                Slider(
                    value = textSizeSp.toFloat(),
                    onValueChange = { onTextSizeChange(it.toInt()) },
                    valueRange = 9f..16f
                )
                Text("Transparansi Kaca: ${(glassAlpha * 100).toInt()}%", color = Color.White, fontWeight = FontWeight.Bold)
                Slider(
                    value = glassAlpha,
                    onValueChange = { onGlassAlphaChange(it) },
                    valueRange = 0.05f..0.40f
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Label Ikon", color = Color.White)
                    Switch(checked = showLabels, onCheckedChange = onShowLabelsChange)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Widget di Home", color = Color.White)
                    Switch(checked = showWidgets, onCheckedChange = onShowWidgetsChange)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("AssistiveTouch", color = Color.White)
                    Switch(checked = assistiveTouch, onCheckedChange = onAssistiveTouchChange)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Dark Mode", color = Color.White)
                    Switch(checked = darkMode, onCheckedChange = onDarkModeChange)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CCTile("Kolom 4", gridCols == 4) { onGridColsChange(4) }
                    CCTile("Kolom 5", gridCols == 5) { onGridColsChange(5) }
                }
            }

            GlassCard(Modifier.fillMaxWidth()) {
                Text("Dock (4 Aplikasi)", color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Saat ini: " + dockApps.joinToString(", ") { it.label },
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                CCTile(if (showDockPicker) "Tutup Pemilih Dock" else "Pilih Aplikasi Dock", false) {
                    showDockPicker = !showDockPicker
                }
                if (showDockPicker) {
                    Spacer(Modifier.height(8.dp))
                    val currentDockPkgs = dockApps.map { it.packageName }.toMutableList()
                    LazyColumn(Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(allApps.take(50)) { app ->
                            val selected = app.packageName in currentDockPkgs
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) Color(0xFF0A84FF).copy(alpha = 0.6f)
                                        else Color.White.copy(alpha = 0.08f)
                                    )
                                    .clickable {
                                        if (selected) currentDockPkgs.remove(app.packageName)
                                        else if (currentDockPkgs.size < 4) currentDockPkgs.add(app.packageName)
                                        val resolved = allApps.filter { it.packageName in currentDockPkgs }.map { it.packageName }
                                        if (resolved.isNotEmpty()) onSetDock(resolved)
                                    }
                                    .padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(app.label, color = Color.White, fontSize = 12.sp)
                                Text(if (selected) "✓" else "+", color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            GlassCard(Modifier.fillMaxWidth()) {
                Text("Panel & Aplikasi Bawaan", color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CCTile("Control Center", false) { onOpenControlCenter() }
                    CCTile("Notifikasi", false) { onOpenNotifCenter() }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CCTile("Lock Screen", false) { onOpenLockScreen() }
                    CCTile("Calculator", false) { onOpenCalculator() }
                    CCTile("Notes", false) { onOpenNotes() }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CCTile("Izin Notifikasi", false) { SystemController.openNotificationAccess(context) }
                    CCTile("Pulihkan Tersembunyi (${hiddenApps.size})", false) { onRestoreHidden() }
                }
            }
        }
    }
}

@Composable
private fun CalculatorOverlay(onClose: () -> Unit) {
    var display by remember { mutableStateOf("0") }
    var firstOperand by remember { mutableStateOf<Double?>(null) }
    var operator by remember { mutableStateOf<String?>(null) }
    var resetNext by remember { mutableStateOf(false) }

    fun inputDigit(d: String) {
        if (resetNext || display == "0") { display = d; resetNext = false }
        else display += d
    }

    fun compute(a: Double, b: Double, op: String): Double = when (op) {
        "+" -> a + b
        "-" -> a - b
        "×" -> a * b
        "÷" -> if (b == 0.0) 0.0 else a / b
        else -> b
    }

    fun formatNum(n: Double): String {
        return if (n == n.toLong().toDouble()) n.toLong().toString()
        else String.format(Locale.US, "%.6f", n).trimEnd('0').trimEnd('.')
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xFF1C1C1E))
                .padding(16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Calculator iOS 27", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Tutup",
                    color = Color(0xFFFF9500),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { onClose() }
                )
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(0.28f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.35f))
                    .padding(16.dp),
                contentAlignment = Alignment.BottomEnd
            ) {
                Text(display, color = Color.White, fontSize = 54.sp, fontWeight = FontWeight.Light, maxLines = 1)
            }
            Spacer(Modifier.height(12.dp))
            val buttons = listOf(
                listOf("AC", "±", "%", "÷"),
                listOf("7", "8", "9", "×"),
                listOf("4", "5", "6", "-"),
                listOf("1", "2", "3", "+"),
                listOf("0", ".", "=")
            )
            Column(Modifier.weight(0.72f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                buttons.forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { label ->
                            val isOp = label in listOf("÷", "×", "-", "+", "=")
                            val isTop = label in listOf("AC", "±", "%")
                            val bg = when {
                                isOp -> Color(0xFFFF9F0A)
                                isTop -> Color(0xFFA5A5A5)
                                else -> Color(0xFF333333)
                            }
                            val txtColor = if (isTop) Color.Black else Color.White
                            Box(
                                Modifier
                                    .weight(if (label == "0" && row.size == 3) 1.6f else 1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(bg)
                                    .clickable {
                                        when (label) {
                                            "AC" -> { display = "0"; firstOperand = null; operator = null; resetNext = false }
                                            "±" -> { display = if (display.startsWith("-")) display.removePrefix("-") else "-$display" }
                                            "%" -> { display = formatNum((display.toDoubleOrNull() ?: 0.0) / 100.0) }
                                            "+", "-", "×", "÷" -> {
                                                firstOperand = display.toDoubleOrNull() ?: 0.0
                                                operator = label
                                                resetNext = true
                                            }
                                            "=" -> {
                                                val op = operator
                                                val a = firstOperand
                                                if (op != null && a != null) {
                                                    val b = display.toDoubleOrNull() ?: 0.0
                                                    display = formatNum(compute(a, b, op))
                                                    firstOperand = null; operator = null; resetNext = true
                                                }
                                            }
                                            "." -> if (!display.contains(".")) { display += "."; resetNext = false }
                                            else -> inputDigit(label)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, color = txtColor, fontSize = 24.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesOverlay(onClose: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(Prefs.getString(context, "notes_text", "")) }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.8f)
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xFF1C1C1E))
                .padding(16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📝 Notes iOS 27", color = Color(0xFFFFD60A), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Simpan",
                        color = Color(0xFF30D158),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { Prefs.putString(context, "notes_text", text) }
                    )
                    Text(
                        "Tutup",
                        color = Color(0xFF0A84FF),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            Prefs.putString(context, "notes_text", text)
                            onClose()
                        }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().weight(1f),
                placeholder = { Text("Tulis catatan di sini...", color = Color.White.copy(alpha = 0.5f)) },
                colors = TextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = Color.White.copy(alpha = 0.08f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.08f),
                    cursorColor = Color(0xFFFFD60A)
                )
            )
        }
    }
}

@Composable
private fun ClockOverlay(onClose: () -> Unit) {
    var tick by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick = System.currentTimeMillis()
        }
    }
    val time = remember(tick) { SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(tick)) }
    val date = remember(tick) { SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date(tick)) }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(24.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xFF1C1C1E))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("🕒 Clock iOS 27", color = Color.White, fontWeight = FontWeight.Bold)
                Text("Tutup", color = Color(0xFFFF9F0A), fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onClose() })
            }
            Spacer(Modifier.height(24.dp))
            Text(time, color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Bold)
            Text(date, color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun WeatherOverlay(onClose: () -> Unit) {
    val time = remember { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()) }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(20.dp)
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xFF0A2540))
                .padding(20.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("⛅ Weather iOS 27", color = Color.White, fontWeight = FontWeight.Bold)
                Text("Tutup", color = Color(0xFF64D2FF), fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onClose() })
            }
            Spacer(Modifier.height(20.dp))
            Text("Jakarta", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("27°", color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Light)
            Text("Cerah • Diperbarui $time", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                WeatherChip("Pagi", "25°")
                WeatherChip("Siang", "29°")
                WeatherChip("Sore", "27°")
                WeatherChip("Malam", "24°")
            }
        }
    }
}

@Composable
private fun WeatherChip(label: String, temp: String) {
    Column(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Text(temp, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun FilesOverlay(allApps: List<AppEntry>, onClose: () -> Unit) {
    val context = LocalContext.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.8f)
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xFF1C1C1E))
                .padding(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("📁 Files iOS 27", color = Color.White, fontWeight = FontWeight.Bold)
                Text("Tutup", color = Color(0xFF0A84FF), fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onClose() })
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CCTile("Buka Storage Sistem", false) {
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "*/*"
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    } catch (_: Exception) {}
                }
                CCTile("Semua Aplikasi (${allApps.size})", false) {}
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(allApps) { app ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable { AppScanner.launch(context, app) }
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(app.label, color = Color.White, fontSize = 13.sp)
                        Text(app.packageName, color = Color.White.copy(alpha = 0.55f), fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistiveTouchButton(
    onOpenControl: () -> Unit,
    onOpenNotif: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLock: () -> Unit,
    onOpenCalc: () -> Unit,
    onOpenNotes: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }

    Box(
        Modifier
            .fillMaxSize()
            .padding(bottom = 140.dp, end = 8.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .offset { IntOffset(offsetX.toInt(), offsetY.toInt()) }
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        offsetX += dragAmount.x
                        offsetY += dragAmount.y
                    }
                }
        ) {
            if (expanded) {
                Column(
                    Modifier
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xDD1C1C1E))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(22.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CCTile("🔒 Lock", false) { expanded = false; onOpenLock() }
                    CCTile("🎛 Control", false) { expanded = false; onOpenControl() }
                    CCTile("🔔 Notif", false) { expanded = false; onOpenNotif() }
                    CCTile("🧮 Calc", false) { expanded = false; onOpenCalc() }
                    CCTile("📝 Notes", false) { expanded = false; onOpenNotes() }
                    CCTile("⚙ Set", false) { expanded = false; onOpenSettings() }
                }
            }
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.22f))
                    .border(1.5.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                    .clickable { expanded = !expanded },
                contentAlignment = Alignment.Center
            ) {
                Text("◉", color = Color.White, fontSize = 22.sp)
            }
        }
    }
}

// ============================================================
// HELPERS
// ============================================================

private fun resolveDockApps(allApps: List<AppEntry>, savedRaw: String): List<AppEntry> {
    val savedPkgs = savedRaw.split(",").map { it.trim() }.filter { it.isNotBlank() }
    val resolved = mutableListOf<AppEntry>()
    if (savedPkgs.isNotEmpty()) {
        for (p in savedPkgs) {
            allApps.firstOrNull { it.packageName == p }?.let { resolved.add(it) }
        }
    }
    if (resolved.size >= 4) return resolved.take(4)

    val keywords = listOf(
        listOf("phone", "dialer", "tel", "contacts"),
        listOf("message", "mms", "sms", "messaging"),
        listOf("chrome", "browser", "internet"),
        listOf("camera"),
        listOf("settings", "pengaturan")
    )
    for (group in keywords) {
        if (resolved.size >= 4) break
        val found = allApps.firstOrNull { app ->
            resolved.none { it.packageName == app.packageName } &&
                group.any { kw ->
                    app.packageName.lowercase().contains(kw) || app.label.lowercase().contains(kw)
                }
        }
        if (found != null) resolved.add(found)
    }
    for (app in allApps) {
        if (resolved.size >= 4) break
        if (resolved.none { it.packageName == app.packageName }) resolved.add(app)
    }
    return resolved.take(4)
}

private fun saveWallpaperToInternal(context: Context, uri: Uri, fileName: String): String? {
    return try {
        val input = context.contentResolver.openInputStream(uri) ?: return null
        val raw = BitmapFactory.decodeStream(input)
        input.close()
        if (raw == null) return null
        val maxW = 1080
        val maxH = 2400
        val ratio = minOf(maxW.toFloat() / raw.width, maxH.toFloat() / raw.height, 1f)
        val scaled = Bitmap.createScaledBitmap(raw, (raw.width * ratio).toInt(), (raw.height * ratio).toInt(), true)
        val outFile = File(context.filesDir, fileName)
        outFile.outputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        outFile.absolutePath
    } catch (_: Exception) { null }
}
