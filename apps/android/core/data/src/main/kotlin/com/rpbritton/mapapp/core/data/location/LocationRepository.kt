package com.rpbritton.mapapp.core.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import com.rpbritton.mapapp.core.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Latest device position used for the user-location marker. */
data class UserLocation(
    val latLng: LatLng,
    val accuracyM: Float? = null,
    val bearingDeg: Float? = null,
)

/**
 * Small Android LocationManager wrapper. No Play Services dependency: works offline with GPS and
 * falls back to network last-known location. Call [start] only after runtime permission is granted.
 */
class LocationRepository(context: Context) {
    private val appContext = context.applicationContext
    private val _location = MutableStateFlow<UserLocation?>(null)
    val location: StateFlow<UserLocation?> = _location.asStateFlow()

    private var listener: LocationListener? = null

    fun hasPermission(): Boolean =
        appContext.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION, android.os.Process.myPid(), android.os.Process.myUid()) == PackageManager.PERMISSION_GRANTED ||
            appContext.checkPermission(Manifest.permission.ACCESS_COARSE_LOCATION, android.os.Process.myPid(), android.os.Process.myUid()) == PackageManager.PERMISSION_GRANTED

    /** Publishes the best last-known fix immediately and starts live updates. */
    @SuppressLint("MissingPermission")
    fun start() {
        if (!hasPermission() || listener != null) return
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { provider -> runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false) }
        if (providers.isEmpty()) return
        val lastKnown = providers.mapNotNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }.maxByOrNull { it.time }
        lastKnown?.let { publish(it) }
        val newListener = object : LocationListener {
            override fun onLocationChanged(location: Location) = publish(location)
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        for (provider in providers) {
            runCatching { manager.requestLocationUpdates(provider, 1_000L, 0f, newListener) }
        }
        listener = newListener
    }

    fun stop() {
        val active = listener ?: return
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        runCatching { manager?.removeUpdates(active) }
        listener = null
    }

    private fun publish(location: Location) {
        _location.value = UserLocation(
            latLng = LatLng(location.latitude, location.longitude),
            accuracyM = location.accuracy,
            bearingDeg = location.bearing.takeIf { it >= 0f },
        )
    }
}
