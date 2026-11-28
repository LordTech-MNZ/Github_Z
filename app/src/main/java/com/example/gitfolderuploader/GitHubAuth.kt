package com.example.gitfolderuploader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class DeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresIn: Int,
    val interval: Int
)

/** Inicio de sesión con GitHub mediante OAuth Device Flow (no requiere secreto en la app). */
object GitHubAuth {

    const val CLIENT_ID = "Ov23liymT9Val5gv0lWT"
    private const val SCOPE = "repo workflow"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Bloqueante: llamar desde Dispatchers.IO. */
    fun requestDeviceCode(): DeviceCode {
        val json = postForm(
            "https://github.com/login/device/code",
            FormBody.Builder()
                .add("client_id", CLIENT_ID)
                .add("scope", SCOPE)
                .build()
        )
        val error = json.optString("error", "")
        if (error.isNotEmpty()) {
            if (error == "device_flow_disabled") {
                throw IllegalStateException("Activa \"Enable Device Flow\" en tu OAuth App de GitHub.")
            }
            throw IllegalStateException(json.optString("error_description", error))
        }
        return DeviceCode(
            deviceCode = json.getString("device_code"),
            userCode = json.getString("user_code"),
            verificationUri = json.optString("verification_uri", "https://github.com/login/device"),
            expiresIn = json.optInt("expires_in", 900),
            interval = json.optInt("interval", 5)
        )
    }

    /** Espera a que el usuario autorice el código y devuelve el token de acceso. */
    suspend fun pollForToken(device: DeviceCode): String = withContext(Dispatchers.IO) {
        var interval = maxOf(device.interval, 5)
        val deadline = System.currentTimeMillis() + device.expiresIn * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val json = try {
                postForm(
                    "https://github.com/login/oauth/access_token",
                    FormBody.Builder()
                        .add("client_id", CLIENT_ID)
                        .add("device_code", device.deviceCode)
                        .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                        .build()
                )
            } catch (e: IOException) {
                continue
            }
            val accessToken = json.optString("access_token", "")
            if (accessToken.isNotEmpty()) return@withContext accessToken

            when (json.optString("error", "")) {
                "", "authorization_pending" -> Unit
                "slow_down" -> interval = json.optInt("interval", interval + 5)
                "expired_token" -> throw IllegalStateException("El código expiró. Inicia sesión de nuevo.")
                "access_denied" -> throw IllegalStateException("Cancelaste la autorización en GitHub.")
                else -> throw IllegalStateException(
                    json.optString("error_description", "No se pudo iniciar sesión.")
                )
            }
        }
        throw IllegalStateException("El código expiró. Inicia sesión de nuevo.")
    }

    private fun postForm(url: String, form: FormBody): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "GitFolderUploader")
            .post(form)
            .build()
        return client.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            try {
                JSONObject(text)
            } catch (e: Exception) {
                throw IOException("Respuesta inválida de GitHub (${resp.code}).")
            }
        }
    }
}
