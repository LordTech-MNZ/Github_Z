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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface LoginState {
    data object LoggedOut : LoginState
    data object Requesting : LoginState
    data class Waiting(val userCode: String, val verificationUri: String) : LoginState
    data object LoggedIn : LoginState
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SecureStore(app)

    // Sesión
    var token by mutableStateOf(store.token)
    var userLogin by mutableStateOf(store.login)
    var loginState by mutableStateOf<LoginState>(
        if (store.token.isNotBlank()) LoginState.LoggedIn else LoginState.LoggedOut
    )
    var loginError by mutableStateOf("")

    // Repositorios
    var repos by mutableStateOf<List<RepoInfo>>(emptyList())
    var reposLoading by mutableStateOf(false)
    var repoError by mutableStateOf("")
    var repo by mutableStateOf(store.repo)

    // Subida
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
    private var loginJob: Job? = null

    init {
        if (token.isNotBlank()) loadRepos()
    }

    // ---------- Inicio de sesión ----------

    fun startLogin() {
        if (loginState != LoginState.LoggedOut) return
        loginError = ""
        loginState = LoginState.Requesting
        loginJob = viewModelScope.launch {
            try {
                val device = withContext(Dispatchers.IO) { GitHubAuth.requestDeviceCode() }
                loginState = LoginState.Waiting(device.userCode, device.verificationUri)
                val newToken = GitHubAuth.pollForToken(device)
                val login = withContext(Dispatchers.IO) { GitHubApi(newToken).getUserLogin() }
                store.token = newToken
                store.login = login
                token = newToken
                userLogin = login
                loginState = LoginState.LoggedIn
                loadRepos()
            } catch (e: CancellationException) {
                loginState = LoginState.LoggedOut
                throw e
            } catch (e: Exception) {
                loginError = e.message ?: "No se pudo iniciar sesión."
                loginState = LoginState.LoggedOut
            }
        }
    }

    fun cancelLogin() {
        loginJob?.cancel()
    }

    fun logout() {
        loginJob?.cancel()
        job?.cancel()
        store.clearSession()
        token = ""
        userLogin = ""
        repos = emptyList()
        repo = ""
        status = ""
        log.clear()
        loginState = LoginState.LoggedOut
    }

    // ---------- Repositorios ----------

    fun loadRepos() {
        val currentToken = token
        if (currentToken.isBlank() || reposLoading) return
        reposLoading = true
        repoError = ""
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { GitHubApi(currentToken).listRepos() }
                repos = list
                if (repo.isNotEmpty() && list.none { it.fullName == repo }) repo = ""
            } catch (e: ApiException) {
                if (e.code == 401) {
                    logout()
                    loginError = "Tu sesión expiró. Inicia sesión de nuevo."
                } else {
                    repoError = e.message ?: "No se pudieron cargar los repositorios."
                }
            } catch (e: Exception) {
                repoError = e.message ?: "No se pudieron cargar los repositorios."
            } finally {
                reposLoading = false
            }
        }
    }

    fun selectRepo(info: RepoInfo) {
        repo = info.fullName
        branch = ""
        store.repo = info.fullName
    }

    // ---------- Subida ----------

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
            status = "Inicia sesión primero."
            return
        }
        val chosenRepo = repo
        if (!chosenRepo.contains("/")) {
            status = "Elige un repositorio."
            return
        }

        val currentToken = token
        uploading = true
        progress = 0f
        log.clear()
        status = "Conectando con GitHub…"

        job = viewModelScope.launch {
            try {
                val api = GitHubApi(currentToken)
                val uploader = FolderUploader(getApplication<Application>(), api)
                val result = uploader.upload(
                    treeUri = uri,
                    repoFull = chosenRepo,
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
}
