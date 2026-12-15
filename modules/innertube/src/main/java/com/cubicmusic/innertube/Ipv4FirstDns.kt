package com.cubicmusic.innertube

import okhttp3.Dns
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * IPv4-first [Dns] resolver for OkHttp and Media3 playback requests.
 *
 * Many mobile carrier networks advertise broken or blackholed IPv6 routes to `googlevideo.com`
 * and `music.youtube.com`, triggering `ERROR_CODE_IO_NETWORK_CONNECTION_FAILED`. Sorting IPv4
 * addresses ahead of IPv6 avoids carrier IPv6 stalls while keeping IPv6 as an automatic fallback
 * on IPv6-only networks.
 */
class Ipv4FirstDns(
    private val delegate: Dns = Dns.SYSTEM,
) : Dns {

    override fun lookup(hostname: String): List<InetAddress> {
        val resolved = delegate.lookup(hostname)
        return prioritizeIpv4(resolved)
    }

    companion object {
        fun prioritizeIpv4(addresses: List<InetAddress>): List<InetAddress> {
            if (addresses.size <= 1) return addresses
            val ipv4 = ArrayList<InetAddress>(addresses.size)
            val ipv6 = ArrayList<InetAddress>(addresses.size)
            val other = ArrayList<InetAddress>()
            for (addr in addresses) {
                when (addr) {
                    is Inet4Address -> ipv4.add(addr)
                    is Inet6Address -> ipv6.add(addr)
                    else -> other.add(addr)
                }
            }
            return buildList(addresses.size) {
                addAll(ipv4)
                addAll(ipv6)
                addAll(other)
            }
        }
    }
}
