package com.example.gitfolderuploader

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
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

        if (vm.loginState == LoginState.LoggedIn) {
            UploadSection(vm = vm, onPickFolder = { picker.launch(null) })
        } else {
            LoginSection(vm)
        }
    }
}

@Composable
fun LoginSection(vm: MainViewModel) {
    val context = LocalContext.current

    Text(
        "Inicia sesión con tu cuenta de GitHub para elegir un repositorio y subir carpetas completas.",
        style = MaterialTheme.typography.bodyMedium
    )
    if (vm.loginError.isNotEmpty()) {
        Text(vm.loginError, color = MaterialTheme.colorScheme.error)
    }

    when (val state = vm.loginState) {
        is LoginState.Waiting -> {
            Text("Tu código:", style = MaterialTheme.typography.bodyMedium)
            Text(
                state.userCode,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold
            )
            Button(
                onClick = {
                    copyToClipboard(context, state.userCode)
                    openUrl(context, state.verificationUri)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Copiar código y abrir GitHub")
            }
            Text(
                "En GitHub pega el código y pulsa Autorizar. Después regresa a esta app.",
                style = MaterialTheme.typography.bodySmall
            )
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { vm.cancelLogin() }, modifier = Modifier.fillMaxWidth()) {
                Text("Cancelar")
            }
        }
        is LoginState.Requesting -> {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("Pidiendo código a GitHub…", style = MaterialTheme.typography.bodySmall)
        }
        else -> {
            Button(onClick = { vm.startLogin() }, modifier = Modifier.fillMaxWidth()) {
                Text("Iniciar sesión con GitHub")
            }
        }
    }
}

@Composable
fun UploadSection(vm: MainViewModel, onPickFolder: () -> Unit) {
    var showRepoDialog by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (vm.userLogin.isNotEmpty()) "Sesión: @${vm.userLogin}" else "Sesión iniciada",
            style = MaterialTheme.typography.bodyMedium
        )
        TextButton(onClick = { vm.logout() }, enabled = !vm.uploading) {
            Text("Cerrar sesión")
        }
    }

    OutlinedButton(
        onClick = { showRepoDialog = true },
        enabled = !vm.uploading,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(if (vm.repo.isEmpty()) "Elegir repositorio" else "Repositorio: ${vm.repo} (cambiar)")
    }
    if (vm.reposLoading) {
        Text("Cargando tus repositorios…", style = MaterialTheme.typography.bodySmall)
    }
    if (vm.repoError.isNotEmpty()) {
        Text(vm.repoError, color = MaterialTheme.colorScheme.error)
    }

    OutlinedTextField(
        value = vm.branch,
        onValueChange = { vm.branch = it },
        label = { Text("Rama (vacío = la principal)") },
        singleLine = true,
        enabled = !vm.uploading,
        modifier = Modifier.fillMaxWidth()
    )

    OutlinedButton(
        onClick = onPickFolder,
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

    if (showRepoDialog) {
        RepoPickerDialog(
            vm = vm,
            onDismiss = { showRepoDialog = false }
        )
    }
}

@Composable
fun RepoPickerDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = vm.repos.filter { it.fullName.contains(query, ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tus repositorios") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Buscar") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (vm.reposLoading) {
                    Text("Cargando…", style = MaterialTheme.typography.bodySmall)
                } else if (filtered.isEmpty()) {
                    Text(
                        "No hay repositorios con permiso de escritura.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(filtered, key = { it.fullName }) { info ->
                        Text(
                            text = if (info.isPrivate) "${info.fullName}  ·  privado" else info.fullName,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.selectRepo(info)
                                    onDismiss()
                                }
                                .padding(vertical = 12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.loadRepos() }) { Text("Actualizar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        }
    )
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Código de GitHub", text))
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        // Sin navegador disponible: el usuario puede abrir la dirección a mano.
    }
}
