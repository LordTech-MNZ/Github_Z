package com.example.gitfolderuploader

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class UploadResult(
    val uploaded: Int,
    val skipped: List<String>,
    val commitUrl: String?,
    val noChanges: Boolean
)

class FolderUploader(private val context: Context, private val api: GitHubApi) {

    private data class LocalFile(val doc: DocumentFile, val relPath: String)

    companion object {
        /** Límite por archivo para evitar quedarse sin memoria en el teléfono. */
        const val MAX_FILE_BYTES = 20L * 1024 * 1024
        private const val TREE_CHUNK = 300
    }

    suspend fun upload(
        treeUri: Uri,
        repoFull: String,
        branchInput: String,
        destFolder: String,
        message: String,
        onProgress: (done: Int, total: Int, current: String) -> Unit
    ): UploadResult = withContext(Dispatchers.IO) {
        val parts = repoFull.split("/")
        val owner = parts[0]
        val repo = parts[1]

        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("No se pudo abrir la carpeta seleccionada.")

        onProgress(0, 0, "Leyendo carpeta…")
        val files = collect(root)
        if (files.isEmpty()) throw IllegalStateException("La carpeta no contiene archivos.")

        val branch = branchInput.ifBlank { api.getDefaultBranch(owner, repo) }
        val headSha = api.getBranchHeadSha(owner, repo, branch)
        val baseTree = api.getCommitTreeSha(owner, repo, headSha)

        val cleanDest = destFolder.trim().trim('/')
        val prefix = if (cleanDest.isEmpty()) "" else "$cleanDest/"

        val entries = mutableListOf<TreeEntry>()
        val skipped = mutableListOf<String>()

        for ((index, f) in files.withIndex()) {
            currentCoroutineContext().ensureActive()
            onProgress(index, files.size, f.relPath)

            val size = f.doc.length()
            if (size > MAX_FILE_BYTES) {
                skipped.add("${f.relPath} (supera 20 MB)")
                continue
            }
            val bytes: ByteArray? = try {
                context.contentResolver.openInputStream(f.doc.uri)?.use { it.readBytes() }
            } catch (e: Exception) {
                null
            }
            if (bytes == null) {
                skipped.add("${f.relPath} (no se pudo leer)")
                continue
            }
            if (bytes.size > MAX_FILE_BYTES) {
                skipped.add("${f.relPath} (supera 20 MB)")
                continue
            }
            val blobSha = api.createBlob(owner, repo, bytes)
            entries.add(TreeEntry(prefix + f.relPath, blobSha))
        }

        if (entries.isEmpty()) throw IllegalStateException("No se pudo subir ningún archivo.")

        var currentTree = baseTree
        for (chunk in entries.chunked(TREE_CHUNK)) {
            currentCoroutineContext().ensureActive()
            onProgress(files.size, files.size, "Armando el árbol de archivos…")
            currentTree = api.createTree(owner, repo, currentTree, chunk)
        }

        if (currentTree == baseTree) {
            return@withContext UploadResult(0, skipped, null, true)
        }

        currentCoroutineContext().ensureActive()
        onProgress(files.size, files.size, "Creando commit…")
        val commitSha = api.createCommit(owner, repo, message, currentTree, headSha)
        api.updateRef(owner, repo, branch, commitSha)

        onProgress(files.size, files.size, "Listo")
        UploadResult(
            uploaded = entries.size,
            skipped = skipped,
            commitUrl = "https://github.com/$owner/$repo/commit/$commitSha",
            noChanges = false
        )
    }

    private fun collect(root: DocumentFile): List<LocalFile> {
        val result = mutableListOf<LocalFile>()
        val stack = ArrayDeque<Pair<DocumentFile, String>>()
        stack.addLast(Pair(root, ""))
        while (stack.isNotEmpty()) {
            val (dir, prefix) = stack.removeLast()
            for (child in dir.listFiles()) {
                val name = child.name ?: continue
                if (child.isDirectory) {
                    if (name == ".git") continue
                    stack.addLast(Pair(child, "$prefix$name/"))
                } else if (child.isFile) {
                    result.add(LocalFile(child, "$prefix$name"))
                }
            }
        }
        result.sortBy { it.relPath }
        return result
    }
}
