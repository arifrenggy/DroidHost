package site.arifrenggy.droidhost

import android.content.Context

/**
 * Local metrics history per service, sampled while DroidHost runs.
 *
 * Honest limits: samples exist only for moments the app was alive
 * and the service was running. Gaps are real gaps — the graph shows
 * what was measured, nothing is interpolated or invented. CPU is
 * stored as cumulative CPU-seconds; the graph derives a rate
 * (percent of one core) from consecutive samples.
 */
object MetricsHistory {

    data class Sample(
        val atMillis: Long,
        val rssMb: Double,
        val cpuSeconds: Double,
        val volumeKb: Long,
    )

    private const val PREFS = "droidhost_metrics_history"
    const val MAX_SAMPLES = 240
    const val MIN_INTERVAL_MS = 20_000L

    fun record(
        context: Context,
        service: String,
        rssKb: Long,
        cpuSeconds: Double,
        volumeBytes: Long?,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val sample = Sample(
            nowMillis,
            rssKb / 1024.0,
            cpuSeconds,
            (volumeBytes ?: 0L) / 1024,
        )
        val updated = appendCapped(list(context, service), sample)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(key(service), encode(updated)).apply()
    }

    fun list(context: Context, service: String): List<Sample> =
        decode(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(key(service), "") ?: ""
        )

    fun clear(context: Context, service: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(key(service)).apply()
    }

    private fun key(service: String) = "hist_$service"

    /** Append unless too soon after the last sample; cap the tail. */
    fun appendCapped(
        existing: List<Sample>,
        sample: Sample,
        max: Int = MAX_SAMPLES,
        minIntervalMs: Long = MIN_INTERVAL_MS,
    ): List<Sample> {
        val last = existing.lastOrNull()
        if (last != null && sample.atMillis - last.atMillis < minIntervalMs) {
            return existing
        }
        // A restarted process resets cumulative CPU time; keep the
        // sample anyway, the rate derivation clamps negatives to 0.
        return (existing + sample).takeLast(max)
    }

    /**
     * CPU rate per interval, percent of one core. Size is
     * samples.size - 1; entry i covers samples[i]..samples[i+1].
     */
    fun cpuPercents(samples: List<Sample>): List<Double> =
        samples.zipWithNext { a, b ->
            val wallSeconds = (b.atMillis - a.atMillis) / 1000.0
            if (wallSeconds <= 0) {
                0.0
            } else {
                val cpuDelta = (b.cpuSeconds - a.cpuSeconds)
                    .coerceAtLeast(0.0)
                (cpuDelta / wallSeconds * 100.0).coerceAtMost(800.0)
            }
        }

    fun encode(samples: List<Sample>): String =
        samples.joinToString("\n") {
            "${it.atMillis},${it.rssMb},${it.cpuSeconds},${it.volumeKb}"
        }

    fun decode(raw: String): List<Sample> =
        raw.lineSequence().mapNotNull { line ->
            val parts = line.split(",")
            if (parts.size != 4) return@mapNotNull null
            val at = parts[0].toLongOrNull() ?: return@mapNotNull null
            val rss = parts[1].toDoubleOrNull() ?: return@mapNotNull null
            val cpu = parts[2].toDoubleOrNull() ?: return@mapNotNull null
            val vol = parts[3].toLongOrNull() ?: return@mapNotNull null
            Sample(at, rss, cpu, vol)
        }.toList()
}

/**
 * Environment-variable parsing, masking, and sealed keys.
 *
 * Sealed = write-only in the UI: the value is applied when the
 * service starts but is never displayed again and is stripped from
 * config export. It is stored on-device like other variables; it is
 * not HSM-backed, and the UI says so.
 */
object Variables {

    data class Var(val key: String, val value: String)

    private const val PREFS = "droidhost_sealed_vars"

    fun parse(env: String): List<Var> =
        env.lineSequence().mapNotNull { raw ->
            val line = raw.trim()
            if (line.isBlank() || line.startsWith("#")) {
                return@mapNotNull null
            }
            val eq = line.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            Var(line.substring(0, eq).trim(), line.substring(eq + 1))
        }.toList()

    fun serialize(vars: List<Var>): String =
        vars.filter { it.key.isNotBlank() }
            .joinToString("\n") { "${it.key}=${it.value}" }

    fun isValidKey(key: String): Boolean =
        key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))

    /** Masked display; length is hidden too (fixed-width dots). */
    fun mask(value: String): String =
        if (value.isEmpty()) "(empty)" else "••••••••"

    fun sealedKeys(context: Context, service: String): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet("sealed_$service", emptySet()) ?: emptySet()

    fun setSealed(
        context: Context,
        service: String,
        key: String,
        sealed: Boolean,
    ) {
        val updated = sealedKeys(context, service).toMutableSet()
        if (sealed) updated.add(key) else updated.remove(key)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet("sealed_$service", updated).apply()
    }

    /** Env text with sealed values removed, for config export. */
    fun stripSealed(env: String, sealed: Set<String>): String =
        serialize(parse(env).map {
            if (it.key in sealed) it.copy(value = "") else it
        })

    /** Reference strings the picker can insert, per database. */
    fun referencesFor(databaseName: String): List<Pair<String, String>> =
        listOf("DATABASE_URL", "HOST", "PORT", "USER", "NAME").map { field ->
            field to "\${{$databaseName.$field}}"
        }
}
