package com.example.gitfolderuploader

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SecureStore(app)

    var token by mutableStateOf(store.token)
    var repo by mutableStateOf(store.repo)
    var branch by mutableStateOf("")
    var destFolder by mutableStateOf("")
    var commitMessage by mutableStateOf("Subir carpeta desde Android")
    var folderUri by mutableStateOf<Uri?>(null)
    var folderName by mutableStateOf("")
    var uploading by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var status by mutableStateOf("")
    val log = mutableStateListOf<String>()

    private var job: Job? = null

    fun onFolderPicked(uri: Uri) {
        try {
            getApplication<Application>().contentResolver
                .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
            // No es crítico: el permiso temporal basta durante esta sesión.
        }
        val doc = DocumentFile.fromTreeUri(getApplication<Application>(), uri)
        folderUri = uri
        folderName = doc?.name ?: "carpeta"
        destFolder = folderName
        status = "Carpeta seleccionada: $folderName"
    }

    fun forgetToken() {
        store.clearToken()
        token = ""
    }

    fun cancel() {
        job?.cancel()
    }

    fun startUpload() {
        if (uploading) return
        val uri = folderUri
        if (uri == null) {
            status = "Primero elige una carpeta."
            return
        }
        if (token.isBlank()) {
            status = "Falta el token de GitHub."
            return
        }
        val cleanRepo = normalizeRepo(repo)
        if (cleanRepo == null) {
            status = "El repositorio debe tener el formato usuario/repositorio."
            return
        }

        val cleanToken = token.trim()
        store.token = cleanToken
        store.repo = cleanRepo
        uploading = true
        progress = 0f
        log.clear()
        status = "Conectando con GitHub…"

        job = viewModelScope.launch {
            try {
                val api = GitHubApi(cleanToken)
                val uploader = FolderUploader(getApplication<Application>(), api)
                val result = uploader.upload(
                    treeUri = uri,
                    repoFull = cleanRepo,
                    branchInput = branch.trim(),
                    destFolder = destFolder,
                    message = commitMessage.ifBlank { "Subir carpeta desde Android" }
                ) { done, total, current ->
                    progress = if (total == 0) 0f else done.toFloat() / total
                    status = if (total == 0) current else "($done/$total) $current"
                }
                if (result.noChanges) {
                    status = "No había cambios: todo ya estaba en el repositorio."
                } else {
                    progress = 1f
                    status = "¡Listo! Se subieron ${result.uploaded} archivos."
                    result.commitUrl?.let { log.add("Commit: $it") }
                }
                result.skipped.forEach { log.add("Omitido: $it") }
            } catch (e: CancellationException) {
                status = "Subida cancelada."
                throw e
            } catch (e: Exception) {
                status = "Error: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                uploading = false
            }
        }
    }

    private fun normalizeRepo(input: String): String? {
        val s = input.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removeSuffix("/")
            .removeSuffix(".git")
        return if (Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(s)) s else null
    }
}
