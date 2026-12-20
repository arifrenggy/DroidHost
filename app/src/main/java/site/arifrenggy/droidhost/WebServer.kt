package site.arifrenggy.droidhost

import android.content.Context
import java.io.File
import java.net.Socket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket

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

    private fun perlServer(port: Int, docroot: String): String = """
        use strict;
        use warnings;
        use IO::Socket::INET;
        my ${'$'}port = $port;
        my ${'$'}docroot = '$docroot';
        my ${'$'}server = IO::Socket::INET->new(
            LocalAddr => '0.0.0.0',
            LocalPort => ${'$'}port,
            Proto     => 'tcp',
            Listen    => 16,
            ReuseAddr => 1,
        ) or die "cannot listen on ${'$'}port: ${'$'}!";
        print "DroidHost web server listening on port ${'$'}port\n";
        ${'$'}SIG{CHLD} = 'IGNORE';
        while (my ${'$'}client = ${'$'}server->accept()) {
            my ${'$'}pid = fork();
            if (defined ${'$'}pid && ${'$'}pid != 0) {
                close(${'$'}client);
                next;
            }
            close(${'$'}server);
            alarm(5);
            my ${'$'}request = <${'$'}client>;
            ${'$'}request = '' unless defined ${'$'}request;
            while (my ${'$'}line = <${'$'}client>) {
                last if ${'$'}line =~ /^\r?${'$'}/;
            }
            my (${'$'}method, ${'$'}path) = split(/\s+/, ${'$'}request);
            ${'$'}path = '/' unless defined ${'$'}path;
            ${'$'}path =~ s/\?.*//s;
            ${'$'}path =~ s/%([0-9a-fA-F]{2})/chr(hex(${'$'}1))/ge;
            if (${'$'}docroot ne '' && ${'$'}path ne '/__droidhost_health') {
                my ${'$'}rel = ${'$'}path;
                ${'$'}rel =~ s#^/+##;
                ${'$'}rel = 'index.html' if ${'$'}rel eq '';
                ${'$'}rel .= 'index.html' if ${'$'}rel =~ m#/$#;
                my ${'$'}safe = (${'$'}rel !~ m#(^|/)\.\.(/|${'$'})#);
                my ${'$'}file = "${'$'}docroot/${'$'}rel";
                ${'$'}file = "${'$'}file/index.html" if ${'$'}safe && -d ${'$'}file;
                if (${'$'}safe && -f ${'$'}file && open(my ${'$'}sf, '<', ${'$'}file)) {
                    binmode(${'$'}sf);
                    local $/;
                    my ${'$'}content = <${'$'}sf>;
                    close(${'$'}sf);
                    ${'$'}content = '' unless defined ${'$'}content;
                    my ${'$'}type = 'application/octet-stream';
                    ${'$'}type = 'text/html; charset=utf-8' if ${'$'}file =~ /\.html?${'$'}/i;
                    ${'$'}type = 'text/css' if ${'$'}file =~ /\.css${'$'}/i;
                    ${'$'}type = 'application/javascript' if ${'$'}file =~ /\.js${'$'}/i;
                    ${'$'}type = 'image/png' if ${'$'}file =~ /\.png${'$'}/i;
                    ${'$'}type = 'image/jpeg' if ${'$'}file =~ /\.jpe?g${'$'}/i;
                    ${'$'}type = 'image/svg+xml' if ${'$'}file =~ /\.svg${'$'}/i;
                    ${'$'}type = 'text/plain; charset=utf-8' if ${'$'}file =~ /\.txt${'$'}/i;
                    print ${'$'}client "HTTP/1.1 200 OK\r\n"
                        . "Content-Type: ${'$'}type\r\n"
                        . "Content-Length: " . length(${'$'}content) . "\r\n"
                        . "X-DroidHost: stage0\r\n"
                        . "Connection: close\r\n\r\n"
                        . ${'$'}content;
                    close(${'$'}client);
                    exit 0;
                }
                my ${'$'}nf = "<h1>404 Not Found</h1><p>No such file on this DroidHost site.</p>";
                print ${'$'}client "HTTP/1.1 404 Not Found\r\n"
                    . "Content-Type: text/html; charset=utf-8\r\n"
                    . "Content-Length: " . length(${'$'}nf) . "\r\n"
                    . "X-DroidHost: stage0\r\n"
                    . "Connection: close\r\n\r\n"
                    . ${'$'}nf;
                close(${'$'}client);
                exit 0;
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
                . "X-DroidHost: stage0\r\n"
                . "Connection: close\r\n\r\n"
                . ${'$'}body;
            close(${'$'}client);
            exit 0;
        }
    """.trimIndent()

    /** Write the server script into the guest and return the guest path. */
    fun prepareScript(context: Context, port: Int): String {
        val guestFile = File(RootfsManager.rootfsDir(context), "root/droidhost-web.pl")
        guestFile.parentFile?.mkdirs()
        val docroot = SiteManager.guestDocroot(SiteManager.selectedSite(context))
        guestFile.writeText(perlServer(port, docroot) + "\n")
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

    /**
     * True only if the port answers HTTP with the DroidHost marker.
     *
     * Deliberately a raw socket, not HttpURLConnection: with
     * targetSdk 35 Android blocks cleartext HTTP through the HTTP
     * stack (no usesCleartextTraffic), so the old probe always threw
     * and reported our own healthy server as "another app", causing
     * false deaths and needless auto-restarts. A plain socket to
     * 127.0.0.1 is not subject to the cleartext policy.
     */
    fun answersAsDroidHost(port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), 1_500)
            socket.soTimeout = 2_000
            val request = "GET /__droidhost_health HTTP/1.0\r\n" +
                "Host: 127.0.0.1\r\n" +
                "User-Agent: DroidHost-health-check\r\n" +
                "Connection: close\r\n\r\n"
            socket.getOutputStream().apply {
                write(request.toByteArray(Charsets.US_ASCII))
                flush()
            }
            val buffer = ByteArray(16_384)
            val out = java.io.ByteArrayOutputStream()
            val input = socket.getInputStream()
            while (out.size() < buffer.size) {
                val read = input.read(buffer)
                if (read <= 0) break
                out.write(buffer, 0, read)
                if (isDroidHostResponse(out.toString(Charsets.UTF_8.name()))) {
                    return true
                }
            }
            isDroidHostResponse(out.toString(Charsets.UTF_8.name()))
        }
    } catch (_: Exception) {
        false
    }

    /**
     * Parse a raw HTTP response: DroidHost only on a 200 status with
     * our identity marker in the body or the X-DroidHost header.
     * Tolerates LF-only line endings; a partial response without the
     * marker yet is simply false, so callers can keep reading.
     */
    internal fun isDroidHostResponse(response: String): Boolean {
        val statusLine = response.lineSequence().firstOrNull() ?: return false
        val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
        if (status != 200) return false
        val headerEnd = response.indexOf("\r\n\r\n").takeIf { it >= 0 }
            ?: response.indexOf("\n\n").takeIf { it >= 0 }
            ?: return false
        val headers = response.substring(0, headerEnd).lowercase()
        val body = response.substring(headerEnd)
        return headers.contains("x-droidhost:") || body.contains(IDENTITY_MARKER)
    }

    /** First candidate port already answering as DroidHost, if any. */
    fun findRunningPort(attempts: Int = 3): Int? {
        repeat(attempts) { attempt ->
            CANDIDATE_PORTS.firstOrNull { answersAsDroidHost(it) }
                ?.let { return it }
            if (attempt < attempts - 1) Thread.sleep(400)
        }
        return null
    }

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
