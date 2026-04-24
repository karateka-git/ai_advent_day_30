package network

import java.net.Inet4Address
import java.net.NetworkInterface

internal object LocalNetworkAddresses {
    fun detect(): List<String> =
        NetworkInterface.getNetworkInterfaces()
            .toList()
            .asSequence()
            .filter { networkInterface ->
                networkInterface.isUp && !networkInterface.isLoopback && !networkInterface.isVirtual
            }
            .flatMap { networkInterface ->
                networkInterface.inetAddresses.toList().asSequence()
            }
            .filterIsInstance<Inet4Address>()
            .map { address -> address.hostAddress }
            .filter { address -> !address.startsWith("127.") }
            .distinct()
            .toList()
}
