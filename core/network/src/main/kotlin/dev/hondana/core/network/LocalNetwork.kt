package dev.hondana.core.network

import okhttp3.Interceptor
import okhttp3.Response
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownServiceException

/**
 * Qué cuenta como "red local" para permitir HTTP sin cifrar: loopback, rangos privados (LAN),
 * enlace local, IPv6 ULA y el rango CGNAT 100.64.0.0/10 que usa Tailscale.
 *
 * `network_security_config.xml` no admite rangos de IP, así que la restricción se aplica aquí,
 * en el cliente OkHttp que comparten fuentes, tracker, descargas y Coil.
 */
object LocalNetwork {

    fun isLocal(address: InetAddress): Boolean {
        if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress) return true
        val b = address.address
        return if (address is Inet4Address) {
            // 100.64.0.0/10 (Tailscale y CGNAT).
            (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 64
        } else {
            // fc00::/7 (direcciones locales únicas).
            (b[0].toInt() and 0xFE) == 0xFC
        }
    }

    /** Comprobación sin DNS a partir del nombre: IP literal o nombre típico de LAN/Tailscale. */
    fun isLocalHost(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        if (IPV4_LITERAL.matches(h) || ':' in h) {
            // Con una IP literal getByName no consulta el DNS.
            return runCatching { isLocal(InetAddress.getByName(h)) }.getOrDefault(false)
        }
        return h == "localhost" || '.' !in h || LOCAL_SUFFIXES.any { h.endsWith(it) }
    }

    private val IPV4_LITERAL = Regex("""\d{1,3}(\.\d{1,3}){3}""")
    private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home.arpa", ".internal", ".localhost", ".ts.net")
}

/**
 * Interceptor de red que corta cualquier petición `http://` cuyo destino no esté en la red local,
 * antes de enviar cabeceras (y por tanto credenciales). Al ser de red ve también las redirecciones.
 * Si la conexión es directa usa la IP a la que se ha conectado de verdad, así que un nombre propio
 * que resuelve a la LAN (p. ej. `nas.midominio.com` → 192.168.1.10) funciona; tras un proxy se
 * decide por el nombre.
 */
class CleartextLocalOnlyInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.isHttps) {
            val route = chain.connection()?.route()
            val address = route?.takeIf { it.proxy.type() == Proxy.Type.DIRECT }?.socketAddress?.address
            val local = address?.let(LocalNetwork::isLocal) ?: LocalNetwork.isLocalHost(request.url.host)
            if (!local) {
                throw UnknownServiceException(
                    "HTTP sin cifrar solo se permite en la red local; usa https:// para ${request.url.host}",
                )
            }
        }
        return chain.proceed(request)
    }
}
