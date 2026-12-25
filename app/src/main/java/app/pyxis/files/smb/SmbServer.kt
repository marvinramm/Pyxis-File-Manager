package app.pyxis.files.smb

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A saved SMB server. */
data class SmbServer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String,
    val port: Int = 445,
    /** Optional fixed share; if blank, Pyxis lists all shares of the server. */
    val share: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val guest: Boolean = false,
    /** Require SMB 3 encryption (slower, for untrusted networks). */
    val encrypt: Boolean = false,
    /** MAC address for Wake on LAN, empty if not used. */
    val mac: String = "",
) {
    val displayName: String get() = name.ifBlank { host }
    val rootPath: String get() = if (share.isBlank()) "/" else "/" + share.trim('/')
}

/**
 * Persists servers as JSON in the app's private storage. Passwords are encrypted with an AES key
 * that lives in the Android Keystore and never leaves the device.
 */
class ServerStore(context: Context) {
    private val file = File(context.filesDir, "servers.json")
    private val _servers = MutableStateFlow(load())
    val servers: StateFlow<List<SmbServer>> = _servers.asStateFlow()

    fun get(id: String): SmbServer? = _servers.value.firstOrNull { it.id == id }

    @Synchronized
    fun save(server: SmbServer) {
        val list = _servers.value.toMutableList()
        val idx = list.indexOfFirst { it.id == server.id }
        if (idx >= 0) list[idx] = server else list += server
        persist(list)
    }

    @Synchronized
    fun delete(id: String) = persist(_servers.value.filterNot { it.id == id })

    private fun persist(list: List<SmbServer>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id); put("name", s.name); put("host", s.host); put("port", s.port)
                put("share", s.share); put("username", s.username); put("domain", s.domain)
                put("guest", s.guest); put("encrypt", s.encrypt); put("mac", s.mac)
                put("password", if (s.password.isEmpty()) "" else SecretBox.encrypt(s.password))
            })
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
        _servers.value = list
    }

    private fun load(): List<SmbServer> = try {
        if (!file.exists()) emptyList() else {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SmbServer(
                    id = o.getString("id"), name = o.optString("name"), host = o.getString("host"),
                    port = o.optInt("port", 445), share = o.optString("share"), username = o.optString("username"),
                    domain = o.optString("domain"), guest = o.optBoolean("guest"), encrypt = o.optBoolean("encrypt"), mac = o.optString("mac"),
                    password = o.optString("password").let { if (it.isEmpty()) "" else SecretBox.decrypt(it) ?: "" },
                )
            }
        }
    } catch (e: Exception) {
        emptyList()
    }
}

/** AES-GCM with a non-exportable key from the Android Keystore. */
object SecretBox {
    private const val ALIAS = "pyxis_secret_box"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String? = try {
        val data = Base64.decode(encoded, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        String(c.doFinal(data, 12, data.size - 12))
    } catch (e: Exception) {
        null
    }
}
