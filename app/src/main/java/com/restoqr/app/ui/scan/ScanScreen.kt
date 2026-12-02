package com.restoqr.app.ui.scan

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.restoqr.app.data.TableCode
import com.restoqr.app.ui.common.BackButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(onBack: () -> Unit, onTableScanned: (TableCode) -> Unit) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    // The analyzer fires many times per second; only act on the first valid code.
    var handled by remember { mutableStateOf(false) }
    var lastInvalid by remember { mutableStateOf<String?>(null) }
    fun handle(raw: String) {
        if (handled) return
        val code = TableCode.parse(raw)
        if (code == null) {
            lastInvalid = raw
            return
        }
        handled = true
        onTableScanned(code)
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Scan table QR") }, navigationIcon = { BackButton(onBack) }) }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (hasPermission) {
                    QrCameraPreview(onQrDetected = ::handle, modifier = Modifier.fillMaxSize())
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Text("Camera access is needed to scan the table QR code.")
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text("Allow camera")
                        }
                    }
                }
            }

            lastInvalid?.let {
                Text(
                    "That QR code isn't a RestoQR table code.",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            ManualCodeEntry(onSubmit = ::handle)
        }
    }
}

/** Fallback for emulators, damaged stickers, or testing: type e.g. "demo/T1". */
@Composable
private fun ManualCodeEntry(onSubmit: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val valid = TableCode.parse(text) != null
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Or enter table code") },
            placeholder = { Text("demo/T1") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Button(onClick = { onSubmit(text) }, enabled = valid) { Text("Go") }
    }
}
