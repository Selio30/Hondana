package dev.hondana.core.network

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownServiceException

class LocalNetworkTest {

    private val server = MockWebServer()

    @After fun tearDown() = server.shutdown()

    private fun ip(literal: String) = InetAddress.getByName(literal)

    @Test fun privateRangesAreLocal() {
        listOf("127.0.0.1", "10.0.0.5", "172.16.3.4", "172.31.255.1", "192.168.1.10", "169.254.1.1", "100.64.0.1", "100.127.255.254", "::1", "fd7a:115c:a1e0::1", "fe80::1")
            .forEach { assertTrue(it, LocalNetwork.isLocal(ip(it))) }
    }

    @Test fun publicAddressesAreNotLocal() {
        listOf("8.8.8.8", "172.32.0.1", "100.128.0.1", "100.63.255.255", "2001:4860:4860::8888")
            .forEach { assertFalse(it, LocalNetwork.isLocal(ip(it))) }
    }

    @Test fun hostNames() {
        listOf("localhost", "nas", "kavita.lan", "nas.local", "casa.home.arpa", "srv.tail1234.ts.net", "192.168.1.2", "::1")
            .forEach { assertTrue(it, LocalNetwork.isLocalHost(it)) }
        listOf("example.com", "kavita.midominio.com", "8.8.8.8")
            .forEach { assertFalse(it, LocalNetwork.isLocalHost(it)) }
    }

    @Test fun cleartextToLocalServerIsAllowed() {
        server.enqueue(MockResponse().setBody("ok"))
        val response = HttpClients.base().newCall(Request.Builder().url(server.url("/")).build()).execute()
        assertEquals("ok", response.body!!.string())
    }

    /** Tras un proxy se decide por el nombre: el proxy (MockWebServer) responde a cualquier URL. */
    private fun viaProxy(): OkHttpClient = HttpClients.base().newBuilder()
        .proxy(server.toProxyAddress())
        .build()

    @Test fun cleartextToPublicHostIsBlockedBeforeSending() {
        server.enqueue(MockResponse().setBody("no debería llegar"))
        try {
            viaProxy().newCall(Request.Builder().url("http://example.com/api").header("Authorization", "secreto").build()).execute()
            fail("Debería haberse bloqueado")
        } catch (e: UnknownServiceException) {
            assertTrue(e.message!!.contains("example.com"))
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun cleartextToLanNameThroughProxyIsAllowed() {
        server.enqueue(MockResponse().setBody("ok"))
        val response = viaProxy().newCall(Request.Builder().url("http://nas.lan/api").build()).execute()
        assertEquals("ok", response.body!!.string())
    }

    @Test fun baseUrls() {
        assertEquals("https://kavita.casa.com", normalizeBaseUrl(" https://Kavita.Casa.com:443/ "))
        assertEquals("https://casa.com/kavita", normalizeBaseUrl("casa.com/kavita/"))
        assertEquals("http://192.168.1.10:5000", normalizeBaseUrl("192.168.1.10:5000"))
        assertEquals("http://nas.lan", normalizeBaseUrl("http://nas.lan"))
        listOf("https://kavita. casa", "https://kavita..casa", "https://kavita.casa:50x0", "https://").forEach { assertFalse(it, isValidBaseUrl(it)) }
        listOf("https://kavita.casa", "kavita.casa.com", "10.0.0.2:5000").forEach { assertTrue(it, isValidBaseUrl(it)) }
    }
}
