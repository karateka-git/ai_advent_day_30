package server

import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

internal class RateLimiter(
    private val maxRequestsPerMinute: Int
) {
    private val requestsByClient = ConcurrentHashMap<String, ArrayDeque<Long>>()

    fun tryAcquire(clientId: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val requests = requestsByClient.computeIfAbsent(clientId) { ArrayDeque() }

        synchronized(requests) {
            val windowStart = nowMillis - WINDOW_MILLIS
            while (requests.isNotEmpty() && requests.first() < windowStart) {
                requests.removeFirst()
            }

            if (requests.size >= maxRequestsPerMinute) {
                return false
            }

            requests.addLast(nowMillis)
            return true
        }
    }

    private companion object {
        const val WINDOW_MILLIS = 60_000L
    }
}
