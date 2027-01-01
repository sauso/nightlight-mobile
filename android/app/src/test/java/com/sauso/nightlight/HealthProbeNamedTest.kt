package com.sauso.nightlight

import com.sauso.nightlight.LocalHttpServer.Companion.reply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.KeyStore
import javax.net.ssl.ExtendedSSLSession
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import kotlin.concurrent.thread

/**
 * HealthProbe reached by NAME (#51): the secure-address checks moved here from HttpURLConnection, so what that did for a
 * named host is held by real sockets: several addresses are tried, and TLS checks the name.
 *
 * 127.0.0.2 stands for "the other address". It is part of loopback on the Linux CI machine.
 */
class HealthProbeNamedTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val id = "4f1c2b9e-7a3d-4e21-9c5b-6d8e0f1a2b3c"
    private val validBody = "{\"ok\":true,\"app\":\"nightlight\",\"id\":\"$id\",\"name\":\"Nursery\"}"
    private val name = "nightlight.test"
    private val first = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 2))
    private val second = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

    @Test
    fun `the next address is tried when the first refuses the connection`() {
        LocalHttpServer { out, _ -> reply(out, "200 OK", validBody) }.use { server ->
            val probe = HealthProbe(resolve = { arrayOf(first, second) })
            assertEquals(id, probe.fetchNamed("http://$name:${server.port}")?.id)
        }
    }

    // A throwaway key made by the JDK's keytool for this run only: no key file lives in the repository.
    private fun keys(): KeyStore {
        val file = File(folder.root, "test.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val process = ProcessBuilder(keytool, "-genkeypair", "-keystore", file.path, "-storetype", "PKCS12",
            "-storepass", "testpass", "-keypass", "testpass", "-alias", "t", "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "2", "-dname", "CN=$name", "-ext", "SAN=dns:$name").redirectErrorStream(true).start()
        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        assertEquals(output, 0, process.waitFor())
        return KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "testpass".toCharArray()) } }
    }

    private fun trusting(keys: KeyStore): SSLSocketFactory {
        val trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("t", keys.getCertificate("t"))
        }
        val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trust) }
        return SSLContext.getInstance("TLS").apply { init(null, managers.trustManagers, null) }.socketFactory
    }

    /** A TLS server on 127.0.0.1 answering every request with the valid body; [names] collects the SNI names asked for. */
    private fun tlsServer(keys: KeyStore, names: MutableList<String>): SSLServerSocket {
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(keys, "testpass".toCharArray()) }
        val context = SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        val server = context.serverSocketFactory.createServerSocket(0, 50, second) as SSLServerSocket
        thread(isDaemon = true) {
            while (!server.isClosed) {
                try {
                    (server.accept() as SSLSocket).use { socket ->
                        socket.soTimeout = 5_000
                        val reader = socket.inputStream.bufferedReader()
                        while (!reader.readLine().isNullOrEmpty()) { /* Read the request headers. */ }
                        (socket.session as ExtendedSSLSession).requestedServerNames
                            .forEach { names.add((it as SNIHostName).asciiName) }
                        reply(socket.outputStream, "200 OK", validBody)
                    }
                } catch (e: IOException) { /* A client that refused the certificate, or close(). */ }
            }
        }
        return server
    }

    @Test
    fun `https by name succeeds with a trusted certificate for that name, and only for that name`() {
        val keys = keys()
        val names = java.util.concurrent.CopyOnWriteArrayList<String>()
        tlsServer(keys, names).use { server ->
            val probe = HealthProbe(resolve = { arrayOf(second) }, tlsFactory = { trusting(keys) })
            assertEquals(id, probe.fetchNamed("https://$name:${server.localPort}")?.id)
            assertEquals(listOf(name), names.toList())
            assertNull("another name must not accept this certificate",
                probe.fetchNamed("https://other.test:${server.localPort}"))
            val untrusted = HealthProbe(resolve = { arrayOf(second) })
            assertNull("the system does not trust it", untrusted.fetchNamed("https://$name:${server.localPort}"))
        }
    }

    @Test
    fun `the next address is tried when the TLS handshake fails on the first`() {
        val keys = keys()
        tlsServer(keys, mutableListOf()).use { server ->
            // Something that is not TLS on the other address, same port.
            ServerSocket().use { plain ->
                plain.bind(InetSocketAddress(first, server.localPort))
                val accepted = thread(isDaemon = true) {
                    try {
                        plain.accept().use { it.outputStream.write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray()) }
                    } catch (e: IOException) { /* close() */ }
                }
                val probe = HealthProbe(resolve = { arrayOf(first, second) }, tlsFactory = { trusting(keys) })
                assertEquals(id, probe.fetchNamed("https://$name:${server.localPort}")?.id)
                accepted.join(2_000)
                assertTrue("the first address was never tried", !accepted.isAlive)
            }
        }
    }
}
