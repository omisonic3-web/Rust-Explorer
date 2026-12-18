package com.example.filexplorer.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.filexplorer.ui.components.LocalSnackbar
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import javax.inject.Inject

@HiltViewModel
class TextEditorViewModel @Inject constructor() : ViewModel() {
    var text by mutableStateOf("")
    var original by mutableStateOf("")
    var charset by mutableStateOf("UTF-8")
    var error by mutableStateOf<String?>(null)
    var loaded by mutableStateOf(false)
    val dirty get() = text != original
    private var loadedPath: String? = null

    fun load(path: String) {
        if (loadedPath == path) return
        loadedPath = path
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(path)
                    require(f.length() <= 5L * 1024 * 1024) { "File is larger than 5 MB; open it with another app" }
                    val bytes = f.readBytes()
                    // strict UTF-8 first; if the bytes are not valid UTF-8 fall back to ISO-8859-1 (never fails)
                    val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    try { charset = "UTF-8"; decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString() }
                    catch (e: CharacterCodingException) { charset = "ISO-8859-1"; String(bytes, Charsets.ISO_8859_1) }
                }.onSuccess { text = it; original = it }.onFailure { error = it.message }
            }
            loaded = true
        }
    }

    suspend fun save(path: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val f = File(path)
            val tmp = File(f.parentFile, ".${f.name}.tmp")
            tmp.writeBytes(text.toByteArray(charset(charset)))
            check(tmp.renameTo(f) || (f.delete() && tmp.renameTo(f))) { "Could not replace the original file" }   // atomic-ish write: never truncates on failure
            original = text
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditorScreen(path: String, onBack: () -> Unit, vm: TextEditorViewModel = hiltViewModel()) {
    ImmersiveViewerMode()
    LaunchedEffect(path) { vm.load(path) }
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    val matches = remember(vm.text, query) { if (query.isBlank()) 0 else Regex(Regex.escape(query), RegexOption.IGNORE_CASE).findAll(vm.text).count() }
    val lineCount = vm.text.count { it == '\n' } + 1
    val editable = File(path).extension.lowercase() in setOf("txt", "json", "xml", "log", "md", "csv", "yml", "yaml", "ini", "properties")

    androidx.activity.compose.BackHandler(vm.dirty) { confirmExit = true }

    Scaffold(topBar = {
        TopAppBar(
            title = { Column { Text(File(path).name, maxLines = 1); Text("${vm.charset} · $lineCount lines", style = MaterialTheme.typography.labelSmall) } },
            navigationIcon = { IconButton({ if (vm.dirty) confirmExit = true else onBack() }) { Icon(Icons.Default.ArrowBack, "Back") } },
            actions = {
                IconButton({ searching = !searching }) { Icon(Icons.Default.Search, "Find") }
                if (editable) IconButton(enabled = vm.dirty, onClick = {
                    scope.launch { vm.save(path).fold({ snackbar.showSnackbar("Saved") }, { snackbar.showSnackbar(it.message ?: "Save failed") }) }
                }) { Icon(Icons.Default.Save, "Save") }
            })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (searching) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), singleLine = true,
                label = { Text("Find in file") }, supportingText = { if (query.isNotBlank()) Text("$matches match(es)") })
            when {
                vm.error != null -> Text(vm.error!!, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
                !vm.loaded -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    // line-number gutter
                    Text((1..lineCount).joinToString("\n"), Modifier.background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 8.dp, vertical = 4.dp),
                        style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End))
                    BasicTextField(vm.text, { if (editable) vm.text = it }, Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 4.dp), readOnly = !editable,
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
                }
            }
        }
    }
    if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false }, title = { Text("Discard changes?") },
        confirmButton = { TextButton({ confirmExit = false; onBack() }) { Text("Discard") } },
        dismissButton = { TextButton({ confirmExit = false }) { Text("Keep editing") } })
}
