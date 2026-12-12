package info.rex.libre.vpn.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class StoredState(
    val profiles: List<Profile> = emptyList(),
    val userProfiles: List<Profile> = emptyList(),
    val userChoice: String? = null,
    val userDisconnected: Boolean = false,
)

/**
 * Keeps the last good profiles, encrypted with a Keystore key and excluded from backups.
 * Needed so that a broken update does not take a working tunnel away.
 */
internal class ProfileStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "profiles.bin")

    fun load(): StoredState {
        if (!file.exists()) return StoredState()
        return try {
            val data = file.readBytes()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, IV_LENGTH))
            val json = JSONObject(cipher.doFinal(data, IV_LENGTH, data.size - IV_LENGTH).decodeToString())
            val profiles = json.getJSONArray("profiles")
            val own = json.optJSONArray("userProfiles") ?: JSONArray()
            StoredState(
                profiles = (0 until profiles.length()).map { profiles.getJSONObject(it).toProfile() },
                userProfiles = (0 until own.length()).map { own.getJSONObject(it).toProfile() },
                userChoice = json.optString("userChoice").ifEmpty { null },
                userDisconnected = json.optBoolean("userDisconnected"),
            )
        } catch (e: Exception) {
            // The managed configuration is the source of truth, so starting over is safe.
            Log.w(TAG, "Could not read stored profiles: ${e.javaClass.simpleName}")
            StoredState()
        }
    }

    fun save(state: StoredState) {
        val json = JSONObject()
            .put("profiles", JSONArray(state.profiles.map { it.toJson() }))
            .put("userProfiles", JSONArray(state.userProfiles.map { it.toJson() }))
            .put("userChoice", state.userChoice ?: "")
            .put("userDisconnected", state.userDisconnected)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val temporary = File(file.path + ".tmp")
        temporary.writeBytes(cipher.iv + cipher.doFinal(json.toString().encodeToByteArray()))
        if (!temporary.renameTo(file)) Log.w(TAG, "Could not store profiles")
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    private fun Profile.toJson() = JSONObject()
        .put("name", name).put("protocol", protocol).put("config", config)
        .put("apps", JSONArray(apps)).put("routes", JSONArray(routes))

    private fun JSONObject.toProfile() = Profile(
        getString("name"), getString("protocol"), getString("config"),
        getJSONArray("apps").strings(), getJSONArray("routes").strings(),
    )

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }

    private companion object {
        const val TAG = "LibreVpn/Store"
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "libre_vpn_profiles"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
    }
}
