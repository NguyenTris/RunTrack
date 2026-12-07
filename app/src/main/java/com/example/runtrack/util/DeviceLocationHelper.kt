package com.example.runtrack.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.util.Locale

object DeviceLocationHelper {

    private const val FRESH_FIX_MAX_AGE_MS = 2 * 60 * 1000L
    private const val LOCATION_WAIT_TIMEOUT_MS = 6000L

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun getBestLastKnownLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var best: Location? = null
        for (provider in providers) {
            val loc = try {
                lm.getLastKnownLocation(provider)
            } catch (_: Exception) {
                null
            } ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        return best
    }

    @SuppressLint("MissingPermission")
    fun requestCurrentLocation(context: Context, onResult: (Location?) -> Unit): () -> Unit {
        val lastKnown = getBestLastKnownLocation(context)
        if (!hasLocationPermission(context)) {
            onResult(null)
            return {}
        }
        if (lastKnown != null && (System.currentTimeMillis() - lastKnown.time) < FRESH_FIX_MAX_AGE_MS) {
            onResult(lastKnown)
            return {}
        }
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (lm == null) {
            onResult(lastKnown)
            return {}
        }

        val handler = Handler(Looper.getMainLooper())
        var finished = false
        var listener: LocationListener? = null

        fun finishWith(location: Location?) {
            if (finished) return
            finished = true
            handler.removeCallbacksAndMessages(null)
            listener?.let { runCatching { lm.removeUpdates(it) } }
            listener = null
            onResult(location)
        }

        listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                finishWith(location)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }

        val registered = registerProviders(lm, listener!!)
        if (!registered) {
            finishWith(lastKnown)
            return {}
        }
        handler.postDelayed({ finishWith(lastKnown) }, LOCATION_WAIT_TIMEOUT_MS)
        return {
            finished = true
            handler.removeCallbacksAndMessages(null)
            listener?.let { runCatching { lm.removeUpdates(it) } }
            listener = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerProviders(lm: LocationManager, listener: LocationListener): Boolean {
        var anyRegistered = false
        val looper = Looper.getMainLooper()
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)) {
                val ok = runCatching {
                    lm.requestLocationUpdates(provider, 1000L, 1f, listener, looper)
                    true
                }.getOrDefault(false)
                if (ok) anyRegistered = true
            }
        }
        return anyRegistered
    }

    @Suppress("DEPRECATION")
    fun resolveAreaLabel(context: Context, lat: Double, lon: Double): String {
        return try {
            if (!Geocoder.isPresent()) return "Gần vị trí của bạn"
            val geocoder = Geocoder(context, Locale("vi", "VN"))
            val addresses = geocoder.getFromLocation(lat, lon, 1)
            val addr = addresses?.firstOrNull() ?: return "Gần vị trí của bạn"
            val sub = addr.subLocality ?: addr.subAdminArea ?: addr.thoroughfare
            val city = addr.adminArea ?: addr.locality
            val parts = listOfNotNull(sub?.trim(), city?.trim()).filter { it.isNotEmpty() }.distinct()
            if (parts.isNotEmpty()) parts.joinToString(" • ") else "Gần vị trí của bạn"
        } catch (_: Exception) {
            "Gần vị trí của bạn"
        }
    }
}
