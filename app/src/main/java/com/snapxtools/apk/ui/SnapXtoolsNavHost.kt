package com.snapxtools.apk.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.core.content.ContextCompat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.work.WorkInfo
import androidx.work.WorkManager
import coil.compose.AsyncImage
import com.snapxtools.apk.SnapXtoolsApp
import com.snapxtools.apk.data.cache.RunSnapshotEntity
import com.snapxtools.apk.data.prefs.AlbumActionMode
import com.snapxtools.apk.data.prefs.ScanSchedule
import com.snapxtools.apk.data.prefs.UserSettings
import com.snapxtools.apk.domain.AlbumPhotoItem
import com.snapxtools.apk.domain.AlbumProposal
import com.snapxtools.apk.domain.PlanGroup
import com.snapxtools.apk.domain.PlanPhotoItem
import com.snapxtools.apk.domain.SafeActions
import com.snapxtools.apk.domain.SortPlan
import com.snapxtools.apk.domain.SweepPlan
import com.snapxtools.apk.ml.ModelDownloadProgress
import com.snapxtools.apk.ml.ModelDownloader
import com.snapxtools.apk.ml.OnnxModelManager
import com.snapxtools.apk.worker.SnapSortWorker
import com.snapxtools.apk.worker.WorkScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private object Routes {
    const val HOME = "home"
    const val SNAPSWEEP = "snapsweep"
    const val SNAPSORT = "snapsort"
    const val SETTINGS = "settings"
}

private val jsonParser = Json { ignoreUnknownKeys = true }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnapXtoolsNavHost() {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: Routes.HOME

    val context = LocalContext.current
    val app = context.applicationContext as SnapXtoolsApp
    val settings by app.prefs.settingsFlow.collectAsState(initial = UserSettings())
    val lastSweep by app.cacheDb.dao().observeSnapshot("snapsweep").collectAsState(initial = null)
    val lastSort by app.cacheDb.dao().observeSnapshot("snapsort").collectAsState(initial = null)
    val manualInfos by WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow(WorkScheduler.UNIQUE_MANUAL)
        .collectAsState(initial = emptyList())
    val activeWork = manualInfos.firstOrNull()
    val sortInfos by WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow(SnapSortWorker.UNIQUE_SORT)
        .collectAsState(initial = emptyList())
    val activeSortWork = sortInfos.firstOrNull()

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (currentRoute) {
                            Routes.SNAPSWEEP -> "SnapSweep"
                            Routes.SNAPSORT -> "SnapSort"
                            Routes.SETTINGS -> "Settings"
                            else -> "SnapXtools"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentRoute == Routes.HOME,
                    onClick = { navController.navigate(Routes.HOME) { launchSingleTop = true } },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                    label = { Text("Home") }
                )
                NavigationBarItem(
                    selected = currentRoute == Routes.SNAPSWEEP,
                    onClick = { navController.navigate(Routes.SNAPSWEEP) { launchSingleTop = true } },
                    icon = { Icon(Icons.Default.CleaningServices, contentDescription = "SnapSweep") },
                    label = { Text("SnapSweep") }
                )
                NavigationBarItem(
                    selected = currentRoute == Routes.SNAPSORT,
                    onClick = { navController.navigate(Routes.SNAPSORT) { launchSingleTop = true } },
                    icon = { Icon(Icons.Default.Collections, contentDescription = "SnapSort") },
                    label = { Text("SnapSort") }
                )
                NavigationBarItem(
                    selected = currentRoute == Routes.SETTINGS,
                    onClick = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") }
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    settings = settings,
                    lastSweep = lastSweep,
                    lastSort = lastSort,
                    activeWork = activeWork,
                    onOpenSweep = { navController.navigate(Routes.SNAPSWEEP) },
                    onOpenSort = { navController.navigate(Routes.SNAPSORT) },
                    onScanNow = {
                        WorkScheduler.runNow(context)
                        navController.navigate(Routes.SNAPSWEEP)
                    },
                    onRequestPerms = {
                        val perms = buildList {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                add(Manifest.permission.READ_MEDIA_IMAGES)
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                add(Manifest.permission.READ_EXTERNAL_STORAGE)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                add(Manifest.permission.ACCESS_MEDIA_LOCATION)
                            }
                        }.toTypedArray()
                        permLauncher.launch(perms)
                    }
                )
            }
            composable(Routes.SNAPSWEEP) {
                SnapSweepScreen(
                    settings = settings,
                    snapshot = lastSweep,
                    activeWork = activeWork,
                    onScanNow = { WorkScheduler.runNow(context) },
                    onCancelScan = { WorkScheduler.cancelNow(context) }
                )
            }
            composable(Routes.SNAPSORT) {
                SnapSortScreen(
                    settings = settings,
                    snapshot = lastSort,
                    activeWork = activeSortWork,
                    onSortNow = { SnapSortWorker.runNow(context) },
                    onCancelSort = { SnapSortWorker.cancelNow(context) }
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(settings = settings)
            }
        }
    }
}

@Composable
private fun HomeScreen(
    settings: UserSettings,
    lastSweep: RunSnapshotEntity?,
    lastSort: RunSnapshotEntity?,
    activeWork: WorkInfo?,
    onOpenSweep: () -> Unit,
    onOpenSort: () -> Unit,
    onScanNow: () -> Unit,
    onRequestPerms: () -> Unit,
) {
    val context = LocalContext.current
    val modelMgr = remember { OnnxModelManager(context) }
    var modelTick by remember { mutableStateOf(0) }
    val modelsCount = remember(modelTick) {
        ModelDownloader.REQUIRED_MODELS.size - ModelDownloader.missingModels(modelMgr).size
    }
    val modelsReady = remember(modelTick) { modelMgr.allCoreModelsPresent() }
    val imgPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
    val hasPerm = ContextCompat.checkSelfPermission(context, imgPerm) == PackageManager.PERMISSION_GRANTED

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Brand hero header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF132238)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFF56D364), modifier = Modifier.size(26.dp))
            }
            Column {
                Text("SnapXtools", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                Text("100% On-Device · Private Photo Suite", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Compact status pills row
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BadgePill(
                text = if (hasPerm) "Photos OK" else "Need Perms",
                bg = if (hasPerm) Color(0xFF162B1E) else Color(0xFF4A1E1E),
                fg = if (hasPerm) Color(0xFF56D364) else Color(0xFFFF7B72)
            )
            BadgePill(
                text = "Models $modelsCount/5",
                bg = if (modelsReady) Color(0xFF132238) else Color(0xFF3A2A12),
                fg = if (modelsReady) Color(0xFF79C0FF) else Color(0xFFE3B341)
            )
            BadgePill(
                text = settings.scanSchedule.label,
                bg = Color(0xFF1F2530),
                fg = Color(0xFF9AA6B8)
            )
        }

        if (modelsCount < ModelDownloader.REQUIRED_MODELS.size) {
            ModelsSetupCard(
                modelMgr = modelMgr,
                missingOnly = true,
                onChanged = { modelTick++ }
            )
        }
        ScanProgressBanner(activeWork)

        // SnapSweep Card
        Card(
            onClick = onOpenSweep,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.dp, Color(0xFF2EA043).copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF162B1E)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.CleaningServices, contentDescription = null, tint = Color(0xFF56D364))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("SnapSweep", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        lastSweep?.takeIf { it.secondaryCount > 0 }?.let {
                            BadgePill("${it.secondaryCount} dups · ${formatBytes(it.savingsBytes)}", Color(0xFF162B1E), Color(0xFF56D364))
                        }
                    }
                    Text(
                        "Duplicates, bursts, portrait-safe Keeper ranking, and safe Trash.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(formatLastRun(lastSweep), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // SnapSort Card
        Card(
            onClick = onOpenSort,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.dp, Color(0xFF58A6FF).copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF132238)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Collections, contentDescription = null, tint = Color(0xFF79C0FF))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("SnapSort", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        lastSort?.takeIf { it.primaryCount > 0 }?.let {
                            BadgePill("${it.primaryCount} album(s)", Color(0xFF132238), Color(0xFF79C0FF))
                        }
                    }
                    Text(
                        "Groups Trips, Outings & Events inside DCIM/Camera/.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(formatLastRun(lastSort), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onScanNow, modifier = Modifier.weight(1f)) { Text("Run Scan Now") }
            if (!hasPerm) {
                OutlinedButton(onClick = onRequestPerms) { Text("Grant Perms") }
            }
        }
        Text(
            "Saved so far: ${formatBytes(settings.savedBytesCumulative)} · ${settings.albumsDoneCount} album(s) organized",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ScanProgressBanner(activeWork: WorkInfo?, onCancel: (() -> Unit)? = null) {
    if (activeWork == null) return
    when (activeWork.state) {
        WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED -> {
            val d = activeWork.progress
            val current = d.getInt("current", 0)
            val total = d.getInt("total", 0)
            val msg = d.getString("message") ?: "Starting scan..."
            val elapsedMs = d.getLong("elapsedMs", 0L)
            val frac = if (total > 0) (current.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null

            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF132238)),
                border = BorderStroke(1.dp, Color(0xFF58A6FF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (total > 0) "Scanning $current / $total" else "Preparing scan...",
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF79C0FF)
                        )
                        if (elapsedMs > 0L) {
                            Text(formatDuration(elapsedMs), style = MaterialTheme.typography.labelSmall, color = Color(0xFF9AA6B8))
                        }
                    }
                    if (frac != null) {
                        LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFE6EDF3),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (onCancel != null) {
                            OutlinedButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                                Text("Stop", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
        WorkInfo.State.FAILED -> {
            val err = activeWork.outputData.getString("error") ?: "Scan failed."
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF3A1616)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(err, modifier = Modifier.padding(12.dp), color = Color(0xFFFF7B72), style = MaterialTheme.typography.bodySmall)
            }
        }
        else -> Unit
    }
}

@Composable
private fun SnapSweepScreen(
    settings: UserSettings,
    snapshot: RunSnapshotEntity?,
    activeWork: WorkInfo?,
    onScanNow: () -> Unit,
    onCancelScan: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as SnapXtoolsApp
    val scope = rememberCoroutineScope()

    val plan = remember(snapshot?.planJson) {
        snapshot?.planJson?.takeIf { it.length > 5 }?.let {
            runCatching { jsonParser.decodeFromString<SweepPlan>(it) }.getOrNull()
        }
    }

    var selectedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var uniqueFilter by remember { mutableStateOf("All") }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var pendingTrashBytes by remember { mutableStateOf(0L) }
    var pendingTrashCount by remember { mutableStateOf(0) }
    var viewerPhotos by remember { mutableStateOf<List<PlanPhotoItem>>(emptyList()) }
    var viewerStartIdx by remember { mutableStateOf(0) }
    var viewerShowScore by remember { mutableStateOf(true) }
    var showViewer by remember { mutableStateOf(false) }

    LaunchedEffect(plan?.elapsedMs, plan?.totalGroups, plan?.duplicateCount) {
        if (plan != null) {
            selectedUris = plan.groups
                .flatMap { it.photos }
                .filter { !it.isKeeper }
                .map { it.uri }
                .toSet()
        }
    }

    val trashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val movedB = pendingTrashBytes
            val movedC = pendingTrashCount
            scope.launch {
                app.prefs.recordSavedSpace(movedB, movedC)
            }
            selectedUris = emptySet()
            statusMsg = "Sent $movedC photo(s) (${formatBytes(movedB)}) to Recycle Bin."
            WorkScheduler.runNow(context)
        } else {
            statusMsg = "Trash cancelled — no photos changed."
        }
    }

    val allPhotosMap = remember(plan) {
        buildMap<String, PlanPhotoItem> {
            plan?.groups?.forEach { g -> g.photos.forEach { put(it.uri, it) } }
            plan?.flaggedUnique?.forEach { put(it.uri, it) }
            plan?.noFaceUnique?.forEach { put(it.uri, it) }
        }
    }
    val selectedBytes = selectedUris.sumOf { allPhotosMap[it]?.size ?: 0L }
    val isScanning = activeWork?.state == WorkInfo.State.RUNNING || activeWork?.state == WorkInfo.State.ENQUEUED

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ScanProgressBanner(activeWork, onCancel = onCancelScan)
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(onClick = onScanNow, enabled = !isScanning, modifier = Modifier.weight(1f)) {
                        Text(if (isScanning) "Scanning..." else "Scan Now")
                    }
                    OutlinedButton(onClick = {
                        selectedUris = plan?.groups?.flatMap { it.photos }?.filter { !it.isKeeper }?.map { it.uri }?.toSet().orEmpty()
                    }) { Text("Dup") }
                    OutlinedButton(onClick = { selectedUris = emptySet() }) { Text("Clear") }
                }
            }
            statusMsg?.let { msg ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF162B1E)), modifier = Modifier.fillMaxWidth()) {
                        Text(msg, modifier = Modifier.padding(10.dp), color = Color(0xFF56D364), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Text(formatLastRun(snapshot), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                // Compact 3-row stats dashboard so more photo cards fit above the fold
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        CompactStatCard(
                            label = "Processed",
                            value = formatBytes(plan?.totalBytes ?: snapshot?.totalBytes ?: 0L),
                            sub = "${plan?.totalPhotos ?: snapshot?.totalPhotos ?: 0} photos",
                            modifier = Modifier.weight(1f)
                        )
                        CompactStatCard(
                            label = "In Groups",
                            value = "${plan?.inGroupsCount ?: 0}",
                            sub = "${plan?.totalGroups ?: 0} group(s) · ${plan?.excludedCount ?: 0} uniq",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        CompactStatCard(
                            label = "Can Save",
                            value = formatBytes(selectedBytes),
                            sub = "${selectedUris.size} selected",
                            accent = Color(0xFF56D364),
                            border = Color(0xFF2EA043),
                            modifier = Modifier.weight(1f)
                        )
                        CompactStatCard(
                            label = "Already Saved",
                            value = formatBytes(settings.savedBytesCumulative),
                            sub = "${settings.removedCountCumulative} removed",
                            accent = Color(0xFF58A6FF),
                            border = Color(0xFF58A6FF).copy(alpha = 0.6f),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (plan != null && plan.groups.isNotEmpty()) {
                items(plan.groups, key = { it.groupId }) { grp ->
                    GroupCard(
                        group = grp,
                        selectedUris = selectedUris,
                        onToggle = { uri ->
                            selectedUris = if (uri in selectedUris) selectedUris - uri else selectedUris + uri
                        },
                        onKeepAll = {
                            selectedUris = selectedUris - grp.photos.map { it.uri }.toSet()
                        },
                        onOpenViewer = { idx ->
                            viewerPhotos = grp.photos
                            viewerStartIdx = idx
                            viewerShowScore = true
                            showViewer = true
                        }
                    )
                }
            } else if (!isScanning) {
                item {
                    Text(
                        if (plan == null) "Tap Scan Now to analyze DCIM/Camera with local ONNX models."
                        else "No duplicate or similar photo groups found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            }

            if (plan != null && (plan.flaggedUnique.isNotEmpty() || plan.noFaceUnique.isNotEmpty())) {
                // Dynamically build filter chips strictly from tags actually produced in this scan
                val tagCounts = plan.flaggedUnique
                    .flatMap { it.badges }
                    .groupingBy { it }
                    .eachCount()
                    .entries
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    .map { it.key to it.value }
                val dynamicChips = buildList {
                    if (plan.flaggedUnique.isNotEmpty()) add("All" to plan.flaggedUnique.size)
                    addAll(tagCounts)
                    if (plan.noFaceUnique.isNotEmpty() && tagCounts.none { it.first == "No Face" }) {
                        add("No Face" to plan.noFaceUnique.size)
                    }
                }
                val activeFilter = if (dynamicChips.any { it.first == uniqueFilter }) {
                    uniqueFilter
                } else {
                    dynamicChips.firstOrNull()?.first ?: "All"
                }
                val filteredUnique = when (activeFilter) {
                    "All" -> plan.flaggedUnique
                    "No Face" -> plan.noFaceUnique
                    else -> plan.flaggedUnique.filter { activeFilter in it.badges }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Unique Review (${filteredUnique.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedButton(
                                enabled = filteredUnique.isNotEmpty(),
                                onClick = {
                                    selectedUris = selectedUris + filteredUnique.map { it.uri }
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                            ) {
                                Text("Select All", fontSize = 12.sp)
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(dynamicChips, key = { it.first }) { (label, cnt) ->
                                FilterChip(
                                    selected = activeFilter == label,
                                    onClick = { uniqueFilter = label },
                                    label = { Text("$label ($cnt)", fontSize = 11.sp) }
                                )
                            }
                        }
                        if (filteredUnique.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(filteredUnique.size, key = { filteredUnique[it].uri }) { idx ->
                                    val item = filteredUnique[idx]
                                    PhotoCard(
                                        item = item,
                                        selected = item.uri in selectedUris,
                                        showScore = false,
                                        onToggle = {
                                            selectedUris = if (item.uri in selectedUris) selectedUris - item.uri else selectedUris + item.uri
                                        },
                                        onOpenViewer = {
                                            viewerPhotos = filteredUnique
                                            viewerStartIdx = idx
                                            viewerShowScore = false
                                            showViewer = true
                                        }
                                    )
                                }
                            }
                        } else {
                            Text("No unique photos match '$activeFilter'.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Sticky safe-action bottom bar
        Surface(tonalElevation = 4.dp, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${selectedUris.size} selected", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(formatBytes(selectedBytes), style = MaterialTheme.typography.labelSmall, color = Color(0xFF56D364))
                }
                Button(
                    enabled = selectedUris.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDA3633)),
                    onClick = {
                        val uris = selectedUris.map { Uri.parse(it) }
                        val intent = SafeActions.createTrashIntent(context, uris)
                        if (intent != null) {
                            pendingTrashBytes = selectedBytes
                            pendingTrashCount = uris.size
                            trashLauncher.launch(IntentSenderRequest.Builder(intent.intentSender).build())
                        } else {
                            statusMsg = "OS Trash requires Android 11+ (API 30+)."
                        }
                    }
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Send to Trash")
                }
            }
        }
    }

    if (showViewer && viewerPhotos.isNotEmpty()) {
        PhotoViewerDialog(
            photos = viewerPhotos,
            initialIndex = viewerStartIdx,
            selectedUris = selectedUris,
            showScore = viewerShowScore,
            onToggleSelect = { uri ->
                selectedUris = if (uri in selectedUris) selectedUris - uri else selectedUris + uri
            },
            onDismiss = { showViewer = false }
        )
    }
}

@Composable
private fun GroupCard(
    group: PlanGroup,
    selectedUris: Set<String>,
    onToggle: (String) -> Unit,
    onKeepAll: () -> Unit,
    onOpenViewer: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(true) }
    val selectedInGroup = group.photos.count { it.uri in selectedUris }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${group.groupId} (${group.photos.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        if (selectedInGroup > 0) {
                            BadgePill("$selectedInGroup sel", Color(0xFF423415), Color(0xFFE3B341))
                        }
                    }
                    val faceTxt = group.maxFaceSim?.let { " · face ${"%.2f".format(it)}" } ?: ""
                    Text(
                        "scene ${"%.2f".format(group.avgSceneSim)}$faceTxt",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (selectedInGroup > 0) {
                    OutlinedButton(
                        onClick = onKeepAll,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("Keep All", fontSize = 11.sp) }
                }
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (expanded) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(group.photos.size, key = { group.photos[it].uri }) { idx ->
                        val photo = group.photos[idx]
                        PhotoCard(
                            item = photo,
                            selected = photo.uri in selectedUris,
                            showScore = true,
                            onToggle = { onToggle(photo.uri) },
                            onOpenViewer = { onOpenViewer(idx) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotoCard(
    item: PlanPhotoItem,
    selected: Boolean,
    showScore: Boolean,
    onToggle: () -> Unit,
    onOpenViewer: (() -> Unit)? = null,
) {
    val borderColor = when {
        selected -> Color(0xFFD29922)
        item.isKeeper -> Color(0xFF2EA043)
        else -> MaterialTheme.colorScheme.outline
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(2.dp, borderColor),
        modifier = Modifier
            .width(168.dp)
            .clickable { onToggle() }
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(modifier = Modifier.fillMaxWidth()) {
                AsyncImage(
                    model = Uri.parse(item.uri),
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            if (onOpenViewer != null) onOpenViewer() else onToggle()
                        }
                )
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggle() },
                    modifier = Modifier.align(Alignment.TopStart)
                )
            }
            Text(
                item.displayName,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BadgePill(
                    text = if (item.isKeeper) "KEEPER" else if (showScore) "DUPLICATE" else "REVIEW",
                    bg = if (item.isKeeper) Color(0xFF1F4729) else Color(0xFF423415),
                    fg = if (item.isKeeper) Color(0xFF56D364) else Color(0xFFE3B341),
                )
                if (showScore) {
                    Text("%.2f".format(item.score), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
            if (item.badges.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    item.badges.take(4).forEach { badge ->
                        val isWarn = badge in setOf("Blurry", "Blurry Face", "Edge-Cropped", "Head Down", "Eyes Closed")
                        BadgePill(
                            text = badge,
                            bg = if (isWarn) Color(0xFF4A1E1E) else Color(0xFF1D3047),
                            fg = if (isWarn) Color(0xFFFF7B72) else Color(0xFF79C0FF),
                        )
                    }
                }
            }
            Text(
                "${item.width}×${item.height} · ${formatBytes(item.size)} · ${item.faceCount}f",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun BadgePill(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(999.dp)) {
        Text(
            text = text,
            color = fg,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SnapSortScreen(
    settings: UserSettings,
    snapshot: RunSnapshotEntity?,
    activeWork: WorkInfo?,
    onSortNow: () -> Unit,
    onCancelSort: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as SnapXtoolsApp
    val scope = rememberCoroutineScope()
    val initialPlan = remember(snapshot?.planJson) {
        snapshot?.planJson?.takeIf { it.length > 5 }?.let {
            runCatching { jsonParser.decodeFromString<SortPlan>(it) }.getOrNull()
        }
    }

    var albums by remember { mutableStateOf<List<AlbumProposal>>(emptyList()) }
    var skippedCount by remember { mutableStateOf(0) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isCopying by remember { mutableStateOf(false) }
    var pendingMoveAlbums by remember { mutableStateOf<List<AlbumProposal>>(emptyList()) }

    // Searchable modal bottom-sheet album picker state
    var pickerPhoto by remember { mutableStateOf<Pair<String, AlbumPhotoItem>?>(null) }
    var pickerQuery by remember { mutableStateOf("") }
    var newAlbumName by remember { mutableStateOf("") }

    LaunchedEffect(initialPlan) {
        if (initialPlan != null) {
            albums = initialPlan.albums
            skippedCount = initialPlan.skippedCount
        }
    }

    suspend fun persistUpdatedPlan(remaining: List<AlbumProposal>, newSkipped: Int) {
        val base = initialPlan ?: SortPlan()
        val updated = base.copy(
            albums = remaining,
            totalAlbums = remaining.size,
            photosInAlbums = remaining.sumOf { it.photos.size },
            skippedCount = newSkipped,
        )
        app.cacheDb.dao().saveSnapshot(
            RunSnapshotEntity(
                tool = "snapsort",
                runAtMs = snapshot?.runAtMs ?: System.currentTimeMillis(),
                elapsedMs = snapshot?.elapsedMs ?: 0L,
                totalPhotos = updated.totalPhotos,
                newPhotosProcessed = 0,
                totalBytes = 0L,
                primaryCount = updated.totalAlbums,
                secondaryCount = updated.photosInAlbums,
                savingsBytes = 0L,
                planJson = jsonParser.encodeToString(updated),
            )
        )
    }

    val moveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        val toMove = pendingMoveAlbums
        pendingMoveAlbums = emptyList()
        if (res.resultCode == Activity.RESULT_OK && toMove.isNotEmpty()) {
            isCopying = true
            scope.launch {
                val totalMoved = withContext(Dispatchers.IO) {
                    toMove.sumOf { alb ->
                        SafeActions.movePhotosInPlace(context, settings.selectedFolder, alb.folderName, alb.photos)
                    }
                }
                val doneIds = toMove.map { it.albumId }.toSet()
                val doneUris = toMove.flatMap { alb -> alb.photos.map { it.uri } }
                val remaining = albums.filterNot { it.albumId in doneIds }
                albums = remaining
                app.prefs.recordCompletedAlbums(toMove.size, doneUris)
                persistUpdatedPlan(remaining, skippedCount)
                isCopying = false
                statusMsg = "Moved $totalMoved photo(s) into ${toMove.size} album(s) inside ${settings.selectedFolder}/."
            }
        } else {
            statusMsg = "Move cancelled — no photos changed."
        }
    }

    val isSorting = activeWork?.state == WorkInfo.State.RUNNING || activeWork?.state == WorkInfo.State.ENQUEUED
    val enabledAlbums = albums.filter { it.enabled && it.photos.isNotEmpty() }
    val photosInQueue = albums.sumOf { it.photos.size }
    val cameraRollTotal = initialPlan?.totalPhotos ?: snapshot?.totalPhotos ?: 0

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { ScanProgressBanner(activeWork, onCancel = onCancelSort) }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(onClick = onSortNow, enabled = !isSorting && !isCopying, modifier = Modifier.weight(1f)) {
                        Text(if (isSorting) "Sorting..." else "Sort Now")
                    }
                    OutlinedButton(onClick = {
                        val allOn = albums.all { it.enabled }
                        albums = albums.map { it.copy(enabled = !allOn) }
                    }, enabled = albums.isNotEmpty()) {
                        Text(if (albums.all { it.enabled }) "None" else "All")
                    }
                }
            }
            item {
                // Sensitivity selector: minimum photos required to create an album
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Min photos per album: ${settings.minAlbumPhotos}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(2, 3, 4, 6, 8, 10)) { n ->
                            FilterChip(
                                selected = settings.minAlbumPhotos == n,
                                onClick = {
                                    scope.launch {
                                        app.prefs.setMinAlbumPhotos(n)
                                        onSortNow()
                                    }
                                },
                                label = { Text("$n+", fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
            statusMsg?.let { msg ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF162B1E)), modifier = Modifier.fillMaxWidth()) {
                        Text(msg, modifier = Modifier.padding(10.dp), color = Color(0xFF56D364), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                val homeTxt = initialPlan?.let { " · Home: ${it.homeLabel} (${it.homeSource})" } ?: ""
                Text(
                    "${formatLastRun(snapshot)}$homeTxt",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item {
                // 3-row Camera-Roll Stats Dashboard matching SnapSweep
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        BoxStatCard("Camera Roll", "$cameraRollTotal", Modifier.weight(1f))
                        BoxStatCard("Pending Queue", "$photosInQueue", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF162B1E)),
                            border = BorderStroke(1.dp, Color(0xFF2EA043)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text("MOVED TO ALBUMS", style = MaterialTheme.typography.labelSmall, color = Color(0xFF9AA6B8))
                                Text("${settings.photosSortedCount}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, color = Color(0xFF56D364))
                            }
                        }
                        BoxStatCard("Albums Done", "${settings.albumsDoneCount}", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        BoxStatCard("Active Albums", "${albums.size}", Modifier.weight(1f))
                        BoxStatCard("Skipped", "$skippedCount", Modifier.weight(1f))
                    }
                }
            }
            if (albums.isNotEmpty()) {
                items(albums, key = { it.albumId }) { alb ->
                    val kindAccent = when (alb.albumKind) {
                        "trip" -> Color(0xFF58A6FF)
                        "outing" -> Color(0xFF2EA043)
                        else -> Color(0xFFD29922)
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, if (alb.enabled) kindAccent else MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(kindAccent)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Checkbox(
                                    checked = alb.enabled,
                                    onCheckedChange = { chk ->
                                        albums = albums.map { if (it.albumId == alb.albumId) it.copy(enabled = chk) else it }
                                    }
                                )
                                OutlinedTextField(
                                    value = alb.folderName,
                                    onValueChange = { txt ->
                                        albums = albums.map { if (it.albumId == alb.albumId) it.copy(folderName = txt) else it }
                                    },
                                    singleLine = true,
                                    label = { Text("Folder name") },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    BadgePill(text = alb.albumKind.uppercase(Locale.US), bg = Color(0xFF1D3047), fg = Color(0xFF79C0FF))
                                    alb.eventTag?.let { tag ->
                                        BadgePill(text = tag, bg = Color(0xFF1F4729), fg = Color(0xFF56D364))
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (alb.centroidLat != null && alb.centroidLon != null) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    val saved = app.prefs.rememberPlaceName(alb.centroidLat, alb.centroidLon, alb.folderName)
                                                    statusMsg = if (saved.isNotEmpty()) {
                                                        "Saved place '$saved' for future visits near this spot."
                                                    } else "Enter a valid place name first."
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) { Text("Save Place", fontSize = 11.sp) }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val skippedUris = alb.photos.map { it.uri }
                                            val remaining = albums.filterNot { it.albumId == alb.albumId }
                                            val nextSkipped = skippedCount + skippedUris.size
                                            albums = remaining
                                            skippedCount = nextSkipped
                                            scope.launch {
                                                app.prefs.recordSkippedAlbum(skippedUris)
                                                persistUpdatedPlan(remaining, nextSkipped)
                                            }
                                            statusMsg = "Skipped '${alb.folderName}' — ${skippedUris.size} photo(s) left in Camera Roll."
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) { Text("Skip Album", fontSize = 11.sp, color = Color(0xFFFF7B72)) }
                                }
                            }
                            Text(
                                "${alb.dateRangeLabel} · ${alb.photos.size} photo(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(alb.photos, key = { it.uri }) { photo ->
                                    Column(
                                        modifier = Modifier
                                            .width(108.dp)
                                            .clickable {
                                                pickerPhoto = alb.albumId to photo
                                                pickerQuery = ""
                                                newAlbumName = ""
                                            }
                                    ) {
                                        AsyncImage(
                                            model = Uri.parse(photo.uri),
                                            contentDescription = photo.displayName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(92.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                        )
                                        Text(
                                            photo.displayName,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Text(
                                "Tap any photo to move it to another album or Skip.",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else if (!isSorting) {
                item {
                    Text(
                        if (initialPlan == null) "Tap Sort Now to group Trips, Outings, and Events (reuses your SnapSweep cache instantly!)."
                        else "All proposed albums are sorted or skipped! Adjust sensitivity or tap Sort Now after new photos arrive.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            }
        }

        // Sticky safe action bar — Move in Place (DCIM/Camera/<Album>/) or Copy Separate Albums
        val isMoveMode = settings.albumActionMode == AlbumActionMode.MOVE_IN_PLACE
        Surface(tonalElevation = 4.dp, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${enabledAlbums.size} album(s) ready", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        if (isMoveMode) "Moves inside ${settings.selectedFolder}/<Album>/ (no extra space)"
                        else "Copies to Pictures/Albums/<Album>/ (originals kept)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    enabled = enabledAlbums.isNotEmpty() && !isCopying,
                    onClick = {
                        val toProcess = enabledAlbums
                        if (isMoveMode) {
                            val uris = toProcess.flatMap { alb -> alb.photos.map { Uri.parse(it.uri) } }
                            val intent = SafeActions.createWriteIntent(context, uris)
                            if (intent != null) {
                                pendingMoveAlbums = toProcess
                                moveLauncher.launch(IntentSenderRequest.Builder(intent.intentSender).build())
                            } else {
                                statusMsg = "Move in place requires Android 11+ (API 30+). Switch to Copy mode in Settings."
                            }
                        } else {
                            isCopying = true
                            scope.launch {
                                val totalCopied = withContext(Dispatchers.IO) {
                                    toProcess.sumOf { alb ->
                                        SafeActions.copyPhotosToAlbum(context, alb.folderName, alb.photos)
                                    }
                                }
                                val doneIds = toProcess.map { it.albumId }.toSet()
                                val doneUris = toProcess.flatMap { alb -> alb.photos.map { it.uri } }
                                val remaining = albums.filterNot { it.albumId in doneIds }
                                albums = remaining
                                app.prefs.recordCompletedAlbums(toProcess.size, doneUris)
                                persistUpdatedPlan(remaining, skippedCount)
                                isCopying = false
                                statusMsg = "Done! Copied $totalCopied photo(s) into ${toProcess.size} album(s) under Pictures/Albums/."
                            }
                        }
                    }
                ) {
                    Text(
                        when {
                            isCopying && isMoveMode -> "Moving..."
                            isCopying -> "Copying..."
                            isMoveMode -> "Move to Albums"
                            else -> "Copy to Albums"
                        }
                    )
                }
            }
        }
    }

    // Scalable searchable bottom-sheet album picker
    pickerPhoto?.let { (srcAlbumId, photo) ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { pickerPhoto = null },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Move ${photo.displayName}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = pickerQuery,
                    onValueChange = { pickerQuery = it },
                    singleLine = true,
                    label = { Text("Search albums...") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val remaining = albums.map { alb ->
                            if (alb.albumId == srcAlbumId) alb.copy(photos = alb.photos.filterNot { it.uri == photo.uri })
                            else alb
                        }.filter { it.photos.isNotEmpty() }
                        val nextSkipped = skippedCount + 1
                        albums = remaining
                        skippedCount = nextSkipped
                        scope.launch {
                            app.prefs.recordSkippedAlbum(listOf(photo.uri))
                            persistUpdatedPlan(remaining, nextSkipped)
                        }
                        pickerPhoto = null
                    }
                ) {
                    Text("Skip / Unassigned")
                }
                val filtered = albums.filter {
                    it.albumId != srcAlbumId && (pickerQuery.isBlank() || it.folderName.contains(pickerQuery, ignoreCase = true))
                }
                filtered.take(12).forEach { target ->
                    Card(
                        onClick = {
                            albums = albums.map { alb ->
                                when (alb.albumId) {
                                    srcAlbumId -> alb.copy(photos = alb.photos.filterNot { it.uri == photo.uri })
                                    target.albumId -> alb.copy(photos = alb.photos + photo)
                                    else -> alb
                                }
                            }.filter { it.photos.isNotEmpty() }
                            pickerPhoto = null
                        },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(target.folderName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text("${target.photos.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newAlbumName,
                        onValueChange = { newAlbumName = it },
                        singleLine = true,
                        label = { Text("New album name") },
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = newAlbumName.isNotBlank(),
                        onClick = {
                            val id = "custom_${System.currentTimeMillis()}"
                            val created = AlbumProposal(
                                albumId = id,
                                folderName = newAlbumName.trim(),
                                albumKind = "event",
                                dateLabel = "",
                                dateRangeLabel = "Custom",
                                placeLabel = "",
                                photos = listOf(photo)
                            )
                            albums = albums.map { alb ->
                                if (alb.albumId == srcAlbumId) alb.copy(photos = alb.photos.filterNot { it.uri == photo.uri })
                                else alb
                            }.filter { it.photos.isNotEmpty() } + created
                            pickerPhoto = null
                        }
                    ) { Text("+ Add") }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SettingsScreen(settings: UserSettings) {
    val context = LocalContext.current
    val app = context.applicationContext as SnapXtoolsApp
    val scope = rememberCoroutineScope()
    val modelMgr = remember { OnnxModelManager(context) }
    var modelTick by remember { mutableStateOf(0) }
    var cachedCount by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        cachedCount = app.cacheDb.dao().countPhotos()
    }
    val modelFiles = remember(modelTick) {
        listOf(
            "CLIP Vision" to modelMgr.clipVisionFile.exists(),
            "CLIP Text" to modelMgr.clipTextFile.exists(),
            "Tokenizer" to modelMgr.tokenizerFile.exists(),
            "YuNet Face Det" to modelMgr.yunetFile.exists(),
            "SFace Embed" to modelMgr.sfaceFile.exists(),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Card 1: Background Schedule
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Background Scan Schedule", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScanSchedule.entries.forEach { sched ->
                        val selected = settings.scanSchedule == sched
                        if (selected) {
                            Button(onClick = {}) { Text(sched.label, fontSize = 12.sp) }
                        } else {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    app.prefs.setScanSchedule(sched, settings.requireCharging)
                                    WorkScheduler.syncPeriodicSchedule(context, sched, settings.requireCharging)
                                }
                            }) { Text(sched.label, fontSize = 12.sp) }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Only while charging")
                        Text(
                            "Recommended for battery life & Samsung One UI.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.requireCharging,
                        onCheckedChange = { checked ->
                            scope.launch {
                                app.prefs.setScanSchedule(settings.scanSchedule, checked)
                                WorkScheduler.syncPeriodicSchedule(context, settings.scanSchedule, checked)
                            }
                        }
                    )
                }
            }
        }

        // Card 2: SnapSort Storage Mode
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("SnapSort Storage Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AlbumActionMode.entries.forEach { mode ->
                        val selected = settings.albumActionMode == mode
                        if (selected) {
                            Button(onClick = {}) { Text(mode.label, fontSize = 12.sp) }
                        } else {
                            OutlinedButton(onClick = {
                                scope.launch { app.prefs.setAlbumActionMode(mode) }
                            }) { Text(mode.label, fontSize = 12.sp) }
                        }
                    }
                }
                Text(
                    if (settings.albumActionMode == AlbumActionMode.MOVE_IN_PLACE)
                        "Moves photos inside DCIM/Camera/<AlbumName>/ via MediaStore (zero extra space)."
                    else
                        "Copies photos into Pictures/Albums/<AlbumName>/ and keeps originals untouched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Card 3: Smart Naming
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("SnapSort Smart Naming", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Online venue / POI lookup (OSM)")
                        Text(
                            "Off by default. Sends only album centroid GPS (zero photo data) to OpenStreetMap for names like Home_Depot.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.enableOnlinePoiLookup,
                        onCheckedChange = { checked ->
                            scope.launch { app.prefs.setOnlinePoiLookup(checked) }
                        }
                    )
                }
                OutlinedButton(
                    onClick = { scope.launch { app.prefs.resetSortHistory() } },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Reset Sorted / Skipped Album History") }
            }
        }

        // Card 4: Models & Cache
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("On-Device Models & Cache", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Cached photos in Room DB: $cachedCount", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                modelFiles.forEach { (name, ok) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = if (ok) Color(0xFF56D364) else Color(0xFF484F58),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(name, style = MaterialTheme.typography.bodySmall, color = if (ok) Color(0xFFE6EDF3) else Color(0xFF9AA6B8))
                    }
                }
                ModelsActionRow(
                    modelMgr = modelMgr,
                    onChanged = { modelTick++ }
                )
            }
        }
    }
}

@Composable
private fun ModelsSetupCard(
    modelMgr: OnnxModelManager,
    missingOnly: Boolean,
    onChanged: () -> Unit,
) {
    val missing = ModelDownloader.missingModels(modelMgr)
    if (missingOnly && missing.isEmpty()) return
    val approxMb = missing.sumOf { it.approxBytes } / (1024 * 1024)
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF2B2214)),
        border = BorderStroke(1.dp, Color(0xFFD29922)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${missing.size} ONNX model(s) needed (~${approxMb.coerceAtLeast(1)} MB)",
                fontWeight = FontWeight.Bold,
                color = Color(0xFFE3B341)
            )
            Text(
                "Tap Download once (stored inside app-private storage, no PC needed) or Import files from Downloads.",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFE6EDF3)
            )
            ModelsActionRow(modelMgr = modelMgr, onChanged = onChanged)
        }
    }
}

@Composable
private fun ModelsActionRow(
    modelMgr: OnnxModelManager,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<ModelDownloadProgress?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val res = ModelDownloader.importFromUris(context, modelMgr, uris)
            isError = res.imported.isEmpty()
            msg = buildString {
                if (res.imported.isNotEmpty()) append("Imported ${res.imported.size} model file(s).")
                if (res.skipped.isNotEmpty()) {
                    if (isNotEmpty()) append(" ")
                    append("Skipped: ${res.skipped.joinToString(", ")}")
                }
            }
            onChanged()
        }
    }

    val missing = ModelDownloader.missingModels(modelMgr)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (downloading && progress != null) {
            val p = progress!!
            val frac = if (p.bytesTotal > 0) (p.bytesDone.toFloat() / p.bytesTotal.toFloat()).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
            Text(
                "Downloading ${p.currentFileIndex}/${p.totalFiles} · ${p.fileName} · ${formatBytes(p.bytesDone)} / ${formatBytes(p.bytesTotal)}",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF79C0FF)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            if (missing.isNotEmpty()) {
                Button(
                    enabled = !downloading,
                    onClick = {
                        downloading = true
                        isError = false
                        msg = null
                        scope.launch {
                            val result = ModelDownloader.downloadMissingModels(modelMgr) { p ->
                                progress = p
                            }
                            downloading = false
                            progress = null
                            result.onSuccess { count ->
                                isError = false
                                msg = if (count > 0) "Downloaded $count model(s) — ready offline!" else "All models already installed."
                                onChanged()
                            }.onFailure { err ->
                                isError = true
                                msg = "Download failed: ${err.message}"
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (downloading) "Downloading..." else "Download Models", fontSize = 12.sp)
                }
            }
            OutlinedButton(
                enabled = !downloading,
                onClick = { importLauncher.launch(arrayOf("*/*")) },
                modifier = if (missing.isEmpty()) Modifier.fillMaxWidth() else Modifier.weight(1f)
            ) {
                Text("Import Files", fontSize = 12.sp)
            }
        }
        msg?.let { text ->
            Text(
                text,
                style = MaterialTheme.typography.labelSmall,
                color = if (isError) Color(0xFFFF7B72) else Color(0xFF56D364)
            )
        }
    }
}

@Composable
private fun CompactStatCard(
    label: String,
    value: String,
    sub: String,
    accent: Color = MaterialTheme.colorScheme.onSurface,
    border: Color = MaterialTheme.colorScheme.outline,
    modifier: Modifier = Modifier,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, border),
        modifier = modifier
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label.uppercase(Locale.US), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = accent, maxLines = 1)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, sub: String, accent: Color = MaterialTheme.colorScheme.onSurface) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(label.uppercase(Locale.US), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = accent)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BoxStatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = modifier
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(label.uppercase(Locale.US), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
    }
}

private fun formatLastRun(snapshot: RunSnapshotEntity?): String {
    if (snapshot == null) return "Not scanned yet — tap Scan Now"
    val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(snapshot.runAtMs))
    return "Last run: $time · took ${formatDuration(snapshot.elapsedMs)}"
}

private fun formatDuration(ms: Long): String {
    val s = ms / 1000.0
    if (s < 60.0) return "${"%.1f".format(s)}s"
    val m = (s / 60).toInt()
    val r = (s - m * 60).toInt()
    return "${m}m ${r}s"
}

private fun formatBytes(bytes: Long): String {
    var v = bytes.toDouble()
    val units = arrayOf("B", "KB", "MB", "GB")
    var idx = 0
    while (v >= 1024.0 && idx < units.lastIndex) {
        v /= 1024.0
        idx++
    }
    return if (idx == 0) "${bytes} B" else "${"%.1f".format(v)} ${units[idx]}"
}
