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
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import java.util.Locale

object DeviceLocationHelper {

    private const val FRESH_FIX_MAX_AGE_MS = 2 * 60 * 1000L
    private const val LOCATION_WAIT_TIMEOUT_MS = 6000L

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun getBestLastKnownLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) best = loc
        }
        return best
    }

    private fun isFreshFix(location: Location?): Boolean =
        location != null && (System.currentTimeMillis() - location.time) < FRESH_FIX_MAX_AGE_MS

    @SuppressLint("MissingPermission")
    fun requestCurrentLocation(context: Context, onResult: (Location?) -> Unit): () -> Unit {
        if (!hasLocationPermission(context)) { onResult(null); return {} }
        val localLastKnown = getBestLastKnownLocation(context)
        if (isFreshFix(localLastKnown)) { onResult(localLastKnown); return {} }

        val appCtx = context.applicationContext
        val handler = Handler(Looper.getMainLooper())
        val cts = CancellationTokenSource()
        var finished = false
        var fallbackCancel: (() -> Unit)? = null

        fun finishWith(location: Location?) {
            if (finished) return
            finished = true
            handler.removeCallbacksAndMessages(null)
            runCatching { cts.cancel() }
            fallbackCancel?.invoke()
            fallbackCancel = null
            onResult(location ?: getBestLastKnownLocation(appCtx))
        }
        fun runFallback() {
            if (!finished) fallbackCancel = requestWithLocationManager(appCtx, handler, localLastKnown, ::finishWith)
        }
        if (!startFusedLocationRequest(appCtx, cts, handler, ::finishWith, ::runFallback)) runFallback()

        return {
            finished = true
            handler.removeCallbacksAndMessages(null)
            runCatching { cts.cancel() }
            fallbackCancel?.invoke()
            fallbackCancel = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun startFusedLocationRequest(
        context: Context,
        cts: CancellationTokenSource,
        handler: Handler,
        onSuccess: (Location?) -> Unit,
        onFallback: () -> Unit
    ): Boolean = runCatching {
        val fused = LocationServices.getFusedLocationProviderClient(context)
        fused.lastLocation
            .addOnSuccessListener { last ->
                if (isFreshFix(last)) onSuccess(last)
                else fetchFusedCurrent(fused, cts, handler, onSuccess, onFallback)
            }
            .addOnFailureListener { onFallback() }
        true
    }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    private fun fetchFusedCurrent(
        fusedClient: FusedLocationProviderClient,
        cts: CancellationTokenSource,
        handler: Handler,
        onSuccess: (Location?) -> Unit,
        onFallback: () -> Unit
    ) {
        var settled = false
        val timeoutTask = Runnable {
            if (settled) return@Runnable
            settled = true
            runCatching { cts.cancel() }
            onFallback()
        }
        handler.postDelayed(timeoutTask, LOCATION_WAIT_TIMEOUT_MS)
        runCatching {
            fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                .addOnSuccessListener { current ->
                    if (settled) return@addOnSuccessListener
                    settled = true
                    handler.removeCallbacks(timeoutTask)
                    if (current != null) onSuccess(current) else onFallback()
                }
                .addOnFailureListener {
                    if (!settled) { settled = true; handler.removeCallbacks(timeoutTask); onFallback() }
                }
        }.onFailure {
            if (!settled) { settled = true; handler.removeCallbacks(timeoutTask); onFallback() }
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestWithLocationManager(
        context: Context,
        handler: Handler,
        fallbackLocation: Location?,
        onDone: (Location?) -> Unit
    ): () -> Unit {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return { onDone(fallbackLocation) }.also { it() }.let { {} }
        var done = false
        var listener: LocationListener? = null
        val timeoutTask = Runnable {
            if (done) return@Runnable
            done = true
            listener?.let { runCatching { lm.removeUpdates(it) } }
            listener = null
            onDone(fallbackLocation)
        }
        listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (done) return
                done = true
                handler.removeCallbacks(timeoutTask)
                runCatching { lm.removeUpdates(this) }
                listener = null
                onDone(location)
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        if (!registerProviders(lm, listener!!)) { onDone(fallbackLocation); return {} }
        handler.postDelayed(timeoutTask, LOCATION_WAIT_TIMEOUT_MS)
        return {
            done = true; handler.removeCallbacks(timeoutTask)
            listener?.let { runCatching { lm.removeUpdates(it) } }; listener = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerProviders(lm: LocationManager, listener: LocationListener): Boolean {
        var anyRegistered = false
        val looper = Looper.getMainLooper()
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)) {
                val ok = runCatching { lm.requestLocationUpdates(provider, 1000L, 1f, listener, looper); true }.getOrDefault(false)
                if (ok) anyRegistered = true
            }
        }
        return anyRegistered
    }

    @Suppress("DEPRECATION")
    fun resolveAreaLabel(context: Context, lat: Double, lon: Double): String = try {
        if (!Geocoder.isPresent()) "Gần vị trí của bạn"
        else {
            val addr = Geocoder(context, Locale("vi", "VN")).getFromLocation(lat, lon, 1)?.firstOrNull()
            val sub = addr?.subLocality ?: addr?.subAdminArea ?: addr?.thoroughfare
            val city = addr?.adminArea ?: addr?.locality
            val parts = listOfNotNull(sub?.trim(), city?.trim()).filter { it.isNotEmpty() }.distinct()
            if (parts.isNotEmpty()) parts.joinToString(" • ") else "Gần vị trí của bạn"
        }
    } catch (_: Exception) {
        "Gần vị trí của bạn"
    }
}
