package app.ytmdesk.android.account

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.metrolist.innertubex.InnerTube
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SavedAccountSlot(
    val id: String,
    val name: String = "Google 账号",
    val handle: String = "",
    val avatar: String = "",
    val authUser: String = "0",
)

/** The session never leaves app-private storage; the encryption key stays in Android Keystore. */
class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("ytmdesk.session", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("ytmdesk.session", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun save(cookie: String, visitor: String, sync: String, user: String, name: String = "", handle: String = "", avatar: String = ""): String {
        val payload = JSONObject().put("cookie", cookie).put("visitor", visitor).put("sync", sync).put("user", user)
        putPrivate("session", payload)
        val rawKey = sync.takeIf(String::isNotBlank) ?: "$user:${cookie.take(48)}"
        val id = MessageDigest.getInstance("SHA-256").digest(rawKey.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        putPrivate("acct.$id", payload)
        val current = readAccountList().filterNot { it.id == id }.toMutableList()
        current.add(0, SavedAccountSlot(id = id, name = name.ifBlank { "Google 账号 #$user" }, handle = handle, avatar = avatar, authUser = user))
        writeAccountList(id, current)
        return id
    }
    fun listAccounts(): Pair<String?, List<SavedAccountSlot>> {
        val active = prefs.getString("active_account_id", null)
        val list = readAccountList()
        if (list.isEmpty() && hasPrivate("session")) {
            val legacy = getPrivate("session")
            if (legacy != null) {
                val id = "legacy"
                putPrivate("acct.$id", legacy)
                val migrated = listOf(SavedAccountSlot(id = id, name = "当前 Google 账号", authUser = legacy.optString("user", "0")))
                writeAccountList(id, migrated)
                return id to migrated
            }
        }
        return active to list
    }
    fun updateAccountProfile(id: String, name: String, handle: String, avatar: String) {
        val (active, list) = listAccounts()
        val updated = list.map {
            if (it.id == id) it.copy(
                name = name.ifBlank { it.name },
                handle = handle.ifBlank { it.handle },
                avatar = avatar.ifBlank { it.avatar },
            ) else it
        }
        writeAccountList(active, updated)
    }
    fun switchAccount(id: String, api: InnerTube): Boolean {
        val payload = getPrivate("acct.$id") ?: return false
        putPrivate("session", payload)
        val (_, list) = listAccounts()
        writeAccountList(id, list)
        return restore(api)
    }
    fun removeAccount(id: String) {
        prefs.edit().remove("acct.$id.iv").remove("acct.$id.data").apply()
        val (active, list) = listAccounts()
        val remaining = list.filterNot { it.id == id }
        val nextActive = if (active == id) remaining.firstOrNull()?.id else active
        if (nextActive != null) {
            getPrivate("acct.$nextActive")?.let { putPrivate("session", it) }
        } else {
            clear()
        }
        writeAccountList(nextActive, remaining)
    }
    private fun readAccountList(): List<SavedAccountSlot> = runCatching {
        val raw = prefs.getString("accounts_json", null) ?: return emptyList()
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            SavedAccountSlot(
                id = obj.optString("id"),
                name = obj.optString("name", "Google 账号"),
                handle = obj.optString("handle", ""),
                avatar = obj.optString("avatar", ""),
                authUser = obj.optString("authUser", "0"),
            ).takeIf { it.id.isNotBlank() }
        }
    }.getOrDefault(emptyList())
    private fun writeAccountList(activeId: String?, list: List<SavedAccountSlot>) {
        val arr = JSONArray()
        list.forEach { slot ->
            arr.put(JSONObject().put("id", slot.id).put("name", slot.name).put("handle", slot.handle)
                .put("avatar", slot.avatar).put("authUser", slot.authUser))
        }
        prefs.edit().putString("accounts_json", arr.toString()).putString("active_account_id", activeId).apply()
    }
    @Synchronized fun putPrivate(name: String, payload: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val encrypted = cipher.doFinal(payload.toString().toByteArray(Charsets.UTF_8))
        check(prefs.edit().putString("$name.iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("$name.data", Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit())
    }
    @Synchronized fun getPrivate(name: String): JSONObject? = runCatching {
        val data = prefs.getString("$name.data", null) ?: return null
        val iv = Base64.decode(prefs.getString("$name.iv", ""), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        JSONObject(String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8))
    }.getOrNull()
    fun hasPrivate(name: String): Boolean = prefs.contains("$name.data") && prefs.contains("$name.iv")
    fun restore(api: InnerTube): Boolean = runCatching {
        val json = getPrivate("session") ?: return false
        api.replaceSession(cookie = json.getString("cookie"), visitorData = json.optString("visitor").takeIf(String::isNotBlank),
            dataSyncId = json.optString("sync"), authUser = json.optString("user", "0"), useLoginForBrowse = true)
        true
    }.getOrDefault(false)
    fun clear() { prefs.edit().remove("session.iv").remove("session.data").apply() }
}
