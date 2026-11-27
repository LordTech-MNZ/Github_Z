package com.example.gitfolderuploader

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, message: String) : Exception(message)

data class TreeEntry(val path: String, val sha: String)

data class RepoInfo(val fullName: String, val isPrivate: Boolean, val defaultBranch: String)

/** Cliente mínimo de la API de GitHub (llamadas bloqueantes: usar fuera del hilo principal). */
class GitHubApi(private val token: String) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val base = "https://api.github.com"

    fun getUserLogin(): String =
        request("GET", "$base/user").getString("login")

    /** Repositorios donde el usuario puede escribir (propios, colaborador u organización). */
    fun listRepos(): List<RepoInfo> {
        val result = mutableListOf<RepoInfo>()
        for (page in 1..10) {
            val text = requestText(
                "GET",
                "$base/user/repos?per_page=100&page=$page&sort=pushed" +
                    "&affiliation=owner,collaborator,organization_member",
                null
            )
            val array = JSONArray(text)
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                if (o.optBoolean("archived", false)) continue
                val perms = o.optJSONObject("permissions")
                if (perms != null && !perms.optBoolean("push", false)) continue
                result.add(
                    RepoInfo(
                        fullName = o.getString("full_name"),
                        isPrivate = o.optBoolean("private", false),
                        defaultBranch = o.optString("default_branch", "main")
                    )
                )
            }
            if (array.length() < 100) break
        }
        return result
    }

    fun getDefaultBranch(owner: String, repo: String): String =
        request("GET", "$base/repos/$owner/$repo").optString("default_branch", "main")

    fun getBranchHeadSha(owner: String, repo: String, branch: String): String {
        try {
            val obj = request("GET", "$base/repos/$owner/$repo/git/ref/heads/$branch")
            return obj.getJSONObject("object").getString("sha")
        } catch (e: ApiException) {
            if (e.code == 404 || e.code == 409) {
                throw ApiException(
                    e.code,
                    "La rama \"$branch\" no existe o el repositorio está vacío. " +
                        "Crea el repositorio con un README y vuelve a intentarlo."
                )
            }
            throw e
        }
    }

    fun getCommitTreeSha(owner: String, repo: String, commitSha: String): String =
        request("GET", "$base/repos/$owner/$repo/git/commits/$commitSha")
            .getJSONObject("tree").getString("sha")

    fun createBlob(owner: String, repo: String, bytes: ByteArray): String {
        val body = JSONObject()
            .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
            .put("encoding", "base64")
        return request("POST", "$base/repos/$owner/$repo/git/blobs", body).getString("sha")
    }

    fun createTree(owner: String, repo: String, baseTree: String, entries: List<TreeEntry>): String {
        val array = JSONArray()
        for (e in entries) {
            array.put(
                JSONObject()
                    .put("path", e.path)
                    .put("mode", "100644")
                    .put("type", "blob")
                    .put("sha", e.sha)
            )
        }
        val body = JSONObject()
            .put("base_tree", baseTree)
            .put("tree", array)
        return request("POST", "$base/repos/$owner/$repo/git/trees", body).getString("sha")
    }

    fun createCommit(owner: String, repo: String, message: String, treeSha: String, parentSha: String): String {
        val body = JSONObject()
            .put("message", message)
            .put("tree", treeSha)
            .put("parents", JSONArray().put(parentSha))
        return request("POST", "$base/repos/$owner/$repo/git/commits", body).getString("sha")
    }

    fun updateRef(owner: String, repo: String, branch: String, commitSha: String) {
        val body = JSONObject()
            .put("sha", commitSha)
            .put("force", false)
        request("PATCH", "$base/repos/$owner/$repo/git/refs/heads/$branch", body)
    }

    private fun request(method: String, url: String, body: JSONObject? = null): JSONObject {
        val text = requestText(method, url, body)
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    private fun requestText(method: String, url: String, body: JSONObject?): String {
        var attempt = 0
        while (true) {
            attempt++
            val builder = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "GitFolderUploader")

            val payload = (body?.toString() ?: "{}").toRequestBody(jsonType)
            when (method) {
                "POST" -> builder.post(payload)
                "PATCH" -> builder.patch(payload)
                else -> builder.get()
            }

            var failure: ApiException? = null
            try {
                client.newCall(builder.build()).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        return text
                    }
                    failure = ApiException(resp.code, describeError(resp.code, text))
                }
            } catch (e: IOException) {
                failure = ApiException(-1, "Error de red: ${e.message}")
            }

            val f = failure ?: throw IllegalStateException("Respuesta inesperada de GitHub")
            val rateLimited = f.code == 429 ||
                (f.code == 403 && (f.message ?: "").contains("rate limit", ignoreCase = true))
            val retryable = f.code == -1 || rateLimited || f.code in 500..599
            if (!retryable || attempt >= 4) throw f
            Thread.sleep((if (rateLimited) 20_000L else 1_500L) * attempt)
        }
    }

    private fun describeError(code: Int, text: String): String {
        val apiMessage = try {
            JSONObject(text).optString("message", "")
        } catch (e: Exception) {
            ""
        }
        val hint = when (code) {
            401 -> "Tu sesión no es válida o expiró."
            403 -> "Sin permisos de escritura sobre este repositorio, o límite de uso alcanzado."
            404 -> "No encontrado: revisa el repositorio y que tu cuenta tenga acceso a él."
            409 -> "Conflicto (¿repositorio vacío?)."
            422 -> "GitHub rechazó los datos (¿la rama cambió mientras subías?)."
            else -> ""
        }
        return "GitHub $code: ${listOf(hint, apiMessage).filter { it.isNotBlank() }.joinToString(" ")}".trim()
    }
}
