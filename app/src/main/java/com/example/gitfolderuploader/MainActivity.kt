package com.example.gitfolderuploader

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MainScreen()
                }
            }
        }
    }
}

@Composable
fun MainScreen(vm: MainViewModel = viewModel()) {
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) vm.onFolderPicked(uri)
    }

    // Mantiene la pantalla encendida mientras se sube.
    val view = LocalView.current
    DisposableEffect(vm.uploading) {
        view.keepScreenOn = vm.uploading
        onDispose { view.keepScreenOn = false }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Subir carpeta a GitHub", style = MaterialTheme.typography.headlineSmall)

        OutlinedTextField(
            value = vm.token,
            onValueChange = { vm.token = it },
            label = { Text("Token de GitHub") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            enabled = !vm.uploading,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = vm.repo,
            onValueChange = { vm.repo = it },
            label = { Text("Repositorio (usuario/repositorio)") },
            singleLine = true,
            enabled = !vm.uploading,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = vm.branch,
            onValueChange = { vm.branch = it },
            label = { Text("Rama (vacío = la principal)") },
            singleLine = true,
            enabled = !vm.uploading,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedButton(
            onClick = { picker.launch(null) },
            enabled = !vm.uploading,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (vm.folderUri == null) "Elegir carpeta" else "Carpeta: ${vm.folderName} (cambiar)")
        }

        OutlinedTextField(
            value = vm.destFolder,
            onValueChange = { vm.destFolder = it },
            label = { Text("Carpeta destino en el repo (vacío = raíz)") },
            singleLine = true,
            enabled = !vm.uploading,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = vm.commitMessage,
            onValueChange = { vm.commitMessage = it },
            label = { Text("Mensaje del commit") },
            enabled = !vm.uploading,
            modifier = Modifier.fillMaxWidth()
        )

        if (vm.uploading) {
            Button(onClick = { vm.cancel() }, modifier = Modifier.fillMaxWidth()) {
                Text("Cancelar")
            }
            LinearProgressIndicator(progress = { vm.progress }, modifier = Modifier.fillMaxWidth())
        } else {
            Button(onClick = { vm.startUpload() }, modifier = Modifier.fillMaxWidth()) {
                Text("Subir carpeta")
            }
        }

        if (vm.status.isNotEmpty()) {
            Text(vm.status, style = MaterialTheme.typography.bodyMedium)
        }
        vm.log.forEach { line ->
            Text(line, style = MaterialTheme.typography.bodySmall)
        }
    }
}
