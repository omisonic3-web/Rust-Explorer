package com.example.filexplorer.ui.browser

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.filexplorer.domain.model.FileDetails
import com.example.filexplorer.util.formatBytes
import com.example.filexplorer.util.formatDate
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsSheet(initial: FileDetails, loadChecksums: suspend () -> FileDetails?, onDismiss: () -> Unit) {
    var d by remember { mutableStateOf(initial) }
    var hashing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(d.item.name, style = MaterialTheme.typography.titleLarge)
            InfoRow("Path", d.item.path)
            InfoRow("Size", "${formatBytes(d.totalSizeBytes)} (${"%,d".format(d.totalSizeBytes)} bytes)")
            d.itemCount?.let { InfoRow("Files inside", it.toString()) }
            InfoRow("Type", d.mimeType ?: if (d.item.isDirectory) "Folder" else "Unknown")
            InfoRow("Modified", formatDate(d.item.modifiedMs))
            InfoRow("Permissions", d.permissions)
            if (!d.item.isDirectory) {
                if (d.sha256 == null) {
                    OutlinedButton(enabled = !hashing, onClick = { hashing = true; scope.launch { loadChecksums()?.let { d = it }; hashing = false } }) {
                        Text(if (hashing) "Calculating…" else "Calculate checksums")
                    }
                } else { InfoRow("SHA-256", d.sha256!!); InfoRow("MD5", d.md5 ?: "") }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SelectionContainer { Text(value, style = MaterialTheme.typography.bodyMedium) }
    }
}
