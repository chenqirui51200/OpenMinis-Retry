package com.openminis.app.backup

import com.openminis.app.R
import com.openminis.app.data.model.RequestRetryStore as Store
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Optional files, never new standard categories or a new minisbak version. */
enum class RetryExtra(val key: String, val title: Int) {
    WINDOW("retry_window", R.string.rx_window),
    RETRY("retry_rules", R.string.rx_retry),
    REFRESH("retry_refresh", R.string.rx_refresh);

    val path: String get() = "data/minis_retry/$key.json"
    fun member(encrypted: Boolean) = path + if (encrypted) ".enc" else ""
    companion object {
        const val LEGACY_SCOPE = "data/minis_retry/retry_mode.json"
        fun legacyPath(m: BackupManifest) = LEGACY_SCOPE + if (m.encryption == null) "" else ".enc"
        fun available(manifest: BackupManifest): Set<RetryExtra> = entries.filterTo(linkedSetOf()) {
            it.member(manifest.encryption != null) in manifest.integrity ||
                (it == RETRY && legacyPath(manifest) in manifest.integrity)
        }
    }
}

@Serializable
internal data class RetryPayload(
    val version: Int,
    val kind: String,
    val values: Map<String, String>,
    // null means a group explicitly inherits the global section.
    val groups: Map<String, Map<String, String>?> = emptyMap(),
    val grouped: Boolean? = null,
)

internal object RetryArchive {
    private const val MAX_BYTES = 2097152
    private val json = Json { ignoreUnknownKeys = false }
    private fun validId(id: String) = id.isNotBlank() && id.length <= 256 && id.none { it.isISOControl() }
    private fun fields(window: Boolean, data: Map<String,String>): Map<String,String> {
        require(data.size <= Store.retryKeys.size + 2 && data.values.all { it.length <= 640 })
        val keys = if (window) Store.windowKeys else Store.retryKeys
        val canonical = Store.encode(Store.decode(data)).filterKeys { it in keys }
        require(data == canonical)
        return data
    }
    fun validate(kind: RetryExtra, p: RetryPayload) {
        require(p.version == 1 && p.kind == kind.key && p.groups.size <= 4096)
        require(kind == RetryExtra.RETRY || p.grouped == null)
        val values = p.values
        // A .4 backup could contain just the scope, not any rules.
        if (kind == RetryExtra.RETRY && p.grouped != null && values.isEmpty() && p.groups.isEmpty()) return
        when (kind) {
            RetryExtra.REFRESH -> require(p.groups.isEmpty() && values.keys == setOf("enabled", "minutes") &&
                values.getValue("enabled").toBooleanStrictOrNull() != null &&
                values.getValue("minutes").toIntOrNull() in 1..10080)
            else -> {
                val window = kind == RetryExtra.WINDOW
                fields(window, values)
                for ((id, row) in p.groups) {
                    require(validId(id))
                    if (row != null) fields(window, row)
                }
            }
        }
    }
    fun payload(kind: RetryExtra, raw: Map<String,String>, ids: Set<String>, enabled: Boolean, minutes: Int): RetryPayload {
        val window = kind == RetryExtra.WINDOW
        val values = when (kind) {
            RetryExtra.REFRESH -> mapOf("enabled" to enabled.toString(), "minutes" to minutes.toString())
            else -> Store.section(Store.encode(Store.decode(raw)), null, window)
        }
        val rows = if (window || kind == RetryExtra.RETRY) ids.associateWith { id ->
            Store.section(raw, id, window).takeIf { it.isNotEmpty() }
        } else emptyMap()
        return RetryPayload(1, kind.key, values, rows, if (kind == RetryExtra.RETRY) raw[Store.MODE] == "true" else null).also { validate(kind, it) }
    }
    fun write(root: File, kind: RetryExtra, p: RetryPayload) {
        validate(kind, p)
        val content = json.encodeToString(RetryPayload.serializer(), p).toByteArray()
        require(content.size <= MAX_BYTES)
        val dest = File(root, kind.path)
        dest.parentFile?.mkdirs()
        dest.writeBytes(content)
    }
    fun read(root: File, kind: RetryExtra, manifest: BackupManifest? = null): RetryPayload {
        if (manifest != null) {
            require(kind in RetryExtra.available(manifest))
            if (kind == RetryExtra.RETRY && RetryExtra.legacyPath(manifest) in manifest.integrity) {
                val old = decode(File(root, RetryExtra.LEGACY_SCOPE))
                require(old.kind == "retry_mode" && old.version == 1 && old.groups.isEmpty() &&
                    old.grouped == null && old.values.keys == setOf("grouped"))
                val mode = old.values.getValue("grouped").toBooleanStrict()
                if (kind.member(manifest.encryption != null) !in manifest.integrity)
                    return RetryPayload(1, kind.key, emptyMap(), grouped = mode)
                val rules = read(root, kind)
                require(rules.grouped == null)
                return rules.copy(grouped = mode)
            }
        }
        return decode(File(root, kind.path)).also { validate(kind, it) }
    }
    private fun decode(file: File): RetryPayload {
        require(file.isFile && file.length() in 1L..MAX_BYTES.toLong())
        val p = json.decodeFromString(RetryPayload.serializer(), file.readText())
        return p
    }
    // Only exact IDs or the mapping actually returned by the provider merge.
    // Never guess from a display name. Unknown groups must not silently turn
    // into global settings or replace a different group's local preferences.
    fun merge(kind: RetryExtra, p: RetryPayload, ids: Set<String>, rewrites: Map<String,String>,
        raw: MutableMap<String,String>): Int {
        validate(kind,p)
        p.grouped?.let { raw[Store.MODE] = it.toString() }
        if (p.values.isEmpty()) return 0
        require(kind != RetryExtra.REFRESH)
        val window = kind == RetryExtra.WINDOW
        val mapped = p.groups.entries.groupBy { rewrites[it.key] ?: it.key }
        Store.replace(raw, null, window, p.values)
        var skipped = 0
        for ((id, list) in mapped) {
            if (id !in ids || list.size != 1) { skipped += list.size; continue }
            Store.replace(raw, id, window, list.single().value.orEmpty())
        }
        return skipped
    }
}
