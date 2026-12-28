package io.github.y0dev.socialfirewall.pin

import io.github.y0dev.socialfirewall.storage.PolicyStorageException
import io.github.y0dev.socialfirewall.storage.SealedFile
import java.io.File
import java.io.StringReader
import java.io.StringWriter
import java.security.SecureRandom
import java.util.Locale
import java.util.Properties
import javax.crypto.SecretKey

/**
 * The parent's PIN. Only a keyed hash is saved. With a key from the Android Keystore it can't be guessed off the device,
 * and on the device wrong attempts lock the PIN for a while, also after a restart.
 *
 * It doesn't protect against someone who can clear the app's data or change the clock.
 */
class ParentPin @JvmOverloads constructor(file: File, key: SecretKey, private val clock: () -> Long = System::currentTimeMillis) {
    enum class Status {
        NOT_SET,
        READY,

        /** The file was changed or can't be read. No PIN is accepted. */
        DAMAGED
    }

    private class State(val salt: String, val hash: String, val failures: Int, val lockedUntilMs: Long)

    private val file = SealedFile(file, key, "pin")

    @Synchronized
    fun getStatus(): Status = try {
        if (load() == null) Status.NOT_SET else Status.READY
    } catch (e: PolicyStorageException) {
        Status.DAMAGED
    }

    /**
     * Creates or replaces the PIN. The caller is responsible for asking for the old one.
     *
     * @throws PolicyStorageException if it can't be saved, or if the saved PIN is damaged
     */
    @Synchronized
    @Throws(PolicyStorageException::class)
    fun set(pin: String) {
        require(isValid(pin)) { "Not a PIN" }
        load() // a damaged PIN can't be replaced

        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(Locale.ROOT, it) }
        save(State(salt, hash(salt, pin), 0, 0))
    }

    /**
     * @return false if the PIN is wrong or locked, see [getLockedForMs]
     */
    @Synchronized
    @Throws(PolicyStorageException::class)
    fun check(pin: String): Boolean {
        val state = load() ?: return false

        if (remainingMs(state) > 0) {
            return false
        }

        val isCorrect = file.matches(hash(state.salt, pin), state.hash)

        if (!isCorrect) {
            val failures = state.failures + 1
            save(State(state.salt, state.hash, failures, clock() + lockDurationMs(failures)))
        } else if (state.failures > 0) {
            save(State(state.salt, state.hash, 0, 0))
        }

        return isCorrect
    }

    /**
     * @return 0 if the PIN can be entered now
     */
    @Synchronized
    @Throws(PolicyStorageException::class)
    fun getLockedForMs(): Long = load()?.let { remainingMs(it) } ?: 0

    private fun hash(salt: String, pin: String): String = file.hmac("pin-hash", "$salt\n$pin")

    /** Never more than the full time, in case the clock was moved back */
    private fun remainingMs(state: State): Long = (state.lockedUntilMs - clock()).coerceIn(0, lockDurationMs(state.failures))

    private fun lockDurationMs(failures: Int): Long =
        if (failures < FREE_ATTEMPTS) 0 else minOf(MIN_LOCK_MS shl minOf(failures - FREE_ATTEMPTS, 10), MAX_LOCK_MS)

    @Throws(PolicyStorageException::class)
    private fun load(): State? {
        if (!file.exists) {
            return null
        }

        return try {
            val data = Properties().apply { load(StringReader(file.read())) }
            fun value(name: String): String = requireNotNull(data.getProperty(name)) { "Missing $name" }
            State(value("salt"), value("hash"), value("failures").toInt(), value("lockedUntil").toLong())
        } catch (e: IllegalArgumentException) {
            throw PolicyStorageException("Malformed PIN file", e)
        }
    }

    @Throws(PolicyStorageException::class)
    private fun save(state: State) {
        val data = Properties()
        data["salt"] = state.salt
        data["hash"] = state.hash
        data["failures"] = state.failures.toString()
        data["lockedUntil"] = state.lockedUntilMs.toString()
        file.write(StringWriter().also { data.store(it, null) }.toString())
    }

    companion object {
        private const val FREE_ATTEMPTS = 5
        private const val MIN_LOCK_MS = 60_000L
        private const val MAX_LOCK_MS = 60 * 60_000L
        private val PIN_PATTERN = Regex("[0-9]{4,8}")

        @JvmStatic
        fun isValid(pin: String): Boolean = PIN_PATTERN.matches(pin)
    }
}
