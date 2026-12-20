package site.arifrenggy.droidhost

import android.content.Context
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Local backup/restore of websites, app folders, and DB exports. */
object BackupManager {

    private val BACKUP_GUEST_DIRS = listOf("var/www", "root/apps", "root/backups", "root/databases")

    fun createBackup(context: Context, zipFile: File): Int {
        val root = RootfsManager.rootfsDir(context)
        var count = 0
        ZipOutputStream(zipFile.outputStream().buffered()).use { zip ->
            BACKUP_GUEST_DIRS.forEach { guestDir ->
                val dir = File(root, guestDir)
                if (!dir.isDirectory) return@forEach
                dir.walkTopDown().filter { it.isFile }.forEach { file ->
                    val entryName = file.relativeTo(root).path
                    zip.putNextEntry(ZipEntry(entryName))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    count++
                }
            }
        }
        return count
    }

    fun restoreBackup(context: Context, zipFile: File): Int {
        val root = RootfsManager.rootfsDir(context).canonicalFile
        var count = 0
        ZipInputStream(zipFile.inputStream().buffered()).use { input ->
            var entry = input.nextEntry
            while (entry != null) {
                val allowed = BACKUP_GUEST_DIRS.any { dir ->
                    entry.name == dir || entry.name.startsWith("$dir/")
                }
                val target = File(root, entry.name).canonicalFile
                if (allowed &&
                    target.path.startsWith(root.path + File.separator)
                ) {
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
}
