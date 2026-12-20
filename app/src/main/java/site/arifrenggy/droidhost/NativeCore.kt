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

    private external fun nativeVersion(): String
    private external fun nativeHealthCheck(): String
}
