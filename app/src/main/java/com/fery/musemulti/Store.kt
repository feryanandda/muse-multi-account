package com.fery.musemulti

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Semua data aplikasi disimpan sebagai file JSON kecil yang dibaca ulang setiap kali dipakai.
 * Alasannya: tiap akun jalan di proses sendiri, jadi cache SharedPreferences bisa basi.
 */
internal object JsonFile {
    fun read(file: File): JSONObject =
        try { JSONObject(file.readText()) } catch (_: Exception) { JSONObject() }

    fun write(file: File, obj: JSONObject) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(obj.toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}

object AccountStore {
    data class Account(val slot: Int, val name: String)

    private fun file(ctx: Context) = File(ctx.filesDir, "accounts.json")

    fun list(ctx: Context): List<Account> {
        val arr = JsonFile.read(file(ctx)).optJSONArray("accounts") ?: return emptyList()
        val out = ArrayList<Account>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val slot = o.optInt("slot", -1)
            if (slot in 0 until AccountRegistry.MAX) out.add(Account(slot, o.optString("name")))
        }
        return out
    }

    fun nameOf(ctx: Context, slot: Int): String? = list(ctx).firstOrNull { it.slot == slot }?.name

    /** Pakai slot kosong pertama. Null kalau semua slot sudah terisi. */
    @Synchronized
    fun add(ctx: Context, name: String): Account? {
        val cur = list(ctx)
        val free = (0 until AccountRegistry.MAX).firstOrNull { s -> cur.none { it.slot == s } } ?: return null
        val acc = Account(free, name.trim().ifBlank { "Akun ${free + 1}" })
        save(ctx, cur + acc)
        return acc
    }

    @Synchronized
    fun rename(ctx: Context, slot: Int, name: String) {
        save(ctx, list(ctx).map { if (it.slot == slot) it.copy(name = name) else it })
    }

    @Synchronized
    fun remove(ctx: Context, slot: Int) {
        save(ctx, list(ctx).filter { it.slot != slot })
    }

    private fun save(ctx: Context, list: List<Account>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("slot", it.slot).put("name", it.name)) }
        JsonFile.write(file(ctx), JSONObject().put("accounts", arr))
    }
}

object Settings {
    const val K_ENTER = "enterNewline"
    const val K_NOTIFY = "notify"

    private fun file(ctx: Context) = File(ctx.filesDir, "settings.json")

    fun enterNewline(ctx: Context): Boolean = JsonFile.read(file(ctx)).optBoolean(K_ENTER, true)
    fun notifyOnReply(ctx: Context): Boolean = JsonFile.read(file(ctx)).optBoolean(K_NOTIFY, true)

    @Synchronized
    fun set(ctx: Context, key: String, value: Boolean) {
        val o = JsonFile.read(file(ctx))
        o.put(key, value)
        JsonFile.write(file(ctx), o)
    }
}

/**
 * Menghapus data WebView sebuah akun.
 * - Proses akun masih hidup: MuseActivity menerima broadcast, membersihkan cookie, lalu mematikan dirinya.
 * - Proses akun sudah mati: bendera "wipe_accN" dibaca MuseApplication saat proses itu dibuat lagi,
 *   dan folder datanya dihapus sebelum WebView pertama dibuat.
 */
object Wipe {
    private fun flag(ctx: Context, suffix: String) = File(ctx.filesDir, "wipe_$suffix")

    fun request(ctx: Context, slot: Int) {
        try { flag(ctx, "acc$slot").writeText("1") } catch (_: Exception) {}
    }

    fun runPending(ctx: Context, suffix: String) {
        val f = flag(ctx, suffix)
        if (!f.exists()) return
        listOf(ctx.dataDir, ctx.cacheDir).forEach { base ->
            base.listFiles()?.forEach { child ->
                if (child.name.contains("webview", ignoreCase = true) && child.name.endsWith(suffix)) {
                    child.deleteRecursively()
                }
            }
        }
        f.delete()
    }
}
