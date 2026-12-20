package site.arifrenggy.droidhost

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

/**
 * Stage 0 step 0.5: a tiny HTTP server running *inside* Ubuntu.
 *
 * Ubuntu Base ships Perl with IO::Socket::INET, so the proof server
 * needs no apt install and no extra download. It binds port 8080 on
 * all interfaces, which on a phone means localhost + the local Wi-Fi
 * network. Nothing here exposes it to the internet: no tunnel, no
 * port forwarding, no public address.
 */
object WebServer {
    const val PORT = 8080

    private val PERL_SERVER = """
        use strict;
        use warnings;
        use IO::Socket::INET;
        my ${'$'}port = $PORT;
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
                . "<h1>DroidHost is running</h1>"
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
    fun prepareScript(context: Context): String {
        val guestFile = File(RootfsManager.rootfsDir(context), "root/droidhost-web.pl")
        guestFile.parentFile?.mkdirs()
        guestFile.writeText(PERL_SERVER + "\n")
        return "/root/droidhost-web.pl"
    }

    fun guestCommand(context: Context): List<String> =
        listOf("/usr/bin/perl", prepareScript(context))

    /** True only if something really answers HTTP on localhost. */
    fun isAnswering(): Boolean = try {
        val connection = URL("http://127.0.0.1:$PORT/")
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 1_500
        connection.readTimeout = 1_500
        connection.requestMethod = "GET"
        val code = connection.responseCode
        connection.disconnect()
        code in 200..499
    } catch (_: Exception) {
        false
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

    fun addressLines(): String {
        val lines = mutableListOf("http://127.0.0.1:$PORT/")
        lanAddresses().forEach { lines += "http://$it:$PORT/" }
        return lines.joinToString("\n")
    }
}
