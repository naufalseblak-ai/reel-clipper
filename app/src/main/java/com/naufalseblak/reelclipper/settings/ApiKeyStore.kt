package com.naufalseblak.reelclipper.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Penyimpanan API key Gemini milik user.
 *
 * - Key HANYA tersimpan di HP ini, di EncryptedSharedPreferences
 *   (dienkripsi dengan kunci yang dikelola Android Keystore).
 * - TIDAK PERNAH di-hardcode di kode dan TIDAK PERNAH di-commit ke repo.
 * - Key hanya dikirim ke Google AI Studio (generativelanguage.googleapis.com)
 *   saat user menekan "Buat Subtitle", dan tidak dikirim ke tempat lain.
 * - Tanpa key, fitur subtitle nonaktif, tapi aplikasi tetap jalan normal.
 */
object ApiKeyStore {

    private const val PREFS_NAME = "reelclipper_secure_prefs"
    private const val KEY_API_KEY = "gemini_api_key"

    fun hasKey(context: Context): Boolean = getKey(context) != null

    fun getKey(context: Context): String? {
        return try {
            prefs(context).getString(KEY_API_KEY, null)?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }

    fun saveKey(context: Context, key: String) {
        prefs(context).edit().putString(KEY_API_KEY, key.trim()).apply()
    }

    fun clearKey(context: Context) {
        prefs(context).edit().remove(KEY_API_KEY).apply()
    }

    private fun prefs(context: Context): SharedPreferences {
        val appContext = context.applicationContext
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            appContext,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }
}
