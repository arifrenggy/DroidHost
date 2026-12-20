package site.arifrenggy.droidhost

/**
 * Small JNI boundary to the Rust server core.
 *
 * Kotlin owns Android UI, permissions, notifications, and lifecycle.
 * Rust owns supervisor, rootfs, process, and log logic as it grows.
 * Keep this boundary narrow and explicit.
 */
object NativeCore {
    private val loaded: Boolean = runCatching {
        System.loadLibrary("droidhost_core")
        true
    }.getOrDefault(false)

    fun isLoaded(): Boolean = loaded

    fun version(): String =
        if (loaded) runCatching { nativeVersion() }.getOrElse { "Rust core error: ${it.message}" }
        else "Rust core library not loaded"

    fun healthCheck(): String =
        if (loaded) runCatching { nativeHealthCheck() }.getOrElse { "Rust core error: ${it.message}" }
        else "Rust core library not loaded"

    /**
     * Seconds to wait before automatic restart attempt [attempt]
     * (1-based), or null when the Rust policy budget is exhausted.
     * Falls back to the same bounded schedule if the core is absent.
     */
    fun restartDelaySeconds(attempt: Int): Long? {
        if (loaded) {
            val delay = runCatching { nativeRestartDelaySeconds(attempt) }
                .getOrDefault(-1L)
            return if (delay >= 0) delay else null
        }
        return listOf(10L, 30L, 60L, 120L, 300L).getOrNull(attempt - 1)
    }

    private external fun nativeVersion(): String
    private external fun nativeRestartDelaySeconds(attempt: Int): Long
    private external fun nativeHealthCheck(): String
}
