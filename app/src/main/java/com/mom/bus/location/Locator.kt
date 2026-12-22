package com.mom.bus.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Finds where the phone is. [refresh] on the main thread, then [Waiter.await] on a worker thread. */
class Locator(private val context: Context) {
    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val main = Handler(Looper.getMainLooper())

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Waits at most [timeoutMs] for positions and yields the sharpest one seen; null when there is none. */
    inner class Waiter(private val timeoutMs: Long, private val listener: LocationListener?) {
        private val latch = CountDownLatch(1)
        private val done = AtomicBoolean(false)
        private var best: Location? = null

        /** Takes [candidate] when it is newer than what there is. */
        fun offer(candidate: Location?): Boolean {
            synchronized(this) {
                val current = best
                if (candidate == null || (current != null && current.time >= candidate.time)) return false
                best = candidate
                return true
            }
        }

        fun finish() {
            if (done.compareAndSet(false, true)) {
                listener?.let { runCatching { manager?.removeUpdates(it) } }
                latch.countDown()
            }
        }

        fun await(extraMs: Long = 0): Location? {
            latch.await(timeoutMs + extraMs, TimeUnit.MILLISECONDS)
            synchronized(this) { return best }
        }
    }

    @Suppress("DEPRECATION")
    fun refresh(timeoutMs: Long): Waiter {
        var waiter: Waiter? = null
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val current = waiter ?: return
                current.offer(location)
                if (location.accuracy <= SHARP_METERS) current.finish()
            }

            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

            override fun onProviderEnabled(provider: String) = Unit

            // One source being switched off (the phone may use its GPS only) is no reason to give up
            // on the others; the timeout ends the wait.
            override fun onProviderDisabled(provider: String) = Unit
        }
        val created = Waiter(timeoutMs, listener)
        waiter = created
        val service = manager
        if (service == null || !hasPermission()) {
            created.finish()
            return created
        }
        val sources = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { it in service.allProviders && service.isProviderEnabled(it) }
        for (provider in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)) {
            val known = runCatching { service.getLastKnownLocation(provider) }.getOrNull()
            if (known != null && SystemClock.elapsedRealtimeNanos() - known.elapsedRealtimeNanos < STALE_NS) {
                created.offer(known)
            }
            if (provider in sources) {
                runCatching { service.requestSingleUpdate(provider, listener, Looper.getMainLooper()) }
            }
        }
        if (sources.isEmpty()) created.finish() else main.postDelayed({ created.finish() }, timeoutMs)
        return created
    }

    private companion object {
        /** Good enough to stop waiting for a better position. */
        const val SHARP_METERS = 40f
        /** A position older than this is not worth starting from. */
        const val STALE_NS = 10L * 60 * 1_000_000_000L
    }
}
