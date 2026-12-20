package site.arifrenggy.droidhost

import android.content.Context
import java.io.File
import java.util.zip.ZipInputStream

/** Browses files inside the Ubuntu rootfs, path-traversal safe. */
object FileManager {

    fun root(context: Context): File = RootfsManager.rootfsDir(context)

    /** Resolve a guest path like /var/www inside the rootfs, or null. */
    fun resolve(context: Context, guestPath: String): File? {
        val root = root(context).canonicalFile
        val target = File(root, guestPath.trimStart('/')).canonicalFile
        return if (target.path == root.path ||
            target.path.startsWith(root.path + File.separator)
        ) {
            target
        } else {
            null
        }
    }

    fun guestPathOf(context: Context, file: File): String {
        val root = root(context).canonicalFile
        val rel = file.canonicalFile.path.removePrefix(root.path)
        return if (rel.isEmpty()) "/" else rel
    }

    fun isSystemPath(guestPath: String): Boolean =
        listOf("/usr", "/bin", "/sbin", "/lib", "/etc", "/proc", "/sys", "/dev")
            .any { guestPath == it || guestPath.startsWith("$it/") }

    fun extractZip(zip: File, intoDir: File): Int {
        var count = 0
        val base = intoDir.canonicalFile
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            var entry = input.nextEntry
            while (entry != null) {
                val target = File(base, entry.name).canonicalFile
                if (target.path.startsWith(base.path + File.separator)) {
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { input.copyTo(it) }
                        count++
                    }
                }
                entry = input.nextEntry
            }
        }
        return count
    }

    fun humanSize(bytes: Long): String = when {
        bytes < 1_024 -> "$bytes B"
        bytes < 1_024 * 1_024 -> "${bytes / 1_024} KB"
        else -> "%.1f MB".format(bytes / 1_048_576.0)
    }
}
