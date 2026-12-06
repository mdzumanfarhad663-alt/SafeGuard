package com.safeguard.app.security

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

object PinManager {
    private const val MAX_ATTEMPTS = 5
    private const val LOCKOUT_MS = 30 * 60 * 1000L
    const val UNLOCK_MS = 5 * 60 * 1000L

    sealed class Result {
        object Ok : Result()
        data class Wrong(val attemptsLeft: Int) : Result()
        data class Locked(val untilMs: Long) : Result()
    }

    private val p get() = SecureStore.prefs

    fun hasPin(): Boolean = p.contains("pin_hash")

    fun isValidFormat(pin: String) = pin.length == 6 && pin.all { it.isDigit() }

    fun setPin(pin: String) {
        require(isValidFormat(pin))
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        p.edit()
            .putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("pin_hash", hash(pin, salt))
            .putInt("pin_fails", 0)
            .putLong("pin_lock_until", 0)
            .apply()
    }

    fun lockedUntil(): Long {
        val until = p.getLong("pin_lock_until", 0)
        return if (until > System.currentTimeMillis()) until else 0
    }

    fun verify(pin: String): Result {
        val locked = lockedUntil()
        if (locked > 0) return Result.Locked(locked)
        val salt = Base64.decode(p.getString("pin_salt", "") ?: "", Base64.NO_WRAP)
        val ok = MessageDigest.isEqual(
            hash(pin, salt).toByteArray(), (p.getString("pin_hash", "") ?: "").toByteArray()
        )
        if (ok) {
            p.edit().putInt("pin_fails", 0).apply()
            return Result.Ok
        }
        val fails = p.getInt("pin_fails", 0) + 1
        return if (fails >= MAX_ATTEMPTS) {
            val until = System.currentTimeMillis() + LOCKOUT_MS
            p.edit().putInt("pin_fails", 0).putLong("pin_lock_until", until).apply()
            Result.Locked(until)
        } else {
            p.edit().putInt("pin_fails", fails).apply()
            Result.Wrong(MAX_ATTEMPTS - fails)
        }
    }

    /** Temporary unlock: protection layer lets the user reach App info / uninstall / VPN settings. */
    fun unlockFor(ms: Long) {
        if (StrictMode.isActive()) return
        val until = maxOf(unlockedUntil(), System.currentTimeMillis() + ms)
        p.edit().putLong("unlock_until", until).apply()
    }

    /** Lets the user reach VPN settings for 2 minutes to set Always-on during setup. */
    fun grantVpnSetup() {
        if (StrictMode.isActive()) return
        p.edit().putLong("vpn_setup_until", System.currentTimeMillis() + 2 * 60_000L).apply()
    }

    fun vpnSetupActive(): Boolean =
        !StrictMode.isActive() && p.getLong("vpn_setup_until", 0) > System.currentTimeMillis()

    fun lockNow() = p.edit().putLong("unlock_until", 0).apply()

    fun unlockedUntil(): Long = p.getLong("unlock_until", 0)

    fun isUnlocked(): Boolean = !StrictMode.isActive() && unlockedUntil() > System.currentTimeMillis()

    private fun hash(pin: String, salt: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        val out = md.digest(pin.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }
}
