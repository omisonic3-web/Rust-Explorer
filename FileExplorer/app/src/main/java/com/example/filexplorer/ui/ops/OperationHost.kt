package com.example.filexplorer.ui.ops

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.filexplorer.data.ops.OperationManager
import com.example.filexplorer.data.ops.OperationState
import com.example.filexplorer.domain.model.ConflictDecision
import com.example.filexplorer.domain.model.ConflictResolution
import com.example.filexplorer.ui.components.LocalSnackbar
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject

@HiltViewModel
class OperationViewModel @Inject constructor(val manager: OperationManager) : ViewModel()

/** Progress card (pause / cancel), conflict bottom sheet and the finished snackbar with Undo. Mount once, above all tabs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OperationHost(modifier: Modifier = Modifier, vm: OperationViewModel = hiltViewModel()) {
    val state by vm.manager.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current

    LaunchedEffect(state) {
        (state as? OperationState.Finished)?.let { f ->
            val result = snackbar.showSnackbar(f.message, actionLabel = if (f.undo != null) "Undo" else null, withDismissAction = true, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) f.undo?.let(vm.manager::undo)
            vm.manager.dismissFinished()
        }
    }

    val running = when (val s = state) { is OperationState.Running -> s; is OperationState.AwaitingConflict -> s.running; else -> null }
    if (running != null) {
        ElevatedCard(modifier.fillMaxWidth().padding(12.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (running.paused) "${running.label} (paused)" else running.label, style = MaterialTheme.typography.titleSmall)
                        if (running.currentItem.isNotEmpty()) Text(running.currentItem, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton({ if (running.paused) vm.manager.resume() else vm.manager.pause() }) {
                        Icon(if (running.paused) Icons.Default.PlayArrow else Icons.Default.Pause, if (running.paused) "Resume" else "Pause")
                    }
                    IconButton(vm.manager::cancel) { Icon(Icons.Default.Close, "Cancel") }
                }
                if (running.progress != null) LinearProgressIndicator({ running.progress }, Modifier.fillMaxWidth().padding(top = 8.dp))
                else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
    }

    (state as? OperationState.AwaitingConflict)?.let { s ->
        var applyAll by remember(s.conflict) { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { vm.manager.resolveConflict(ConflictResolution(ConflictDecision.SKIP)) }) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Item already exists", style = MaterialTheme.typography.titleLarge)
                Text("“${File(s.conflict.targetPath).name}” already exists in the destination folder.")
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(applyAll, { applyAll = it }); Text("Apply to all remaining conflicts") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ vm.manager.resolveConflict(ConflictResolution(ConflictDecision.SKIP, applyAll)) }, Modifier.weight(1f)) { Text("Skip") }
                    OutlinedButton({ vm.manager.resolveConflict(ConflictResolution(ConflictDecision.KEEP_BOTH, applyAll)) }, Modifier.weight(1f)) { Text("Keep both") }
                    Button({ vm.manager.resolveConflict(ConflictResolution(ConflictDecision.REPLACE, applyAll)) }, Modifier.weight(1f)) { Text("Replace") }
                }
            }
        }
    }
}
