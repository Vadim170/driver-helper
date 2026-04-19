package com.driverhelper.app.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import com.driverhelper.app.DriverHelperApp
import com.driverhelper.app.MainActivity
import com.driverhelper.app.R
import com.driverhelper.app.data.TelemetryPacket
import com.driverhelper.app.location.SpeedSmoother
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.util.Locale

class TelemetryForegroundService : Service() {
    private val appContainer by lazy { application as DriverHelperApp }
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private val speedSmoother = SpeedSmoother()
    private var nextSequence = 1

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(locationResult: LocationResult) {
            locationResult.lastLocation?.let(::handleLocation)
        }
    }

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopWork()
            else -> startWork()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopLocationUpdates()
        appContainer.bleRepository.setMaintainConnection(false)
        appContainer.serviceStateStore.update {
            it.copy(isRunning = false)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startWork() {
        val notification = buildNotification(getString(R.string.notification_waiting))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfoCompat.foregroundLocationType())
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        appContainer.serviceStateStore.update {
            it.copy(
                isRunning = true,
                lastError = null,
            )
        }

        if (!hasLocationPermissions()) {
            appContainer.serviceStateStore.update {
                it.copy(lastError = getString(R.string.permission_location_missing))
            }
            return
        }

        appContainer.bleRepository.setMaintainConnection(true)
        requestLocationUpdates()
    }

    private fun stopWork() {
        stopLocationUpdates()
        appContainer.bleRepository.setMaintainConnection(false)
        appContainer.serviceStateStore.update {
            it.copy(isRunning = false)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun requestLocationUpdates() {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, LOCATION_INTERVAL_MS)
            .setMinUpdateIntervalMillis(LOCATION_MIN_INTERVAL_MS)
            .setMaxUpdateDelayMillis(LOCATION_MAX_DELAY_MS)
            .setMinUpdateDistanceMeters(0f)
            .build()

        try {
            fusedLocationClient.requestLocationUpdates(
                request,
                locationCallback,
                mainLooper,
            )
        } catch (securityException: SecurityException) {
            appContainer.serviceStateStore.update {
                it.copy(lastError = getString(R.string.permission_location_missing))
            }
        }
    }

    private fun stopLocationUpdates() {
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    private fun handleLocation(location: Location) {
        val sampleTimestamp = if (location.elapsedRealtimeNanos > 0L) {
            location.elapsedRealtimeNanos / 1_000_000L
        } else {
            location.time
        }
        val smoothedSpeedMps = speedSmoother.addSample(sampleTimestamp, location.speed.coerceAtLeast(0f))
        val telemetry = TelemetryPacket(
            sequence = nextSequence++,
            timestampMillis = location.time,
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = location.accuracy,
            speedMetersPerSecond = smoothedSpeedMps,
            speedKilometersPerHour = smoothedSpeedMps * 3.6f,
            bearingDegrees = location.bearing,
            hasFix = true,
            isMock = LocationCompat.isMock(location),
        )

        appContainer.bleRepository.sendTelemetry(telemetry)

        val summary = "GPS: %.5f, %.5f ± %.1fm".format(
            Locale.US,
            telemetry.latitude,
            telemetry.longitude,
            telemetry.accuracyMeters,
        )

        appContainer.serviceStateStore.update {
            it.copy(
                isRunning = true,
                latestTelemetry = telemetry,
                lastLocationSummary = summary,
                lastError = null,
            )
        }

        NotificationManagerCompat.from(this).notify(
            NOTIFICATION_ID,
            buildNotification(
                getString(
                    R.string.notification_speed_template,
                    String.format(Locale.US, "%.1f", telemetry.speedKilometersPerHour),
                ),
            ),
        )
    }

    private fun buildNotification(content: String) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
        .setContentTitle(getString(R.string.notification_title))
        .setContentText(content)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                1,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    private fun ensureNotificationChannel() {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        )
        notificationManager.createNotificationChannel(channel)
    }

    private fun hasLocationPermissions(): Boolean {
        val fineGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val backgroundGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return fineGranted && backgroundGranted
    }

    companion object {
        const val ACTION_START = "com.driverhelper.app.action.START"
        const val ACTION_STOP = "com.driverhelper.app.action.STOP"

        private const val CHANNEL_ID = "driver_helper_tracking"
        private const val NOTIFICATION_ID = 2001

        /** Target cadence for speed read + BLE broadcast (system may still batch slightly). */
        private const val LOCATION_INTERVAL_MS = 250L
        private const val LOCATION_MIN_INTERVAL_MS = 200L
        private const val LOCATION_MAX_DELAY_MS = 450L
    }
}

private object ServiceInfoCompat {
    fun foregroundLocationType(): Int = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
}
