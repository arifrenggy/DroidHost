package site.arifrenggy.droidhost

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.URL

/**
 * Stage 0 step 0.5: a tiny HTTP server running *inside* Ubuntu.
 *
 * Ubuntu Base ships Perl with IO::Socket::INET, so the proof server
 * needs no apt install and no extra download. It binds a high port on
 * all interfaces, which on a phone means localhost + the local Wi-Fi
 * network. Nothing here exposes it to the internet: no tunnel, no
 * port forwarding, no public address.
 *
 * Port conflicts are handled honestly: before starting, the service
 * probes candidate ports. A port already answering as DroidHost is
 * adopted (an earlier DroidHost process still owns it), a port used
 * by something else is skipped with a plain-language log line, and
 * the first free port is used. The chosen port is shown in the UI.
 */
object WebServer {
    const val PORT = 8080
    val CANDIDATE_PORTS = listOf(8080, 8081, 8082, 18080)

    /** Marker that identifies our own page, so adoption is not a guess. */
    const val IDENTITY_MARKER = "DroidHost is running"

    enum class PortState { FREE, DROIDHOST, OTHER }

    data class Probe(val port: Int, val state: PortState)

    private fun perlServer(port: Int): String = """
        use strict;
        use warnings;
        use IO::Socket::INET;
        my ${'$'}port = $port;
        my ${'$'}server = IO::Socket::INET->new(
            LocalAddr => '0.0.0.0',
            LocalPort => ${'$'}port,
            Proto     => 'tcp',
            Listen    => 16,
            ReuseAddr => 1,
        ) or die "cannot listen on ${'$'}port: ${'$'}!";
        print "DroidHost web server listening on port ${'$'}port\n";
        while (my ${'$'}client = ${'$'}server->accept()) {
            my ${'$'}request = <${'$'}client>;
            ${'$'}request = '' unless defined ${'$'}request;
            while (my ${'$'}line = <${'$'}client>) {
                last if ${'$'}line =~ /^\r?${'$'}/;
            }
            my ${'$'}os = 'Ubuntu';
            if (open(my ${'$'}fh, '<', '/etc/os-release')) {
                while (<${'$'}fh>) {
                    if (/^PRETTY_NAME="?(.*?)"?${'$'}/) { ${'$'}os = ${'$'}1; last; }
                }
                close(${'$'}fh);
            }
            my ${'$'}arch = `uname -m`;
            chomp ${'$'}arch;
            my ${'$'}now = scalar(localtime());
            my ${'$'}body = "<!doctype html><html><head><meta charset=\"utf-8\">"
                . "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                . "<title>DroidHost</title></head><body style=\"font-family:sans-serif;"
                . "margin:2rem;line-height:1.5\">"
                . "<h1>$IDENTITY_MARKER</h1>"
                . "<p>This page is served by Ubuntu inside PRoot on an Android phone.</p>"
                . "<ul><li>System: ${'$'}os</li><li>Architecture: ${'$'}arch</li>"
                . "<li>Server time: ${'$'}now</li><li>Port: ${'$'}port</li></ul>"
                . "<p>Stage 0 proof only. Local network only, not open to the internet.</p>"
                . "</body></html>";
            my ${'$'}length = length(${'$'}body);
            print ${'$'}client "HTTP/1.1 200 OK\r\n"
                . "Content-Type: text/html; charset=utf-8\r\n"
                . "Content-Length: ${'$'}length\r\n"
                . "Connection: close\r\n\r\n"
                . ${'$'}body;
            close(${'$'}client);
        }
    """.trimIndent()

    /** Write the server script into the guest and return the guest path. */
    fun prepareScript(context: Context, port: Int): String {
        val guestFile = File(RootfsManager.rootfsDir(context), "root/droidhost-web.pl")
        guestFile.parentFile?.mkdirs()
        guestFile.writeText(perlServer(port) + "\n")
        return "/root/droidhost-web.pl"
    }

    fun guestCommand(context: Context, port: Int): List<String> =
        listOf("/usr/bin/perl", prepareScript(context, port))

    /**
     * What is on [port] right now? Blocking network I/O; call from a
     * background thread. FREE means we could bind it ourselves,
     * DROIDHOST means it answers with our identity marker, OTHER
     * means something else owns it (HTTP or not).
     */
    fun probe(port: Int): Probe {
        if (answersAsDroidHost(port)) return Probe(port, PortState.DROIDHOST)
        val free = try {
            ServerSocket().use { socket ->
                socket.reuseAddress = true
                socket.bind(InetSocketAddress("0.0.0.0", port))
            }
            true
        } catch (_: Exception) {
            false
        }
        return Probe(port, if (free) PortState.FREE else PortState.OTHER)
    }

    /** True only if the port answers HTTP with the DroidHost marker. */
    fun answersAsDroidHost(port: Int): Boolean = try {
        val connection = URL("http://127.0.0.1:$port/")
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 1_200
        connection.readTimeout = 1_200
        connection.requestMethod = "GET"
        val code = connection.responseCode
        val body = if (code in 200..499) {
            connection.inputStream.bufferedReader().use { it.readText() }
        } else {
            ""
        }
        connection.disconnect()
        body.contains(IDENTITY_MARKER)
    } catch (_: Exception) {
        false
    }

    /** First candidate port already answering as DroidHost, if any. */
    fun findRunningPort(): Int? =
        CANDIDATE_PORTS.firstOrNull { answersAsDroidHost(it) }

    /**
     * PIDs of DroidHost-owned web processes (our Perl script under
     * PRoot). Same-UID processes are visible in /proc; other apps'
     * processes are not touched because their cmdline cannot contain
     * our guest script path.
     */
    fun ownedWebPids(): List<Int> {
        val proc = File("/proc")
        val ownPid = android.os.Process.myPid()
        return proc.listFiles()
            ?.filter { it.name.all(Char::isDigit) }
            ?.mapNotNull { dir ->
                val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
                if (pid == ownPid) return@mapNotNull null
                val cmdline = runCatching {
                    File(dir, "cmdline").readBytes()
                        .toString(Charsets.UTF_8)
                        .replace('\u0000', ' ')
                }.getOrDefault("")
                if (cmdline.contains("droidhost-web.pl")) pid else null
            }
            ?: emptyList()
    }

    /** Stop only DroidHost-owned web processes. Returns how many. */
    fun killOwnedWebProcesses(): Int {
        val pids = ownedWebPids()
        pids.forEach { pid ->
            runCatching { android.os.Process.killProcess(pid) }
        }
        return pids.size
    }

    /** LAN IPv4 addresses of this phone, for the dashboard. */
    fun lanAddresses(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .map { it.hostAddress ?: "" }
            .filter { it.isNotEmpty() }
            .distinct()
    } catch (_: Exception) {
        emptyList()
    }

    fun addressLines(port: Int): String {
        val lines = mutableListOf("http://127.0.0.1:$port/")
        lanAddresses().forEach { lines += "http://$it:$port/" }
        return lines.joinToString("\n")
    }
}
