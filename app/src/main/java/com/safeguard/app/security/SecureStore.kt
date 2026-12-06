package com.safeguard.app.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Encrypted on-device storage for PIN hash, lock state and custom lists. */
object SecureStore {
    private const val TAG = "SG.SecureStore"
    lateinit var prefs: SharedPreferences
        private set

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = try {
            val key = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                ctx, "sg_secure", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            Log.e(TAG, "EncryptedSharedPreferences failed, using private prefs", e)
            ctx.getSharedPreferences("sg_secure_fallback", Context.MODE_PRIVATE)
        }
    }

    var userStopped: Boolean
        get() = prefs.getBoolean("user_stopped", false) && !StrictMode.isActive()
        set(v) = prefs.edit().putBoolean("user_stopped", v).apply()

    /** Manual confirmation of Always-on VPN for Android < 10, where it cannot be detected. */
    var alwaysOnConfirmed: Boolean
        get() = prefs.getBoolean("always_on_confirmed", false)
        set(v) = prefs.edit().putBoolean("always_on_confirmed", v).apply()

    var customDomains: Set<String>
        get() = prefs.getStringSet("custom_domains", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("custom_domains", v).apply()

    var customKeywords: Set<String>
        get() = prefs.getStringSet("custom_keywords", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("custom_keywords", v).apply()
}
