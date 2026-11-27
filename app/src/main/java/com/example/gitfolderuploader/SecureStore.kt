package com.example.gitfolderuploader

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Guarda la sesión (token, usuario, último repo) de forma cifrada. Si el cifrado falla, no se guarda nada. */
class SecureStore(context: Context) {

    private val prefs: SharedPreferences? = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        null
    }

    var token: String
        get() = prefs?.getString("token", "") ?: ""
        set(value) {
            prefs?.edit()?.putString("token", value)?.apply()
        }

    var login: String
        get() = prefs?.getString("login", "") ?: ""
        set(value) {
            prefs?.edit()?.putString("login", value)?.apply()
        }

    var repo: String
        get() = prefs?.getString("repo", "") ?: ""
        set(value) {
            prefs?.edit()?.putString("repo", value)?.apply()
        }

    fun clearSession() {
        prefs?.edit()?.clear()?.apply()
    }
}
