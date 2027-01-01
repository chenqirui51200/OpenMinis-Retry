package com.openminis.app.data.model

import android.content.Context

/** One snapshot per model turn. No credentials or error text are saved. */
internal object RequestRetryStore {
    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences("agent_request_retry_v1", Context.MODE_PRIVATE)

    const val MAX_KEEP = 500
    fun customTurns(raw: String?): Int? = raw?.takeIf { s -> s.length in 1..3 && s.all { it in '0'..'9' } }
        ?.toIntOrNull()?.takeIf { it in 1..MAX_KEEP }
    private fun parseKeep(raw: Any?) = customTurns(raw as? String) ?: 0
    internal const val MODE = "perGroup"
    internal val windowKeys = setOf("historyKeep", "customKeep", "summaryOutside")
    internal val retryKeys = setOf("enabled", "respect", "end") + RetryKind.entries.map { it.name }
    internal fun prefix(id: String?) = if (id == null) "" else "g${id.length}:$id:"
    internal fun section(raw: Map<String, *>, id: String?, window: Boolean): Map<String, String> {
        val pre = prefix(id)
        return buildMap {
            for (key in if (window) windowKeys else retryKeys) {
                (raw[pre + key] as? String)?.let { put(key, it) }
            }
        }
    }
    internal fun resolve(raw: Map<String, *>, group: String?): RequestRetryPolicy {
        if (group == null || raw[MODE] != "true") return decode(raw)
        fun effective(window: Boolean) = section(raw, group, window).ifEmpty { section(raw, null, window) }
        return decode(effective(false) + effective(true))
    }
    fun historyKeep(context: Context, group: String? = null): Int {
        val p = prefs(context)
        if (group != null && p.getString(MODE, null) == "true") {
            p.getString(prefix(group) + "historyKeep", null)?.let { return parseKeep(it) }
        }
        return parseKeep(p.getString("historyKeep", null))
    }
    fun snapshot(context: Context): Map<String, String> = prefs(context).all.mapNotNull { (k,v) ->
        (v as? String)?.let { k to it }
    }.toMap()
    fun load(context: Context, group: String? = null) = resolve(prefs(context).all, group)
    fun grouped(context: Context) = prefs(context).getString(MODE, null) == "true"
    @Synchronized fun setGrouped(context: Context, on: Boolean) = prefs(context).edit().putString(MODE, on.toString()).apply()
    fun overrides(context: Context, id: String, window: Boolean) =
        prefs(context).contains(prefix(id) + if (window) "historyKeep" else "enabled")

    // Replace only one section, including removal of obsolete rule keys. Global
    // v1 keys keep their original names, so upgrades need no migration.
    internal fun replace(raw: MutableMap<String, String>, id: String?, window: Boolean, data: Map<String, String>) {
        val pre = prefix(id)
        for (key in if (window) windowKeys else retryKeys) {
            val v = data[key]
            if (v == null) raw.remove(pre + key) else raw[pre + key] = v
        }
    }
    @Synchronized fun update(context: Context, durable: Boolean = false,
        change: (MutableMap<String,String>) -> Unit) {
        val before = snapshot(context)
        val after = before.toMutableMap().also(change)
        val edit = prefs(context).edit()
        for (k in before.keys - after.keys) edit.remove(k)
        for ((k,v) in after) if (before[k] != v) edit.putString(k, v)
        if (durable) check(edit.commit()) else edit.apply()
    }
    fun inherit(context: Context, id: String, window: Boolean) = update(context) {
        replace(it, id, window, emptyMap())
    }
    fun save(context: Context, policy: RequestRetryPolicy, group: String? = null, window: Boolean? = null) = update(context) {
        val data = encode(policy)
        if (window != true) replace(it, group, false, data)
        if (window != false) replace(it, group, true, data)
    }

    internal fun encode(policy: RequestRetryPolicy) = buildMap {
        put("enabled", policy.enabled.toString())
        put("respect", policy.respectServer.toString())
        put("end", policy.end.name)
        put("historyKeep", policy.historyKeep.toString())
        if (policy.summaryOutside) put("summaryOutside", "true")
        policy.customKeep?.let { put("customKeep", it.toString()) }
        policy.rules.forEach { (kind, rule) -> put(kind.name, rule.encode()) }
    }

    internal fun decode(values: Map<String, *>) = RequestRetryPolicy(
        enabled = values["enabled"] != "false",
        respectServer = values["respect"] != "false",
        end = RetryEnd.entries.firstOrNull { it.name == values["end"] } ?: RetryEnd.DEFAULT,
        historyKeep = parseKeep(values["historyKeep"]),
        summaryOutside = values["summaryOutside"] == "true",
        customKeep = customTurns(values["customKeep"] as? String),
        rules = buildMap {
            for (kind in RetryKind.entries) {
                val raw = values[kind.name] as? String ?: continue
                RetryRule.decode(raw)?.let { put(kind, it) }
            }
        },
    )
}
