package site.arifrenggy.droidhost

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Stage 0 step 0.3: Ubuntu rootfs download, checksum, safe extraction.
 *
 * The download is always user-initiated (about 30 MB) and never starts
 * automatically when the app opens. The archive comes from Canonical's
 * official cdimage server and its SHA-256 is pinned below; extraction
 * only happens after the checksum matches, into a staging directory,
 * with path-traversal protection on every entry.
 */
object RootfsManager {
    const val UBUNTU_VERSION = "24.04.5"
    const val ARCHIVE_NAME = "ubuntu-base-24.04.5-base-arm64.tar.gz"
    const val DOWNLOAD_URL =
        "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/$ARCHIVE_NAME"
    const val EXPECTED_SHA256 =
        "a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2"
    const val DOWNLOAD_SIZE_BYTES = 29_936_675L
    const val DOWNLOAD_SIZE_LABEL = "about 30 MB"

    fun rootfsDir(context: Context): File = File(context.filesDir, "ubuntu-rootfs")
    private fun stagingDir(context: Context): File = File(context.filesDir, "ubuntu-rootfs.staging")
    private fun archiveFile(context: Context): File = File(context.cacheDir, ARCHIVE_NAME)
    private fun metadataFile(context: Context): File = File(context.filesDir, "ubuntu-rootfs.properties")

    fun isInstalled(context: Context): Boolean =
        File(rootfsDir(context), "etc/os-release").exists() ||
            File(rootfsDir(context), "usr/lib/os-release").exists()

    fun installedLabel(context: Context): String {
        if (!isInstalled(context)) return "Not installed"
        val meta = runCatching { metadataFile(context).readText() }.getOrDefault("")
        val version = meta.lineSequence()
            .firstOrNull { it.startsWith("version=") }
            ?.removePrefix("version=")
            ?: UBUNTU_VERSION
        return "Ubuntu $version ARM64 installed"
    }

    fun delete(context: Context): Boolean {
        val okRoot = rootfsDir(context).deleteRecursively()
        val okStaging = stagingDir(context).deleteRecursively()
        metadataFile(context).delete()
        archiveFile(context).delete()
        return okRoot && okStaging && !isInstalled(context)
    }

    sealed class Progress {
        data class Downloading(val done: Long, val total: Long) : Progress()
        data object Verifying : Progress()
        data class Extracting(val entries: Int) : Progress()
        data object Done : Progress()
        data class Failed(val message: String) : Progress()
    }

    /** Blocking; call from a background thread. */
    fun install(context: Context, onProgress: (Progress) -> Unit) {
        try {
            val archive = archiveFile(context)
            download(archive, onProgress)
            onProgress(Progress.Verifying)
            val actual = sha256(archive)
            if (!actual.equals(EXPECTED_SHA256, ignoreCase = true)) {
                archive.delete()
                onProgress(
                    Progress.Failed(
                        "Checksum mismatch, download deleted. Expected " +
                            "$EXPECTED_SHA256 but got $actual"
                    )
                )
                return
            }
            val staging = stagingDir(context)
            staging.deleteRecursively()
            staging.mkdirs()
            extractTarGz(archive, staging) { entries ->
                onProgress(Progress.Extracting(entries))
            }
            // Basic sanity: a real Ubuntu rootfs must contain these.
            val sanity = listOf("usr/bin/bash", "usr/bin/perl", "etc/os-release", "usr/lib/os-release")
            if (sanity.none { File(staging, it).exists() } ||
                !File(staging, "usr/bin/bash").exists()
            ) {
                staging.deleteRecursively()
                onProgress(Progress.Failed("Extracted rootfs looks incomplete; nothing was installed."))
                return
            }
            prepareRootfs(staging)
            rootfsDir(context).deleteRecursively()
            if (!staging.renameTo(rootfsDir(context))) {
                onProgress(Progress.Failed("Could not move the extracted rootfs into place."))
                return
            }
            metadataFile(context).writeText(
                "version=$UBUNTU_VERSION\n" +
                    "archive=$ARCHIVE_NAME\n" +
                    "sha256=$EXPECTED_SHA256\n" +
                    "source=$DOWNLOAD_URL\n" +
                    "installedAt=${System.currentTimeMillis()}\n"
            )
            archive.delete()
            onProgress(Progress.Done)
        } catch (error: Exception) {
            onProgress(
                Progress.Failed(
                    "Install failed: ${error.javaClass.simpleName}: ${error.message}"
                )
            )
        }
    }

    private fun download(target: File, onProgress: (Progress) -> Unit) {
        val connection = URL(DOWNLOAD_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "DroidHost-Stage0")
        val total = connection.contentLengthLong.takeIf { it > 0 } ?: DOWNLOAD_SIZE_BYTES
        connection.inputStream.use { input ->
            FileOutputStream(target).use { output ->
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    onProgress(Progress.Downloading(done, total))
                }
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Files Ubuntu needs before first boot inside PRoot. */
    private fun prepareRootfs(root: File) {
        File(root, "etc/resolv.conf").apply {
            parentFile?.mkdirs()
            if (exists() && !isDirectory) delete()
            writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        }
        File(root, "etc/hosts").apply {
            if (!exists()) writeText("127.0.0.1 localhost\n::1 localhost\n")
        }
        listOf("tmp", "root", "home", "var/tmp", "run").forEach {
            File(root, it).mkdirs()
        }
        File(root, "tmp").setWritable(true, false)
        File(root, "tmp").setExecutable(true, false)
    }

    // -- Minimal, safe tar.gz extraction ------------------------------
    // Handles ustar, GNU longname/longlink, and pax path headers.
    // Every entry is checked to stay inside the destination; symlink
    // parents are never followed while writing.

    private fun extractTarGz(archive: File, dest: File, onEntries: (Int) -> Unit) {
        val destCanonical = dest.canonicalFile
        var entries = 0
        var longName: String? = null
        var longLink: String? = null
        var paxPath: String? = null
        var paxLink: String? = null

        GZIPInputStream(BufferedInputStream(FileInputStream(archive))).use { input ->
            val header = ByteArray(512)
            while (true) {
                if (!readFully(input, header)) break
                if (header.all { it == 0.toByte() }) break
                val name = longName ?: paxPath ?: tarString(header, 0, 100)
                val prefix = tarString(header, 345, 155)
                val fullName = if (longName == null && paxPath == null && prefix.isNotEmpty()) {
                    "$prefix/$name"
                } else {
                    name
                }
                val size = tarOctal(header, 124, 12)
                val mode = tarOctal(header, 100, 8).toInt()
                val type = header[156].toInt().toChar()
                val linkName = longLink ?: paxLink ?: tarString(header, 157, 100)
                longName = null; longLink = null; paxPath = null; paxLink = null

                when (type) {
                    'L' -> longName = readEntryText(input, size)
                    'K' -> longLink = readEntryText(input, size)
                    'x', 'g' -> {
                        val text = readEntryText(input, size)
                        if (type == 'x') {
                            paxPath = paxValue(text, "path") ?: paxPath
                            paxLink = paxValue(text, "linkpath") ?: paxLink
                        }
                    }
                    else -> {
                        entries++
                        if (entries % 200 == 0) onEntries(entries)
                        extractEntry(
                            input, destCanonical, fullName, size, mode, type, linkName,
                        )
                    }
                }
            }
        }
        onEntries(entries)
    }

    private fun extractEntry(
        input: GZIPInputStream,
        destCanonical: File,
        entryName: String,
        size: Long,
        mode: Int,
        type: Char,
        linkName: String,
    ) {
        val clean = entryName.trimStart('/').trim()
        if (clean.isEmpty() || clean == ".") {
            skipFully(input, padded(size))
            return
        }
        val target = File(destCanonical, clean)
        val targetCanonical = target.canonicalFile
        require(
            targetCanonical.path == destCanonical.path ||
                targetCanonical.path.startsWith(destCanonical.path + File.separator)
        ) { "Archive entry escapes destination: $entryName" }

        when (type) {
            '5' -> { // directory
                ensureSafeParent(destCanonical, target)
                if (target.exists() && !target.isDirectory) target.delete()
                target.mkdirs()
                applyMode(target, mode, isDir = true)
                skipFully(input, padded(size))
            }
            '2' -> { // symlink: store as-is; never followed during extraction
                ensureSafeParent(destCanonical, target)
                target.parentFile?.mkdirs()
                if (target.exists() || isSymlink(target)) deletePath(target)
                runCatching {
                    java.nio.file.Files.createSymbolicLink(
                        target.toPath(),
                        java.nio.file.Paths.get(linkName),
                    )
                }
                skipFully(input, padded(size))
            }
            '1' -> { // hard link: copy the already-extracted target if safe
                ensureSafeParent(destCanonical, target)
                target.parentFile?.mkdirs()
                val source = File(destCanonical, linkName.trimStart('/')).canonicalFile
                if (source.path.startsWith(destCanonical.path + File.separator) && source.isFile) {
                    if (target.exists() || isSymlink(target)) deletePath(target)
                    source.copyTo(target, overwrite = true)
                    applyMode(target, mode, isDir = false)
                }
                skipFully(input, padded(size))
            }
            '0', '\u0000', '7' -> { // regular file
                ensureSafeParent(destCanonical, target)
                target.parentFile?.mkdirs()
                if (isSymlink(target)) target.delete()
                FileOutputStream(target).use { output ->
                    copyExactly(input, output, size)
                }
                skipFully(input, padded(size) - size)
                applyMode(target, mode, isDir = false)
            }
            else -> skipFully(input, padded(size)) // devices/fifos: skip in proot rootfs
        }
    }

    /** Refuse to write through a symlinked parent directory. */
    private fun ensureSafeParent(destCanonical: File, target: File) {
        var parent = target.parentFile
        while (parent != null && parent.path != destCanonical.path) {
            if (isSymlink(parent)) {
                // Replace symlinked dir with a real dir inside the rootfs.
                parent.delete()
                parent.mkdirs()
            }
            parent = parent.parentFile
        }
    }

    private fun isSymlink(file: File): Boolean =
        runCatching { java.nio.file.Files.isSymbolicLink(file.toPath()) }
            .getOrDefault(false)

    private fun deletePath(file: File) {
        if (file.isDirectory && !isSymlink(file)) file.deleteRecursively() else file.delete()
    }

    private fun applyMode(file: File, mode: Int, isDir: Boolean) {
        file.setReadable(true, false)
        file.setWritable(mode and 0b010000000 != 0 || isDir, false)
        file.setExecutable(mode and 0b001001001 != 0 || isDir, false)
    }

    private fun padded(size: Long): Long = ((size + 511) / 512) * 512

    private fun readFully(input: GZIPInputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) return offset > 0
            offset += read
        }
        return true
    }

    private fun copyExactly(input: GZIPInputStream, output: FileOutputStream, size: Long) {
        var remaining = size
        val buffer = ByteArray(64 * 1024)
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) break
            output.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun skipFully(input: GZIPInputStream, size: Long) {
        var remaining = size
        val buffer = ByteArray(64 * 1024)
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) break
            remaining -= read
        }
    }

    private fun readEntryText(input: GZIPInputStream, size: Long): String {
        val bytes = ByteArray(size.toInt())
        var offset = 0
        while (offset < bytes.size) {
            val read = input.read(bytes, offset, bytes.size - offset)
            if (read < 0) break
            offset += read
        }
        skipFully(input, padded(size) - size)
        return String(bytes, 0, offset, Charsets.UTF_8).trimEnd('\u0000', '\n')
    }

    private fun paxValue(text: String, key: String): String? {
        // pax records: "<len> <key>=<value>\n"
        for (record in text.split('\n')) {
            val eq = record.indexOf('=')
            if (eq > 0) {
                val k = record.substring(record.indexOf(' ') + 1, eq)
                if (k == key) return record.substring(eq + 1)
            }
        }
        return null
    }

    private fun tarString(header: ByteArray, offset: Int, length: Int): String {
        val end = (offset until offset + length)
            .firstOrNull { header[it] == 0.toByte() } ?: (offset + length)
        return String(header, offset, end - offset, Charsets.UTF_8)
    }

    private fun tarOctal(header: ByteArray, offset: Int, length: Int): Long {
        val text = tarString(header, offset, length).trim().trim('\u0000', ' ')
        if (text.isEmpty()) return 0
        // GNU base-256 encoding for large values.
        if (header[offset].toInt() and 0x80 != 0) {
            var value = (header[offset].toInt() and 0x7F).toLong()
            for (i in offset + 1 until offset + length) {
                value = (value shl 8) or (header[i].toInt() and 0xFF).toLong()
            }
            return value
        }
        return text.toLongOrNull(8) ?: 0
    }
}
