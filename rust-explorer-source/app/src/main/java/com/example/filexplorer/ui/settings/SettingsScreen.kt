package com.example.filexplorer.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.filexplorer.data.engine.RustEngine
import com.example.filexplorer.data.prefs.AppPreferences
import com.example.filexplorer.data.repo.InsightsRepositoryImpl
import com.example.filexplorer.data.repo.StorageRepositoryImpl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import com.example.filexplorer.data.prefs.AppSettings
import com.example.filexplorer.ui.theme.DensityMode
import com.example.filexplorer.ui.theme.ThemeMode
import com.example.filexplorer.util.formatBytes
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class BenchState(val running: Boolean = false, val lines: List<String> = emptyList())

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val prefs: AppPreferences,
    @ApplicationContext private val ctx: Context,
    private val storage: StorageRepositoryImpl,
    private val insights: InsightsRepositoryImpl,
) : ViewModel() {
    val rustAvailable: Boolean = RustEngine.available
    val rustVersion: String? = RustEngine.version
    val bench = MutableStateFlow(BenchState())
    private var benchJob: Job? = null

    fun setRust(v: Boolean) = viewModelScope.launch { prefs.setUseRust(v) }
    fun cancelBenchmark() { benchJob?.cancel() }

    private suspend fun <T> timed(block: suspend () -> T): Pair<T, Long> { val t = System.nanoTime(); val r = block(); return r to (System.nanoTime() - t) / 1_000_000 }
    private fun fmt(ms: Long) = "%.1f s".format(ms / 1000.0)
    private fun speedup(k: Long, r: Long) = if (r > 0) " (%.1f×)".format(k.toDouble() / r) else ""

    /** Same job, both engines, same folder. A discarded Rust warm-up pass first, so both timed runs see a warm OS file cache. */
    fun runBenchmark() {
        if (bench.value.running || !RustEngine.available) return
        benchJob = viewModelScope.launch {
            val out = mutableListOf<String>()
            fun push(s: String) { out += s; bench.value = BenchState(true, out.toList()) }
            try {
                val vol = storage.volumes().firstOrNull() ?: run { bench.value = BenchState(false, listOf("No storage volume found")); return@launch }
                push("Warming up…"); storage.breakdownWith(vol, true); out.clear()
                push("Scan · Kotlin…"); val (kb, kMs) = timed { storage.breakdownWith(vol, false) }
                out.clear(); push("Scan · Rust…"); val (rb, rMs) = timed { storage.breakdownWith(vol, true) }
                out.clear()
                push("Storage scan: Kotlin ${fmt(kMs)} · Rust ${fmt(rMs)}${speedup(kMs, rMs)}")
                push(if (kb.bytesByCategory == rb.bytesByCategory) "  results identical ✓" else "  results differ slightly (files changed during the run?)")
                push("Duplicates · Kotlin… (can take a while)")
                val (kd, kdMs) = timed { insights.duplicatesWith(vol.rootPath, false) }
                out.removeAt(out.lastIndex); push("Duplicates · Rust…")
                val (rd, rdMs) = timed { insights.duplicatesWith(vol.rootPath, true) }
                out.removeAt(out.lastIndex)
                push("Duplicate search: Kotlin ${fmt(kdMs)} · Rust ${fmt(rdMs)}${speedup(kdMs, rdMs)}")
                val same = kd.map { g -> g.map { it.path }.sorted() }.toSet() == rd.map { g -> g.map { it.path }.sorted() }.toSet()
                push(if (same) "  ${kd.size} groups, identical ✓" else "  Kotlin ${kd.size} groups vs Rust ${rd.size} groups — differ")
                bench.value = BenchState(false, out.toList())
            } catch (e: CancellationException) {
                bench.value = BenchState(false, out + "Stopped")
                throw e
            } catch (e: Exception) {
                bench.value = BenchState(false, out + "Failed: ${e.message}")
            }
        }
    }

    val settings = prefs.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    val cacheBytes = MutableStateFlow(0L)
    val version: String = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""

    init { measureCache() }

    private fun cacheDir() = File(ctx.cacheDir, "remote")
    fun measureCache() { viewModelScope.launch(Dispatchers.IO) { cacheBytes.value = cacheDir().walkTopDown().filter { it.isFile }.sumOf { it.length() } } }
    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = cacheDir()
            val removed = !dir.exists() || dir.deleteRecursively()
            cacheBytes.value = if (removed) 0L else runCatching {
                dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            }.getOrDefault(cacheBytes.value)
        }
    }

    fun theme(v: ThemeMode) = viewModelScope.launch { prefs.setTheme(v) }
    fun dynamic(v: Boolean) = viewModelScope.launch { prefs.setDynamic(v) }
    fun density(v: DensityMode) = viewModelScope.launch { prefs.setDensity(v) }
    fun hidden(v: Boolean) = viewModelScope.launch { prefs.setShowHidden(v) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val cache by vm.cacheBytes.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
            Text("SYSTEM CONFIGURATION", style = MaterialTheme.typography.titleLarge)
            Text("RUST EXPLORER  //  PREFERENCES", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }

        Section("Appearance")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.values().forEach { m ->
                FilterChip(
                    selected = s.theme == m,
                    onClick = { vm.theme(m) },
                    label = {
                        Text(
                            when (m) {
                                ThemeMode.SYSTEM -> "System"
                                ThemeMode.LIGHT -> "Light"
                                ThemeMode.DARK -> "Dark"
                                ThemeMode.AMOLED -> "AMOLED black"
                                ThemeMode.FROSTED -> "Frosted Glass"
                                ThemeMode.RUST_TECH -> "Rust Tech"
                            }
                        )
                    },
                )
            }
        }
        ListItem({ Text("Dynamic color") }, supportingContent = { Text("Match your wallpaper (Android 12+)") }, trailingContent = { Switch(s.dynamicColor, vm::dynamic) })
        Text("List density", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp))
        Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DensityMode.values().forEach { d -> FilterChip(s.density == d, { vm.density(d) }, { Text(d.name.lowercase().replaceFirstChar { it.uppercase() }) }) }
        }

        Section("Files")
        ListItem({ Text("Show hidden files") }, trailingContent = { Switch(s.showHidden, vm::hidden) })

        Section("Performance")
        val bench by vm.bench.collectAsStateWithLifecycle()
        ListItem({ Text("Rust engine (experimental)") },
            supportingContent = { Text(if (vm.rustAvailable) "Faster storage scan and duplicate search · ${vm.rustVersion}" else "Native library not found. Build core/ first (see core/README.md).") },
            trailingContent = { Switch(s.useRustEngine && vm.rustAvailable, vm::setRust, enabled = vm.rustAvailable) })
        Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(vm::runBenchmark, enabled = vm.rustAvailable && !bench.running) { Text("Compare engines") }
            if (bench.running) TextButton(vm::cancelBenchmark) { Text("Stop") }
        }
        if (bench.running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
        bench.lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 16.dp, top = 2.dp)) }
        Text("The comparison scans your whole storage with both engines; it can take a few minutes.", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 4.dp))

        Section("Storage")
        ListItem({ Text("Server download cache") }, supportingContent = { Text("${formatBytes(cache)} · files opened from servers; cleared automatically after a day") },
            trailingContent = { TextButton(vm::clearCache, enabled = cache > 0) { Text("Clear") } })

        Section("About")
        ListItem({ Text("Files ${vm.version}") }, supportingContent = { Text("Everything stays on your device. Server passwords are encrypted with the Android Keystore.") })
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(label: String) {
    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
}
