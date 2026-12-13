package com.kathamotion.nativeapp.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kathamotion.nativeapp.engine.KathaCanvasRenderer
import com.kathamotion.nativeapp.engine.NativeMp4Exporter
import com.kathamotion.nativeapp.engine.NativeTtsManager
import com.kathamotion.nativeapp.model.DemoStory
import com.kathamotion.nativeapp.model.KathaJsonParser
import com.kathamotion.nativeapp.model.KathaProject
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KathaStudioApp(
    initialJson: String,
    onSaveJsonPref: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var rawJson by remember { mutableStateOf(initialJson) }
    var project by remember {
        mutableStateOf(
            KathaJsonParser.parse(initialJson).getOrElse {
                KathaJsonParser.parse(DemoStory.defaultJson).getOrThrow()
            }
        )
    }
    var parseStatus by remember { mutableStateOf("Ready — ${project.shots.size} shots, ${project.actors.size} actors") }
    var isPortrait by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }

    // Playback state
    var isPlaying by remember { mutableStateOf(false) }
    var currentTime by remember { mutableFloatStateOf(0f) }
    var ttsEnabled by remember { mutableStateOf(true) }
    var lastSpokenShotId by remember { mutableStateOf("") }

    // Export state
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var exportStatus by remember { mutableStateOf("Hardware H.264 MP4 export ready.") }
    var exportFps by remember { mutableIntStateOf(30) }

    val ttsManager = remember { NativeTtsManager(context) }
    DisposableEffect(Unit) {
        onDispose { ttsManager.shutdown() }
    }

    // Native Android Document Picker for .json import
    val jsonPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!content.isNullOrBlank()) {
                    rawJson = content
                    KathaJsonParser.parse(content).onSuccess { parsed ->
                        project = parsed
                        currentTime = 0f
                        isPlaying = false
                        onSaveJsonPref(content)
                        parseStatus = "Imported ${parsed.shots.size} shots, ${parsed.actors.size} actors"
                        Toast.makeText(context, "Loaded JSON project!", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        parseStatus = "JSON error: ${err.message}"
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Could not read file: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    // Native 60fps playback ticker
    LaunchedEffect(isPlaying, project) {
        if (!isPlaying) {
            ttsManager.stop()
            lastSpokenShotId = ""
            return@LaunchedEffect
        }
        var lastNs = System.nanoTime()
        while (isPlaying) {
            val now = System.nanoTime()
            val dt = ((now - lastNs) / 1_000_000_000f).coerceIn(0f, 0.08f)
            lastNs = now
            currentTime += dt
            if (currentTime >= project.totalDurationSec) {
                currentTime = 0f
                isPlaying = false
                lastSpokenShotId = ""
                break
            }
            val currentShot = KathaCanvasRenderer.findShotAtTime(project, currentTime)?.first
            if (ttsEnabled && currentShot != null && currentShot.id != lastSpokenShotId) {
                lastSpokenShotId = currentShot.id
                if (currentShot.ttsText.isNotBlank()) {
                    ttsManager.speak(currentShot.ttsText)
                }
            }
            delay(16L)
        }
    }

    Scaffold(
        containerColor = Color(0xFF0B0D12),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "KathaMotion Native",
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = Color.White
                        )
                        Text(
                            project.title,
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF111622)),
                actions = {
                    OutlinedButton(
                        onClick = { isPortrait = !isPortrait },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(if (isPortrait) "9:16" else "16:9", color = Color(0xFF38BDF8), fontSize = 12.sp)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF111622)) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Movie, contentDescription = "Timeline") },
                    label = { Text("Timeline") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Code, contentDescription = "JSON") },
                    label = { Text("JSON") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.People, contentDescription = "Cast") },
                    label = { Text("Cast") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Videocam, contentDescription = "Export") },
                    label = { Text("Export") }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Color(0xFF0B0D12))
        ) {
            // Native 2D Canvas Preview Stage (shown on Timeline, Cast, Export tabs)
            if (selectedTab != 1) {
                PreviewStageCard(
                    project = project,
                    currentTime = currentTime,
                    isPortrait = isPortrait,
                    isPlaying = isPlaying,
                    ttsEnabled = ttsEnabled,
                    onTogglePlay = { isPlaying = !isPlaying },
                    onToggleTts = { ttsEnabled = !ttsEnabled },
                    onSeek = { newT ->
                        currentTime = newT
                        lastSpokenShotId = ""
                    },
                    onStepShot = { delta ->
                        val starts = mutableListOf<Float>()
                        var acc = 0f
                        project.shots.forEach {
                            starts.add(acc)
                            acc += it.duration
                        }
                        val curIdx = starts.indexOfLast { it <= currentTime + 0.05f }.coerceAtLeast(0)
                        val nextIdx = (curIdx + delta).coerceIn(0, (starts.size - 1).coerceAtLeast(0))
                        if (starts.isNotEmpty()) {
                            currentTime = starts[nextIdx]
                            lastSpokenShotId = ""
                        }
                    }
                )
            }

            when (selectedTab) {
                0 -> TimelineTab(
                    project = project,
                    currentTime = currentTime,
                    onSelectShotTime = { t ->
                        currentTime = t
                        lastSpokenShotId = ""
                    }
                )
                1 -> JsonEditorTab(
                    rawJson = rawJson,
                    status = parseStatus,
                    onJsonChange = { rawJson = it },
                    onApply = {
                        KathaJsonParser.parse(rawJson).onSuccess { parsed ->
                            project = parsed
                            currentTime = 0f
                            isPlaying = false
                            onSaveJsonPref(rawJson)
                            parseStatus = "Applied: ${parsed.shots.size} shots, ${parsed.actors.size} actors"
                            Toast.makeText(context, "Project updated!", Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            parseStatus = "Parse error: ${err.message}"
                        }
                    },
                    onAutoFix = {
                        rawJson = KathaJsonParser.autoFixJson(rawJson)
                        KathaJsonParser.parse(rawJson).onSuccess { parsed ->
                            project = parsed
                            onSaveJsonPref(rawJson)
                            parseStatus = "Auto-fixed & applied (${parsed.shots.size} shots)"
                        }.onFailure { err ->
                            parseStatus = "Still invalid: ${err.message}"
                        }
                    },
                    onImportFile = {
                        jsonPickerLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    },
                    onLoadDemo = {
                        rawJson = DemoStory.defaultJson
                        project = KathaJsonParser.parse(rawJson).getOrThrow()
                        currentTime = 0f
                        onSaveJsonPref(rawJson)
                        parseStatus = "Demo story loaded"
                    }
                )
                2 -> CastAndScenesTab(project = project)
                3 -> ExportTab(
                    project = project,
                    isPortrait = isPortrait,
                    fps = exportFps,
                    isExporting = isExporting,
                    progress = exportProgress,
                    status = exportStatus,
                    onTogglePortrait = { isPortrait = it },
                    onSelectFps = { exportFps = it },
                    onStartExport = {
                        if (isExporting) return@ExportTab
                        isPlaying = false
                        isExporting = true
                        exportProgress = 0f
                        exportStatus = "Encoding native H.264 MP4..."
                        val outW = if (isPortrait) 720 else 1280
                        val outH = if (isPortrait) 1280 else 720
                        scope.launch {
                            val res = NativeMp4Exporter.exportToMp4(
                                context = context,
                                project = project,
                                width = outW,
                                height = outH,
                                fps = exportFps
                            ) { prog, frame, total ->
                                exportProgress = prog
                                exportStatus = "Rendering frame $frame / $total (${(prog * 100).toInt()}%)"
                            }
                            isExporting = false
                            exportStatus = res.message
                            Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun PreviewStageCard(
    project: KathaProject,
    currentTime: Float,
    isPortrait: Boolean,
    isPlaying: Boolean,
    ttsEnabled: Boolean,
    onTogglePlay: () -> Unit,
    onToggleTts: () -> Unit,
    onSeek: (Float) -> Unit,
    onStepShot: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0E131E))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .then(
                    if (isPortrait) Modifier.height(235.dp).aspectRatio(9f / 16f)
                    else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                )
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
                .background(Color.Black)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawIntoCanvas { composeCanvas ->
                    KathaCanvasRenderer.renderFrame(
                        canvas = composeCanvas.nativeCanvas,
                        width = size.width.toInt().coerceAtLeast(1),
                        height = size.height.toInt().coerceAtLeast(1),
                        project = project,
                        globalTimeSec = currentTime
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { onStepShot(-1) }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = Color.White)
            }
            IconButton(
                onClick = onTogglePlay,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFF59E0B))
            ) {
                Icon(
                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = Color(0xFF0B0D12)
                )
            }
            IconButton(onClick = { onStepShot(1) }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White)
            }

            Slider(
                value = currentTime.coerceIn(0f, project.totalDurationSec),
                onValueChange = onSeek,
                valueRange = 0f..project.totalDurationSec,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFF38BDF8),
                    activeTrackColor = Color(0xFF38BDF8)
                )
            )

            Text(
                text = String.format("%.1fs", currentTime),
                color = Color(0xFFCBD5E1),
                fontSize = 12.sp,
                modifier = Modifier.width(40.dp)
            )

            IconButton(onClick = onToggleTts, modifier = Modifier.size(36.dp)) {
                Icon(
                    if (ttsEnabled) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                    contentDescription = "TTS",
                    tint = if (ttsEnabled) Color(0xFF38BDF8) else Color(0xFF64748B)
                )
            }
        }
    }
}

@Composable
private fun TimelineTab(
    project: KathaProject,
    currentTime: Float,
    onSelectShotTime: (Float) -> Unit
) {
    val activeShotId = KathaCanvasRenderer.findShotAtTime(project, currentTime)?.first?.id
    var acc = 0f
    val shotStarts = project.shots.map { s ->
        val start = acc
        acc += s.duration
        start
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(project.shots) { idx, shot ->
            val isActive = shot.id == activeShotId
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectShotTime(shotStarts[idx]) }
                    .border(
                        width = if (isActive) 1.5.dp else 1.dp,
                        color = if (isActive) Color(0xFFF59E0B) else Color(0xFF1E293B),
                        shape = RoundedCornerShape(12.dp)
                    ),
                colors = CardDefaults.cardColors(
                    containerColor = if (isActive) Color(0xFF1B2336) else Color(0xFF121826)
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "#${idx + 1} ${shot.id} • ${shot.scene}",
                            color = Color(0xFF38BDF8),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        Text(
                            "${shot.duration}s • ${shot.camera.shotType}",
                            color = Color(0xFFF59E0B),
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        shot.caption.ifBlank { shot.ttsText.ifBlank { "(No caption)" } },
                        color = Color.White,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Cast: ${shot.cast.joinToString(", ") { it.actor }.ifBlank { "None" }}",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun JsonEditorTab(
    rawJson: String,
    status: String,
    onJsonChange: (String) -> Unit,
    onApply: () -> Unit,
    onAutoFix: () -> Unit,
    onImportFile: () -> Unit,
    onLoadDemo: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = onApply,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text("Apply", color = Color(0xFF0B0D12), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            FilledTonalButton(
                onClick = onAutoFix,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("Auto-Fix", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onImportFile,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(".json", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onLoadDemo,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("Demo", fontSize = 12.sp)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(status, color = Color(0xFF38BDF8), fontSize = 12.sp)
        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = rawJson,
            onValueChange = onJsonChange,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = Color(0xFFE2E8F0)
            )
        )
    }
}

@Composable
private fun CastAndScenesTab(project: KathaProject) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Actors (${project.actors.size})", color = Color(0xFFF59E0B), fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        itemsIndexed(project.actors.values.toList()) { _, actor ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF121826)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(actor.primary))
                            .border(2.dp, Color(actor.skin), CircleShape)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text("${actor.name} (${actor.id})", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Build: ${actor.build} • Hair: ${actor.hairStyle} • Outfit: ${actor.outfit}",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text("Scenes (${project.scenes.size})", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        itemsIndexed(project.scenes.entries.toList()) { _, entry ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF121826)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(entry.key, color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(
                        "BG layers: ${entry.value.bg.size} • FG layers: ${entry.value.fg.size} • Camera angles: ${entry.value.angles.size}",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportTab(
    project: KathaProject,
    isPortrait: Boolean,
    fps: Int,
    isExporting: Boolean,
    progress: Float,
    status: String,
    onTogglePortrait: (Boolean) -> Unit,
    onSelectFps: (Int) -> Unit,
    onStartExport: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Native Hardware MP4 Export", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(
            "Encodes directly using Android MediaCodec (H.264) + MediaMuxer into your Downloads folder.",
            color = Color(0xFF94A3B8),
            fontSize = 13.sp
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { onTogglePortrait(false) },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (!isPortrait) Color(0xFF38BDF8) else Color(0xFF1E293B)
                )
            ) {
                Text("16:9 HD (1280×720)", color = if (!isPortrait) Color(0xFF0B0D12) else Color.White)
            }
            FilledTonalButton(
                onClick = { onTogglePortrait(true) },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (isPortrait) Color(0xFF38BDF8) else Color(0xFF1E293B)
                )
            ) {
                Text("9:16 Reels (720×1280)", color = if (isPortrait) Color(0xFF0B0D12) else Color.White)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(24, 30).forEach { targetFps ->
                OutlinedButton(
                    onClick = { onSelectFps(targetFps) },
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (fps == targetFps) Color(0xFF1E293B) else Color.Transparent
                    )
                ) {
                    Text("$targetFps FPS", color = if (fps == targetFps) Color(0xFFF59E0B) else Color.White)
                }
            }
        }

        Button(
            onClick = onStartExport,
            enabled = !isExporting && project.shots.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B)),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text(
                if (isExporting) "Rendering MP4..." else "Render Native MP4 (${String.format("%.1f", project.totalDurationSec)}s)",
                color = Color(0xFF0B0D12),
                fontWeight = FontWeight.Bold
            )
        }

        if (isExporting) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = Color(0xFF38BDF8),
                trackColor = Color(0xFF1E293B)
            )
        }

        Text(status, color = Color(0xFFCBD5E1), fontSize = 13.sp)
    }
}
