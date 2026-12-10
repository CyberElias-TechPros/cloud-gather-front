package com.cloudgather.app.transfer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import com.cloudgather.app.data.text
import java.io.File
import java.util.UUID

/**
 * Durable, account-scoped record of transfer intentions.
 *
 * WorkManager's own input data is limited in size and is not meant to hold
 * transient link grants, so CloudGather keeps a small JSON index in
 * app-private storage. It is cleared on sign-out and never included in backup.
 */
class TransferStore(context: Context) {
    private val root = File(context.filesDir, "transfer-index").apply { mkdirs() }
    private val file = File(root, "transfers.json")
    private val lock = Any()

    data class Entry(
        val id: String,
        val owner: String,
        val kind: String,
        val name: String,
        val uri: String,
        val path: String?,
        val parent: String?,
        val replace: String?,
        val createdAt: Long,
        val note: String = "",
    ) {
        fun toJson() = JSONObject().apply {
            put("id", id); put("owner", owner); put("kind", kind); put("name", name)
            put("uri", uri); put("path", path); put("parent", parent); put("replace", replace)
            put("created_at", createdAt); put("note", note)
        }

        companion object {
            fun from(o: JSONObject) = Entry(
                o.text("id"), o.text("owner"), o.text("kind"), o.text("name"), o.text("uri"),
                o.optString("path").takeIf { it.isNotBlank() && it != "null" },
                o.optString("parent").takeIf { it.isNotBlank() && it != "null" },
                o.optString("replace").takeIf { it.isNotBlank() && it != "null" },
                o.optLong("created_at"), o.optString("note"),
            )
        }
    }

    private fun read(): MutableList<Entry> {
        if (!file.exists()) return mutableListOf()
        return runCatching {
            val array = JSONArray(file.readText())
            (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(Entry::from) }.toMutableList()
        }.getOrDefault(mutableListOf())
    }

    private fun write(entries: List<Entry>) {
        val array = JSONArray()
        entries.forEach { array.put(it.toJson()) }
        val temp = File(root, "transfers.json.tmp")
        temp.writeText(array.toString())
        check(temp.renameTo(file)) { "Could not persist transfer index" }
    }

    fun all(owner: String): List<Entry> = synchronized(lock) { read().filter { it.owner == owner }.sortedByDescending { it.createdAt } }

    fun add(entry: Entry) = synchronized(lock) { write(read().filter { it.id != entry.id } + entry) }

    fun remove(id: String) = synchronized(lock) { write(read().filter { it.id != id }) }

    fun prune(maxAgeMs: Long = 14L * 24 * 3600 * 1000) = synchronized(lock) {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        write(read().filter { it.createdAt > cutoff })
    }

    fun clear() = synchronized(lock) {
        file.delete()
        root.deleteRecursively()
    }

    fun newId(): String = UUID.randomUUID().toString()

    companion object {
        /** Fingerprint used to find a resumable checkpoint for the same file. */
        fun fingerprint(name: String, size: Long, uri: String): String =
            "$name|$size|${uri.hashCode()}".take(200)
    }
}
