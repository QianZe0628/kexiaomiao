package cn.edu.haust.campusassistant.core.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import org.json.JSONObject

class SavedCredentials(val username: String, val password: String) {
    override fun toString(): String = "SavedCredentials(redacted)"
}

data class SavedCasToken(val username: String, val token: String, val savedAtMs: Long) {
    override fun toString(): String = "SavedCasToken(redacted)"
}

enum class CredentialState { ABSENT, AVAILABLE, UNREADABLE }

data class RedactedCredentialStatus(
    val state: CredentialState,
    val maskedUsername: String? = null,
)

data class LegacyCredentialsStatus(
    val school: RedactedCredentialStatus,
    val chaoxingV2: RedactedCredentialStatus,
    val chaoxingV1: RedactedCredentialStatus,
)

/** Blocking storage operations. Call from a worker thread. */
@Singleton
class CredentialsStore internal constructor(private val storage: CredentialStorage) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(AndroidCredentialStorage(context))

    @Synchronized
    fun readSchool(): SavedCredentials? = storage.read(CredentialSlot.SCHOOL)

    @Synchronized
    fun writeSchool(username: String, password: String) =
        write(CredentialSlot.SCHOOL, username, password)

    @Synchronized
    fun clearSchool() {
        storage.clear(CredentialSlot.SCHOOL)
        runCatching { storage.clear(CredentialSlot.CAS_ID_TOKEN) }
    }

    @Synchronized
    fun readCasIdToken(): SavedCasToken? {
        val saved = storage.read(CredentialSlot.CAS_ID_TOKEN) ?: return null
        val sep = saved.username.lastIndexOf('|')
        if (sep <= 0) return null
        val user = saved.username.substring(0, sep)
        val savedAtMs = saved.username.substring(sep + 1).toLongOrNull() ?: return null
        if (user.isEmpty() || saved.password.isEmpty()) return null
        return SavedCasToken(user, saved.password, savedAtMs)
    }

    @Synchronized
    fun writeCasIdToken(username: String, token: String, savedAtMs: Long = System.currentTimeMillis()) {
        require(username.isNotEmpty() && token.isNotEmpty()) { "Token is required" }
        storage.write(CredentialSlot.CAS_ID_TOKEN, SavedCredentials("$username|$savedAtMs", token))
    }

    @Synchronized
    fun clearCasIdToken() = storage.clear(CredentialSlot.CAS_ID_TOKEN)

    @Synchronized
    fun readChaoxing(): SavedCredentials? =
        storage.read(CredentialSlot.CHAOXING_V2) ?: storage.read(CredentialSlot.CHAOXING_V1)

    @Synchronized
    fun writeChaoxing(username: String, password: String) =
        write(CredentialSlot.CHAOXING_V2, username, password)

    @Synchronized
    fun clearChaoxing() {
        // Clear the fallback first so a retry or interrupted clear cannot revive it.
        storage.clear(CredentialSlot.CHAOXING_V1)
        storage.clear(CredentialSlot.CHAOXING_V2)
    }

    @Synchronized
    fun purgeRetiredChaoxingV1() = storage.clear(CredentialSlot.CHAOXING_V1)

    @Synchronized
    fun inspectLegacyStatus() = LegacyCredentialsStatus(
        school = inspect(CredentialSlot.SCHOOL),
        chaoxingV2 = inspect(CredentialSlot.CHAOXING_V2),
        chaoxingV1 = inspect(CredentialSlot.CHAOXING_V1),
    )

    private fun inspect(slot: CredentialSlot): RedactedCredentialStatus = try {
        val saved = storage.read(slot)
        if (saved == null) RedactedCredentialStatus(CredentialState.ABSENT)
        else RedactedCredentialStatus(CredentialState.AVAILABLE, maskUsername(saved.username))
    } catch (_: Exception) {
        RedactedCredentialStatus(CredentialState.UNREADABLE)
    }

    private fun write(slot: CredentialSlot, username: String, password: String) {
        require(username.isNotEmpty() && password.isNotEmpty()) { "Credentials are required" }
        storage.write(slot, SavedCredentials(username, password))
    }
}

internal enum class CredentialSlot(val preferences: String, val alias: String) {
    SCHOOL("haust_school_credentials", "haust.school-credentials.v1"),
    CAS_ID_TOKEN("haust_cas_id_token", "haust.cas-id-token.v1"),
    CHAOXING_V2("haust_chaoxing_credentials_v2", "haust.chaoxing-credentials.v2"),
    CHAOXING_V1("haust_chaoxing_credentials", "haust.chaoxing-credentials.v1"),
}

internal interface CredentialStorage {
    fun read(slot: CredentialSlot): SavedCredentials?
    fun write(slot: CredentialSlot, credentials: SavedCredentials)
    fun clear(slot: CredentialSlot)
}

internal fun maskUsername(username: String): String {
    if (username.codePointCount(0, username.length) < 4 || username.any { !it.isLetterOrDigit() }) {
        return "••••"
    }
    return "${username.first()}••••${username.last()}"
}

internal object CredentialCipher {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun encrypt(key: SecretKey, plaintext: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return cipher.doFinal(plaintext) to cipher.iv
    }

    fun decrypt(key: SecretKey, ciphertext: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }
}

private class AndroidCredentialStorage(private val context: Context) : CredentialStorage {
    private fun prefs(slot: CredentialSlot) =
        context.getSharedPreferences(slot.preferences, Context.MODE_PRIVATE)

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    override fun read(slot: CredentialSlot): SavedCredentials? {
        val prefs = prefs(slot)
        val ciphertext = prefs.getString(CIPHERTEXT, null) ?: return null
        return credentialOperation("read") {
            val key = keyStore().getKey(slot.alias, null) as? SecretKey
                ?: throw GeneralSecurityException()
            val iv = Base64.decode(prefs.getString(IV, ""), Base64.NO_WRAP)
            val data = CredentialCipher.decrypt(key, Base64.decode(ciphertext, Base64.NO_WRAP), iv)
            try {
                val payload = JSONObject(data.toString(Charsets.UTF_8))
                SavedCredentials(payload.getString("username"), payload.getString("password"))
            } finally {
                data.fill(0)
            }
        }
    }

    override fun write(slot: CredentialSlot, credentials: SavedCredentials) {
        credentialOperation("save") {
            val key = keyStore().getKey(slot.alias, null) as? SecretKey ?: generateKey(slot.alias)
            val data = JSONObject()
                .put("username", credentials.username)
                .put("password", credentials.password)
                .toString().toByteArray(Charsets.UTF_8)
            try {
                val (ciphertext, iv) = CredentialCipher.encrypt(key, data)
                check(prefs(slot).edit()
                    .putString(CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                    .putString(IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                    .commit())
            } finally {
                data.fill(0)
            }
        }
    }

    override fun clear(slot: CredentialSlot) {
        credentialOperation("clear") {
            check(prefs(slot).edit().clear().commit())
            keyStore().deleteEntry(slot.alias)
        }
    }

    private fun generateKey(alias: String): SecretKey =
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(KeyGenParameterSpec.Builder(
                alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }

    private inline fun <T> credentialOperation(operation: String, block: () -> T): T = try {
        block()
    } catch (_: Exception) {
        // Parser and provider exceptions can contain credential data.
        throw GeneralSecurityException("Could not $operation saved credentials")
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val CIPHERTEXT = "ciphertext"
        const val IV = "iv"
    }
}
