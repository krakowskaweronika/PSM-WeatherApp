package com.example.pogoda.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

sealed interface LocationResult {
    data class Success(
        val latitude: Double,
        val longitude: Double,
        val isApproximate: Boolean
    ) : LocationResult

    data object ServicesDisabled : LocationResult
    data object Unavailable : LocationResult
    data object PermissionMissing : LocationResult
}

class LocationHelper(context: Context) {
    private val appContext = context.applicationContext
    private val locationManager =
        appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    suspend fun getCurrentLocation(): LocationResult {
        val hasFine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) {
            return LocationResult.PermissionMissing
        }

        if (!LocationManagerCompat.isLocationEnabled(locationManager)) {
            Log.w(TAG, "Usługi lokalizacji są wyłączone")
            return LocationResult.ServicesDisabled
        }

        val providers = buildCandidateProviders(hasFine = hasFine)
        if (providers.isEmpty()) {
            Log.w(TAG, "Brak włączonych dostawców lokalizacji")
            return LocationResult.ServicesDisabled
        }

        for (provider in providers) {
            val location = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                fetchFromProvider(provider)
            }
            if (location != null) {
                Log.d(
                    TAG,
                    "Pobrano współrzędne (provider=$provider, przybliżona=${!hasFine}): " +
                            "lat=${location.latitude}, lon=${location.longitude}"
                )
                return LocationResult.Success(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    isApproximate = !hasFine
                )
            }
        }

        Log.w(TAG, "Nie udało się ustalić położenia (wszyscy dostawcy zwrócili null lub przekroczyli limit czasu)")
        return LocationResult.Unavailable
    }

    private fun buildCandidateProviders(hasFine: Boolean): List<String> {
        val orderedCandidates = buildList {
            if (hasFine) {
                add(LocationManager.GPS_PROVIDER)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    add(LocationManager.FUSED_PROVIDER)
                }
                add(LocationManager.NETWORK_PROVIDER)
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    add(LocationManager.FUSED_PROVIDER)
                }
                add(LocationManager.NETWORK_PROVIDER)
                add(LocationManager.GPS_PROVIDER)
            }
        }

        return orderedCandidates.filter { provider ->
            try {
                LocationManagerCompat.hasProvider(locationManager, provider) &&
                        locationManager.isProviderEnabled(provider)
            } catch (_: IllegalArgumentException) {
                false
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchFromProvider(provider: String): Location? =
        suspendCancellableCoroutine { continuation ->
            val cancellationSignal = CancellationSignal()
            continuation.invokeOnCancellation {
                cancellationSignal.cancel()
            }

            try {
                LocationManagerCompat.getCurrentLocation(
                    locationManager,
                    provider,
                    cancellationSignal,
                    ContextCompat.getMainExecutor(appContext)
                ) { location ->
                    if (continuation.isActive) {
                        continuation.resume(location)
                    }
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "Brak dostępu do dostawcy $provider: ${e.message}")
                if (continuation.isActive) {
                    continuation.resume(null)
                }
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Nieprawidłowy dostawca $provider: ${e.message}")
                if (continuation.isActive) {
                    continuation.resume(null)
                }
            }
        }

    companion object {
        private const val TAG = "WeatherLocation"
        private const val PROVIDER_TIMEOUT_MS = 10_000L
    }
}
