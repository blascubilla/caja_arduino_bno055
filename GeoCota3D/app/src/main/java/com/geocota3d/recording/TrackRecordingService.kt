package com.geocota3d.recording

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.geocota3d.GeoCotaApp
import com.geocota3d.altitude.AltitudeEstimate
import com.geocota3d.altitude.AltitudeFusionEngine
import com.geocota3d.altitude.PostProcessing
import com.geocota3d.data.SampleEntity
import com.geocota3d.geo.GeoMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Servicio en primer plano (tipo "location") que graba el recorrido.
 *
 * Hilos:
 *  - Un HandlerThread recibe GNSS, barómetro y el "tick" de 1 Hz del motor de altitud.
 *  - Las escrituras a Room van por un dispatcher serializado (una a la vez, en orden).
 */
class TrackRecordingService : LifecycleService() {

    companion object {
        const val ACTION_START = "com.geocota3d.action.START"
        const val ACTION_REBASE = "com.geocota3d.action.REBASE"
        const val ACTION_PAUSE = "com.geocota3d.action.PAUSE"
        const val ACTION_RESUME = "com.geocota3d.action.RESUME"
        const val ACTION_STOP = "com.geocota3d.action.STOP"

        private const val TICK_MS = 1000L
        private const val MAX_H_ACC_M = 30f
        private const val STATIONARY_SAMPLE_MS = 5000L
        private const val LOOP_CLOSURE_MAX_GAP_M = 60.0
        private const val NO_SIGNAL_PREFIX = "Sin señal GNSS hace"

        fun send(context: Context, action: String) {
            val i = Intent(context, TrackRecordingService::class.java).setAction(action)
            if (action == ACTION_START) ContextCompat.startForegroundService(context, i)
            else context.startService(i)
        }
    }

    private lateinit var sensorManager: SensorManager
    private lateinit var locationManager: LocationManager
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dbDispatcher = Dispatchers.IO.limitedParallelism(1)

    private var engine: AltitudeFusionEngine? = null
    private var lastEstimate: AltitudeEstimate? = null
    private var trackId: Long? = null
    private var creatingTrack = false
    private var seq = 0
    private var cumulativeDistance = 0.0
    private var lastMoveLat: Double? = null
    private var lastMoveLon: Double? = null
    private var lastSavedAtMs = 0L
    private var lastFixElapsedMs = 0L
    private var lastLocation: Location? = null
    private var startedElapsedMs = 0L
    private var pausedAccumMs = 0L
    private var pausedAtMs: Long? = null
    private var tickCount = 0
    private val livePoints = ArrayList<LivePoint>()
    private var referenceSet = false

    private val app get() = application as GeoCotaApp

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        thread = HandlerThread("geocota-recorder").apply { start() }
        handler = Handler(thread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> handler.post { start() }
            ACTION_REBASE -> handler.post { rebase() }
            ACTION_PAUSE -> handler.post { pause() }
            ACTION_RESUME -> handler.post { resume() }
            ACTION_STOP -> handler.post { stop() }
        }
        return START_NOT_STICKY
    }

    // ---------------------------------------------------------------- ciclo

    private fun start() {
        val st = RecordingStore.state.value.status
        if (st != RecStatus.IDLE) return
        if (!hasLocationPermission()) {
            RecordingStore.update { it.copy(message = "Falta el permiso de ubicación") }
            stopSelf()
            return
        }
        // Debe llamarse en < 5 s desde startForegroundService.
        try {
            startInForeground(RecordingState(status = RecStatus.CALIBRATING))
        } catch (e: RuntimeException) {
            // Android 12+ puede negar el inicio en primer plano (p. ej. app en segundo plano).
            RecordingStore.update { it.copy(message = "No se pudo iniciar la grabación: ${e.message}") }
            stopSelf()
            return
        }

        val pressure = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)
        val settings = app.settings.state.value
        val eng = AltitudeFusionEngine(
            hasBarometer = pressure != null,
            tempC = settings.airTempC,
            driftCompensation = settings.driftCompensation,
        )
        engine = eng
        resetCounters()
        startedElapsedMs = SystemClock.elapsedRealtime()

        if (pressure != null) {
            // 10 Hz: suficiente; el EMA y el Kalman hacen el resto.
            sensorManager.registerListener(pressureListener, pressure, 100_000, handler)
        }
        requestLocation()

        if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            RecordingStore.update { it.copy(message = "Activá la ubicación (GPS) del teléfono") }
        }
        eng.startCalibration(nowS())
        RecordingStore.update {
            RecordingState(
                status = RecStatus.CALIBRATING,
                startedAtMs = System.currentTimeMillis(),
                hasBarometer = pressure != null,
                source = eng.source,
                message = if (pressure != null) "Calibrando con barómetro: mantené el auto quieto 4 s"
                else "Sin barómetro: usando altitud GNSS (menos precisa)",
            )
        }
        handler.postDelayed(tick, TICK_MS)
    }

    private fun resetCounters() {
        trackId = null; creatingTrack = false; seq = 0; cumulativeDistance = 0.0
        lastMoveLat = null; lastMoveLon = null; lastSavedAtMs = 0; lastEstimate = null
        pausedAccumMs = 0; pausedAtMs = null; tickCount = 0; livePoints.clear(); referenceSet = false
    }

    private fun rebase() {
        val eng = engine ?: return
        if (RecordingStore.state.value.status != RecStatus.RECORDING || eng.isRebasing) return
        eng.startRebaseline(nowS())
        RecordingStore.update { it.copy(rebasing = true, message = "Fijando nuevo 0 m: mantené el auto quieto 4 s") }
    }

    private fun pause() {
        if (RecordingStore.state.value.status != RecStatus.RECORDING) return
        pausedAtMs = SystemClock.elapsedRealtime()
        RecordingStore.update { it.copy(status = RecStatus.PAUSED, message = "En pausa") }
        refreshNotification()
    }

    private fun resume() {
        if (RecordingStore.state.value.status != RecStatus.PAUSED) return
        pausedAtMs?.let { pausedAccumMs += SystemClock.elapsedRealtime() - it }
        pausedAtMs = null
        // No sumar la distancia recorrida durante la pausa.
        lastMoveLat = null; lastMoveLon = null
        RecordingStore.update { it.copy(status = RecStatus.RECORDING, message = null) }
        refreshNotification()
    }

    private fun stop() {
        val st = RecordingStore.state.value.status
        if (st == RecStatus.IDLE || st == RecStatus.SAVING) return
        handler.removeCallbacks(tick)
        sensorManager.unregisterListener(pressureListener)
        locationManager.removeUpdates(locationListener)
        RecordingStore.update { it.copy(status = RecStatus.SAVING, message = "Guardando…") }
        val id = trackId
        val autoLoop = app.settings.state.value.autoLoopClosure
        lifecycleScope.launch(dbDispatcher) {
            var finishedId: Long? = null
            var msg: String? = null
            if (id != null) {
                val repo = app.repository
                repo.finalizeTrack(id, System.currentTimeMillis())
                val samples = repo.getSamples(id)
                if (samples.isNotEmpty()) {
                    finishedId = id
                    val gap = PostProcessing.loopGapM(samples)
                    if (autoLoop && gap != null && gap <= LOOP_CLOSURE_MAX_GAP_M) {
                        val err = repo.applyLoopClosure(id)
                        msg = String.format(Locale.US, "Cierre de bucle aplicado: %+.2f m repartidos", err)
                    }
                } else {
                    msg = "Track vacío: no se guardó"
                }
            } else {
                msg = "No se llegó a grabar ningún punto"
            }
            withContext(Dispatchers.Main) {
                RecordingStore.update {
                    RecordingState(lastFinishedTrackId = finishedId, message = msg)
                }
                ServiceCompat.stopForeground(this@TrackRecordingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    // ---------------------------------------------------------------- tick 1 Hz

    private val tick = object : Runnable {
        override fun run() {
            onTick()
            handler.postDelayed(this, TICK_MS)
        }
    }

    private fun onTick() {
        val eng = engine ?: return
        val now = nowS()
        tickCount++
        val status = RecordingStore.state.value.status

        if (status == RecStatus.CALIBRATING) {
            val done = eng.tryFinishCalibration(now)
            RecordingStore.update {
                it.copy(
                    calibrationProgress = eng.calibrationProgress(now),
                    waitingForGps = eng.calibrationWaitingForGps,
                    pressureHpa = eng.lastRawPressureHpa,
                )
            }
            if (done && trackId == null && !creatingTrack) createTrack(eng)
            return
        }

        val est = eng.estimate(now)
        if (est != null) lastEstimate = est

        eng.tryFinishRebaseline(now)?.let { shift -> applyRebase(shift) }

        val elapsed = SystemClock.elapsedRealtime() - startedElapsedMs - pausedAccumMs -
            (pausedAtMs?.let { SystemClock.elapsedRealtime() - it } ?: 0L)
        val fixAge = if (lastFixElapsedMs == 0L) null
        else ((SystemClock.elapsedRealtime() - lastFixElapsedMs) / 1000).toInt()

        RecordingStore.update {
            it.copy(
                elapsedMs = elapsed,
                currentRelM = lastEstimate?.relativeM,
                pressureHpa = eng.lastRawPressureHpa,
                driftCorrectionM = lastEstimate?.driftCorrectionM ?: 0.0,
                lastFixAgeS = fixAge,
                rebasing = eng.isRebasing,
                message = when {
                    fixAge != null && fixAge > 10 -> "$NO_SIGNAL_PREFIX $fixAge s"
                    it.message?.startsWith(NO_SIGNAL_PREFIX) == true -> null
                    else -> it.message
                },
            )
        }
        if (tickCount % 5 == 0) refreshNotification()
    }

    private fun createTrack(eng: AltitudeFusionEngine) {
        creatingTrack = true
        val name = "Track " + SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        val author = app.settings.state.value.userName.trim().ifBlank { null }
        lifecycleScope.launch(dbDispatcher) {
            val id = app.repository.createTrack(name, System.currentTimeMillis(), eng.source, eng.basePressureHpa, author)
            handler.post {
                trackId = id
                creatingTrack = false
                RecordingStore.update {
                    it.copy(
                        status = RecStatus.RECORDING,
                        trackId = id,
                        calibrationProgress = 1f,
                        waitingForGps = false,
                        message = "Punto 0 m fijado. ¡A grabar!",
                    )
                }
                refreshNotification()
                // Guardar ya el punto de partida si hay un fix reciente.
                lastLocation?.let { onLocationOnHandler(it) }
            }
        }
    }

    /** El nuevo 0 m queda en la posición actual: se re-referencian todas las muestras. */
    private fun applyRebase(shift: Double) {
        val id = trackId ?: return
        val loc = lastLocation
        lastEstimate = lastEstimate?.let { it.copy(relativeM = it.relativeM - shift, rawRelativeM = it.rawRelativeM - shift) }
        for (i in livePoints.indices) livePoints[i] = livePoints[i].copy(h = livePoints[i].h - shift)
        lifecycleScope.launch(dbDispatcher) {
            app.repository.shiftZero(id, shift, loc?.latitude, loc?.longitude)
        }
        RecordingStore.update {
            it.copy(
                rebasing = false,
                minRelM = it.minRelM?.minus(shift),
                maxRelM = it.maxRelM?.minus(shift),
                points = ArrayList(livePoints),
                pointsVersion = it.pointsVersion + 1,
                message = String.format(Locale.US, "Nuevo 0 m fijado (desplazamiento %+.2f m)", -shift),
            )
        }
    }

    // ---------------------------------------------------------------- sensores

    private val pressureListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            engine?.onPressure(event.values[0].toDouble(), nowS())
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onLocationOnHandler(location)
        override fun onProviderDisabled(provider: String) {
            RecordingStore.update { it.copy(message = "Ubicación desactivada: activala para seguir grabando") }
        }
        override fun onProviderEnabled(provider: String) {
            RecordingStore.update { it.copy(message = null) }
        }
    }

    private fun onLocationOnHandler(loc: Location) {
        lastLocation = loc
        lastFixElapsedMs = SystemClock.elapsedRealtime()
        val eng = engine ?: return
        val vAcc = if (loc.hasVerticalAccuracy()) loc.verticalAccuracyMeters.toDouble() else null
        if (loc.hasAltitude()) eng.onGpsAltitude(loc.altitude, vAcc, nowS())

        RecordingStore.update {
            it.copy(
                gpsHorizontalAccM = if (loc.hasAccuracy()) loc.accuracy else null,
                gpsVerticalAccM = vAcc?.toFloat(),
            )
        }

        if (RecordingStore.state.value.status != RecStatus.RECORDING) return
        val id = trackId ?: return
        val est = lastEstimate ?: eng.estimate(nowS())?.also { lastEstimate = it } ?: return
        val hAcc = if (loc.hasAccuracy()) loc.accuracy else 99f
        if (hAcc > MAX_H_ACC_M) return

        val nowMs = loc.time
        val pLat = lastMoveLat
        val pLon = lastMoveLon
        val step = if (pLat != null && pLon != null) GeoMath.haversine(pLat, pLon, loc.latitude, loc.longitude) else 0.0
        val speed = if (loc.hasSpeed()) loc.speed else 0f
        // Distinguir movimiento real de "baile" del GNSS con el auto detenido.
        val moving = pLat == null || speed >= 0.7f || step >= max(3.0, hAcc.toDouble())
        if (!moving && nowMs - lastSavedAtMs < STATIONARY_SAMPLE_MS) return

        if (moving) {
            if (pLat != null) cumulativeDistance += step
            lastMoveLat = loc.latitude
            lastMoveLon = loc.longitude
        }
        lastSavedAtMs = nowMs

        val sample = SampleEntity(
            trackId = id,
            seq = seq++,
            timestamp = nowMs,
            lat = loc.latitude,
            lon = loc.longitude,
            speedMps = if (loc.hasSpeed()) loc.speed else null,
            altitudeRawGps = if (loc.hasAltitude()) loc.altitude else null,
            verticalAccuracyM = vAcc?.toFloat(),
            horizontalAccuracyM = if (loc.hasAccuracy()) loc.accuracy else null,
            pressureHpa = est.pressureHpa,
            altitudeRelM = est.relativeM,
            altitudeRelRawM = est.rawRelativeM,
            distanceM = cumulativeDistance,
        )
        val first = !referenceSet
        referenceSet = true
        lifecycleScope.launch(dbDispatcher) {
            app.repository.appendSample(sample)
            if (first) app.repository.setReference(id, sample.lat, sample.lon)
        }
        livePoints.add(LivePoint(sample.lat, sample.lon, sample.altitudeRelM, sample.distanceM))
        RecordingStore.update {
            it.copy(
                distanceM = cumulativeDistance,
                sampleCount = seq,
                minRelM = minOf(it.minRelM ?: est.relativeM, est.relativeM),
                maxRelM = maxOf(it.maxRelM ?: est.relativeM, est.relativeM),
                points = ArrayList(livePoints),
                pointsVersion = it.pointsVersion + 1,
            )
        }
    }

    // ---------------------------------------------------------------- utilidades

    private fun nowS() = SystemClock.elapsedRealtimeNanos() / 1e9

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // verificado en start()
    private fun requestLocation() {
        locationManager.requestLocationUpdates(
            LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener, thread.looper
        )
    }

    private fun startInForeground(state: RecordingState) {
        val n = NotificationHelper.build(this, state)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else 0
        ServiceCompat.startForeground(this, NotificationHelper.NOTIFICATION_ID, n, type)
    }

    private fun refreshNotification() {
        val st = RecordingStore.state.value
        if (st.status == RecStatus.IDLE) return
        getSystemService(NotificationManager::class.java)
            .notify(NotificationHelper.NOTIFICATION_ID, NotificationHelper.build(this, st))
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        sensorManager.unregisterListener(pressureListener)
        locationManager.removeUpdates(locationListener)
        thread.quitSafely()
        val st = RecordingStore.state.value.status
        if (st != RecStatus.IDLE && st != RecStatus.SAVING) {
            RecordingStore.update { RecordingState(message = "La grabación se interrumpió") }
        }
        super.onDestroy()
    }
}
