package com.quickmeds24.app.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.animation.LinearInterpolator
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.quickmeds24.app.data.model.Coordinates
import com.quickmeds24.app.data.model.TargetedPharmacy
import com.quickmeds24.app.data.model.TrackingStatus
import com.quickmeds24.app.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

private class BikeMapState {
    var mapView: MapView? = null
    var shopMarker: Marker? = null
    var homeMarker: Marker? = null
    var riderMarker: Marker? = null
    var activeRouteLine: Polyline? = null
    var shopToHomeLine: Polyline? = null
    var routePts: List<GeoPoint> = emptyList()
    var routeTracker: SimpleRouteTracker? = null
    var lastRoadDist: Double? = null
    var lastConfirmedRoadDist: Double? = null
    var lastAnimatedGeo: GeoPoint? = null
    var lastTargetGeo: GeoPoint? = null
    var lastBearingDeg: Float = 0f
    var lastLegPickedUp: Boolean = false
    var animator: ValueAnimator? = null
    var predictAnimator: ValueAnimator? = null
    var predictRunnable: Runnable? = null
    var lastGpsArrivalMs: Long = 0L
    var cruiseSpeedMps: Double = 3.9
    var measuredSpeedMps: Double = 0.0
    var gpsFixCount: Int = 0
    var isStoppedStatus: Boolean = false
    var isWaitingTracking: Boolean = false
    var initialFitDone: Boolean = false
    var shopCacheKey: String = ""
    var homeCacheKey: String = ""
    var activeRerouteJob: Job? = null
}

private val bikeMainHandler = Handler(Looper.getMainLooper())
@Volatile private var bikeOsmReady = false

/**
 * Clean WebSocket-driven OpenStreetMap view:
 * - Zero HTTP polling (updates strictly when Shiprocket pushes `rider.updated`)
 * - Solid blue shortest-road polyline (NO dotted lines!)
 * - Automatically recalculates shortest path from rider -> destination if rider leaves route (> 60m)
 * - Rotating scooter/arrow badge gliding smoothly along the real road between updates
 */
@Composable
fun InteractiveMapView(
    currentLocation: Coordinates,
    routeCoordinates: List<Coordinates>,
    targetedPharmacy: TargetedPharmacy,
    destinationArea: String,
    isContinuous: Boolean,
    frequencySec: Int,
    isMedicinePickedUp: Boolean,
    speedKmh: Int = 0,
    trackingStatus: TrackingStatus = TrackingStatus.ON_THE_WAY,
    riderName: String = "Rider",
    distanceRemainingKm: Double = 0.0,
    etaMinutes: Int = 0,
    lastUpdatedTimestamp: Long = System.currentTimeMillis(),
    onMapClick: () -> Unit,
    onRefreshClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state = remember { BikeMapState() }
    val coroutineScope = rememberCoroutineScope()

    val shopCoord = targetedPharmacy.coordinates
    val dropCoord = routeCoordinates.lastOrNull() ?: Coordinates(
        shopCoord.latitude - 0.004,
        shopCoord.longitude - 0.004
    )

    val isSearchingRider = trackingStatus == TrackingStatus.ORDER_PLACED
    val isAtShop = trackingStatus == TrackingStatus.ARRIVED_AT_PHARMACY
    val isDelivered = trackingStatus == TrackingStatus.DELIVERED
    val reachedShop = isMedicinePickedUp || isAtShop || isDelivered

    val hasValidRider = !isSearchingRider &&
        currentLocation.latitude.isFinite() && currentLocation.longitude.isFinite() &&
        !(currentLocation.latitude == 0.0 && currentLocation.longitude == 0.0)

    val shopGeo = GeoPoint(shopCoord.latitude.coerceIn(-85.0, 85.0), shopCoord.longitude.coerceIn(-180.0, 180.0))
    val dropGeo = GeoPoint(dropCoord.latitude.coerceIn(-85.0, 85.0), dropCoord.longitude.coerceIn(-180.0, 180.0))
    val riderGeo = GeoPoint(currentLocation.latitude.coerceIn(-85.0, 85.0), currentLocation.longitude.coerceIn(-180.0, 180.0))

    // Lightweight 1s UI-only clock tick (zero network/polling) for honest "Xs ago" text
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val secsAgo = ((nowMs - lastUpdatedTimestamp).coerceAtLeast(0L) / 1000L).toInt()
    val updatedText = remember(lastUpdatedTimestamp) {
        SimpleDateFormat("hh:mm:ss a", Locale.US).format(Date(lastUpdatedTimestamp))
    }
    var waitTrackingText by remember { mutableStateOf(false) }
    val liveSubtext = when {
        isDelivered -> "Delivered • $updatedText"
        isSearchingRider -> "Waiting for rider assignment"
        isAtShop -> "At shop • GPS ${secsAgo}s ago"
        waitTrackingText || secsAgo >= 20 -> "Tracking… (waiting for GPS, ${secsAgo}s ago)"
        secsAgo > 12 -> "Live • GPS ${secsAgo}s ago"
        else -> "Live • GPS ${secsAgo}s ago ($updatedText)"
    }

    val topHeadline = when {
        isDelivered -> "Delivered to you ✓"
        trackingStatus == TrackingStatus.NEARBY -> "$riderName reached your gate"
        isMedicinePickedUp -> "$riderName on the way • ${String.format(Locale.US, "%.2f", distanceRemainingKm)} km"
        isAtShop -> "$riderName reached medical shop"
        isSearchingRider -> "Finding nearest rider…"
        else -> "$riderName heading to medical shop"
    }

    val dotColor = when {
        isDelivered || isMedicinePickedUp -> AccentGreen
        isAtShop -> Color(0xFFD97706)
        isSearchingRider -> PrimaryBlue
        else -> Color(0xFF2563EB)
    }

    // Fetch Shop -> Home solid preview road line once (shown subtly before pickup)
    var shopToHomeRoad by remember { mutableStateOf<List<GeoPoint>>(emptyList()) }
    LaunchedEffect(shopGeo.latitude, shopGeo.longitude, dropGeo.latitude, dropGeo.longitude) {
        shopToHomeRoad = fetchShortestRoad(shopGeo, dropGeo) ?: listOf(shopGeo, dropGeo)
    }

    fun cancelMotion() {
        state.activeRerouteJob?.cancel()
        state.activeRerouteJob = null
        state.predictRunnable?.let { bikeMainHandler.removeCallbacks(it) }
        state.predictRunnable = null
        state.animator?.cancel()
        state.animator = null
        state.predictAnimator?.cancel()
        state.predictAnimator = null
    }

    // Gently coasts along the solid blue road at the SAME cruiseSpeedMps for max 20s
    // when no new Shiprocket GPS has arrived yet; after 20s stops & shows "Tracking…".
    fun startCappedPrediction(map: MapView, tracker: SimpleRouteTracker, confirmedDist: Double) {
        if (state.isStoppedStatus) return
        if (state.gpsFixCount < 2) return
        if (state.measuredSpeedMps < 1.8) return // < ~6.5 km/h -> likely stopped/signal

        val currentDist = state.lastRoadDist ?: confirmedDist
        val maxAllowedDist = minOf(
            confirmedDist + 140.0,
            (tracker.totalMeters - 80.0).coerceAtLeast(confirmedDist)
        )
        val aheadMeters = maxAllowedDist - currentDist
        if (aheadMeters < 5.0) {
            state.isWaitingTracking = true
            waitTrackingText = true
            return
        }

        val speed = state.cruiseSpeedMps.coerceIn(2.4, 7.4)
        val predictDurMs = ((aheadMeters / speed) * 1000.0).toLong().coerceIn(2_000L, 20_000L)
        val endDist = (currentDist + speed * (predictDurMs / 1000.0)).coerceAtMost(maxAllowedDist)
        if (endDist <= currentDist + 2.0) {
            state.isWaitingTracking = true
            waitTrackingText = true
            return
        }

        state.isWaitingTracking = false
        waitTrackingText = false
        state.predictAnimator?.cancel()
        state.predictAnimator = ValueAnimator.ofFloat(currentDist.toFloat(), endDist.toFloat()).apply {
            duration = predictDurMs
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                val curD = (anim.animatedValue as Float).toDouble()
                val (pt, deg) = tracker.at(curD)
                state.riderMarker?.position = pt
                state.riderMarker?.rotation = -deg
                state.activeRouteLine?.setPoints(tracker.remainingFrom(curD))
                state.lastRoadDist = curD
                state.lastAnimatedGeo = pt
                state.lastBearingDeg = deg
                map.postInvalidate()
                if (anim.animatedFraction >= 0.999f) {
                    state.isWaitingTracking = true
                    waitTrackingText = true
                }
            }
            start()
        }
    }

    // Exact 2-step shortest-road reroute — ALWAYS cancels any stale reroute so shortcuts are NEVER ignored!
    //   Step 1: Calculate & drive shortest real road RIGHT NOW: currentBikePos -> newRiderGeo
    //   Step 2: On arrival at newRiderGeo, swap to shortest real road: newRiderGeo -> destination.
    fun rerouteAlongRoadsOnly(map: MapView, currentBikePos: GeoPoint, newRiderGeo: GeoPoint, pickedUp: Boolean) {
        state.activeRerouteJob?.cancel()
        val dest = if (pickedUp) dropGeo else shopGeo

        val job = coroutineScope.launch(Dispatchers.IO) {
            // Step 1 FIRST so the bike immediately turns toward the new shortcut coordinate
            val straightM = currentBikePos.distanceToAsDouble(newRiderGeo)
            val step1Road = if (straightM > 10.0) {
                val candidate = fetchShortestRoad(currentBikePos, newRiderGeo, allowFootShortcut = true)
                // Skip crazy unmapped-lane OSM loops (e.g. 1.9km Meghdootam Park loop for a 390m scooter cut!)
                if (candidate != null && candidate.size >= 2) {
                    val candLen = SimpleRouteTracker(candidate).totalMeters
                    if (candLen <= straightM * 2.4 + 150.0) candidate else null
                } else null
            } else null

            // Step 2 fetched in parallel on IO so it is ready the moment Step 1 ends
            var step2Road: List<GeoPoint>? = null
            val step2Job = launch {
                step2Road = fetchShortestRoad(newRiderGeo, dest) ?: listOf(newRiderGeo, dest)
            }

            withContext(Dispatchers.Main) {
                if (state.lastLegPickedUp != pickedUp) return@withContext
                state.predictRunnable?.let { bikeMainHandler.removeCallbacks(it) }
                state.predictRunnable = null
                state.animator?.cancel()
                state.animator = null
                state.predictAnimator?.cancel()
                state.predictAnimator = null

                val startStep2 = {
                    coroutineScope.launch(Dispatchers.IO) {
                        step2Job.join()
                        val destRoad = step2Road ?: fetchShortestRoad(newRiderGeo, dest) ?: listOf(newRiderGeo, dest)
                        withContext(Dispatchers.Main) {
                            if (state.lastLegPickedUp != pickedUp) return@withContext
                            state.routePts = destRoad
                            val nextTracker = if (destRoad.size >= 2) SimpleRouteTracker(destRoad) else null
                            state.routeTracker = nextTracker
                            val snapped = nextTracker?.projectIfClose(newRiderGeo, 25.0) ?: 0.0
                            state.lastRoadDist = if (nextTracker != null) snapped else null
                            state.lastConfirmedRoadDist = if (nextTracker != null) snapped else null
                            state.activeRouteLine?.setPoints(nextTracker?.remainingFrom(snapped) ?: destRoad)
                            state.lastAnimatedGeo = state.riderMarker?.position ?: newRiderGeo
                            map.postInvalidate()
                            if (nextTracker != null) {
                                startCappedPrediction(map, nextTracker, snapped)
                            }
                        }
                    }
                }

                if (step1Road != null && step1Road.size >= 2) {
                    val bridge = SimpleRouteTracker(step1Road)
                    val steadySpeed = state.cruiseSpeedMps.coerceIn(2.4, 6.9)
                    val durMs = ((bridge.totalMeters / steadySpeed) * 1000.0).toLong().coerceIn(1_800L, 18_000L)
                    val startDeg = state.lastBearingDeg
                    // Show ONLY the clean Step 1 shortest path first (zero old U-turn path!)
                    state.activeRouteLine?.setPoints(step1Road)
                    state.animator = ValueAnimator.ofFloat(0f, bridge.totalMeters.toFloat()).apply {
                        duration = durMs
                        interpolator = LinearInterpolator()
                        addUpdateListener { anim ->
                            val dNow = (anim.animatedValue as Float).toDouble()
                            val (pt, rawDeg) = bridge.at(dNow)
                            // Exponential turn damper: turns briskly around corners, locks dead-straight on straight roads!
                            val curDeg = (state.lastBearingDeg + shortestDelta(state.lastBearingDeg, rawDeg) * 0.28f + 360f) % 360f
                            state.riderMarker?.position = pt
                            state.riderMarker?.rotation = -curDeg
                            state.activeRouteLine?.setPoints(bridge.remainingFrom(dNow))
                            state.lastAnimatedGeo = pt
                            state.lastBearingDeg = curDeg
                            map.postInvalidate()
                            if (anim.animatedFraction >= 0.999f) {
                                startStep2()
                            }
                        }
                        start()
                    }
                } else {
                    // Rider used a real scooter cut not mapped in OSM -> don't ride a fake 2km loop!
                    // Smoothly move onto the real new road coordinate and immediately draw fresh blue route.
                    val startPos = state.riderMarker?.position ?: currentBikePos
                    val targetDeg = bearingBetween(startPos, newRiderGeo)
                    val durMs = (straightM * 5.0).toLong().coerceIn(700L, 1_500L)
                    state.animator = ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = durMs
                        interpolator = LinearInterpolator()
                        addUpdateListener { anim ->
                            val f = anim.animatedValue as Float
                            val cur = GeoPoint(
                                startPos.latitude + (newRiderGeo.latitude - startPos.latitude) * f,
                                startPos.longitude + (newRiderGeo.longitude - startPos.longitude) * f
                            )
                            val curDeg = (state.lastBearingDeg + shortestDelta(state.lastBearingDeg, targetDeg) * 0.28f + 360f) % 360f
                            state.riderMarker?.position = cur
                            state.riderMarker?.rotation = -curDeg
                            state.lastAnimatedGeo = cur
                            state.lastBearingDeg = curDeg
                            map.postInvalidate()
                            if (anim.animatedFraction >= 0.999f) {
                                startStep2()
                            }
                        }
                        start()
                    }
                }
            }
        }
        state.activeRerouteJob = job
    }

    // Fetches shortest road from rider -> current destination (Shop or Home) on Dispatchers.IO
    fun requestShortestPath(from: GeoPoint, pickedUp: Boolean, force: Boolean = false) {
        state.activeRerouteJob?.cancel()
        val dest = if (pickedUp) dropGeo else shopGeo

        state.activeRerouteJob = coroutineScope.launch(Dispatchers.IO) {
            val fresh = fetchShortestRoad(from, dest) ?: listOf(from, dest)
            withContext(Dispatchers.Main) {
                if (state.lastLegPickedUp != pickedUp && !force) return@withContext
                state.routePts = fresh
                val tracker = if (fresh.size >= 2) SimpleRouteTracker(fresh) else null
                state.routeTracker = tracker
                val snapped = tracker?.projectIfClose(from, 25.0) ?: 0.0
                state.lastRoadDist = if (tracker != null) snapped else null
                state.lastConfirmedRoadDist = if (tracker != null) snapped else null
                state.activeRouteLine?.setPoints(tracker?.remainingFrom(snapped) ?: fresh)
                state.mapView?.postInvalidate()
            }
        }
    }

    fun fitAllPins(map: MapView) {
        val pts = buildList {
            add(shopGeo)
            add(dropGeo)
            if (hasValidRider) add(riderGeo)
        }
        if (pts.isEmpty()) return
        val minLat = pts.minOf { it.latitude }
        val maxLat = pts.maxOf { it.latitude }
        val minLng = pts.minOf { it.longitude }
        val maxLng = pts.maxOf { it.longitude }
        val latPad = maxOf((maxLat - minLat) * 0.55, 0.003)
        val lngPad = maxOf((maxLng - minLng) * 0.45, 0.003)
        val north = (maxLat + latPad).coerceIn(-84.9, 84.9)
        val south = (minLat - latPad).coerceIn(-84.9, 84.9)
        val east = (maxLng + lngPad).coerceIn(-179.9, 179.9)
        val west = (minLng - lngPad).coerceIn(-179.9, 179.9)
        if (north <= south || east <= west) return
        map.post {
            try {
                if (map.width > 0 && map.height > 0) {
                    map.zoomToBoundingBox(BoundingBox(north, east, south, west), true, 80)
                } else {
                    map.controller.setCenter(if (hasValidRider) riderGeo else shopGeo)
                    map.controller.setZoom(15.0)
                }
            } catch (_: Exception) {
                try {
                    map.controller.setCenter(shopGeo)
                    map.controller.setZoom(15.0)
                } catch (_: Exception) {}
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> state.mapView?.onResume()
                Lifecycle.Event.ON_PAUSE -> state.mapView?.onPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            bikeMainHandler.post {
                cancelMotion()
            }
            try {
                state.mapView?.onPause()
                state.mapView?.onDetach()
            } catch (_: Exception) {}
            state.mapView = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White)
            .border(1.dp, Color(0xFFDCE3EC), RoundedCornerShape(20.dp))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(315.dp)
                .background(Color(0xFFEEF3F7))
        ) {
            AndroidView(
                factory = { ctx ->
                    if (!bikeOsmReady) {
                        synchronized(BikeMapState::class.java) {
                            if (!bikeOsmReady) {
                                val cfg = Configuration.getInstance()
                                cfg.userAgentValue = "QwikMeds24/1.0 (https://qwikmeds24.com)"
                                val base = File(ctx.applicationContext.cacheDir, "osmdroid").apply { mkdirs() }
                                cfg.osmdroidBasePath = base
                                cfg.osmdroidTileCache = File(base, "tiles").apply { mkdirs() }
                                bikeOsmReady = true
                            }
                        }
                    }

                    MapView(ctx).apply {
                        setTileSource(TileSourceFactory.MAPNIK)
                        setMultiTouchControls(true)
                        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                        minZoomLevel = 4.0
                        maxZoomLevel = 19.0
                        controller.setZoom(15.0)
                        controller.setCenter(shopGeo)
                        setOnTouchListener { v, event ->
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                                    v.parent?.requestDisallowInterceptTouchEvent(true)
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                                    v.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                            false
                        }

                        // Subtle solid preview line (Shop -> Home before pickup)
                        val previewLine = Polyline(this).apply {
                            outlinePaint.strokeWidth = 6f
                            outlinePaint.color = android.graphics.Color.parseColor("#CBD5E1")
                            outlinePaint.strokeCap = Paint.Cap.ROUND
                            outlinePaint.strokeJoin = Paint.Join.ROUND
                        }
                        // Solid blue shortest-path line (Rider -> Destination)
                        val activeLine = Polyline(this).apply {
                            outlinePaint.strokeWidth = 10f
                            outlinePaint.color = android.graphics.Color.parseColor("#2563EB")
                            outlinePaint.strokeCap = Paint.Cap.ROUND
                            outlinePaint.strokeJoin = Paint.Join.ROUND
                        }
                        val shopM = Marker(this).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) }
                        val homeM = Marker(this).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) }
                        val riderM = Marker(this).apply {
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            isFlat = true
                            icon = createBikeArrowDrawable(ctx)
                        }
                        overlays.add(previewLine)
                        overlays.add(activeLine)
                        overlays.add(shopM)
                        overlays.add(homeM)
                        overlays.add(riderM)

                        state.shopToHomeLine = previewLine
                        state.activeRouteLine = activeLine
                        state.shopMarker = shopM
                        state.homeMarker = homeM
                        state.riderMarker = riderM
                        state.mapView = this
                        onResume()
                    }
                },
                update = { map ->
                    state.isStoppedStatus = isAtShop || isDelivered || trackingStatus == TrackingStatus.NEARBY || isSearchingRider

                    // Handle pickup leg transition cleanly (recalculate shortest path from rider -> Home)
                    if (state.lastLegPickedUp != isMedicinePickedUp) {
                        state.lastLegPickedUp = isMedicinePickedUp
                        cancelMotion()
                        state.routePts = emptyList()
                        state.routeTracker = null
                        state.lastRoadDist = null
                        state.lastConfirmedRoadDist = null
                        state.lastTargetGeo = null
                        state.gpsFixCount = 0
                        state.measuredSpeedMps = 0.0
                        if (hasValidRider && !isDelivered) {
                            requestShortestPath(riderGeo, isMedicinePickedUp, force = true)
                        }
                    }

                    // 1. Subtle solid Shop -> Home line only before pickup
                    state.shopToHomeLine?.setPoints(
                        if (!isMedicinePickedUp && !isDelivered) shopToHomeRoad else emptyList()
                    )

                    // 2. Shop Pin
                    val shopLabel = when {
                        isMedicinePickedUp -> "Shop ✓"
                        isAtShop -> "Shop • Here"
                        else -> "Shop"
                    }
                    state.shopMarker?.let { m ->
                        if (state.shopCacheKey != shopLabel) {
                            state.shopCacheKey = shopLabel
                            m.icon = createSolidPin(context, shopLabel, android.graphics.Color.parseColor("#16A34A"))
                        }
                        m.position = shopGeo
                    }

                    // 3. Home Pin
                    val homeLabel = if (isDelivered) "Home ✓" else "You"
                    state.homeMarker?.let { m ->
                        if (state.homeCacheKey != homeLabel) {
                            state.homeCacheKey = homeLabel
                            m.icon = createSolidPin(context, homeLabel, android.graphics.Color.parseColor("#DC2626"))
                        }
                        m.position = dropGeo
                    }

                    // 4. Rider Bike + Slow Steady Cruise + 20s Coast + Smooth Road-Only Reroute (NO circle, NO jump!)
                    if (isDelivered || !hasValidRider) {
                        cancelMotion()
                        state.riderMarker?.setVisible(false)
                        state.activeRouteLine?.setPoints(emptyList())
                    } else {
                        state.riderMarker?.setVisible(true)
                        val prevTarget = state.lastTargetGeo
                        val isNewGps = prevTarget == null || prevTarget.distanceToAsDouble(riderGeo) > 1.5

                        if (isNewGps) {
                            val nowArrival = System.currentTimeMillis()
                            if (state.lastGpsArrivalMs > 0L && prevTarget != null) {
                                val rawGapMs = (nowArrival - state.lastGpsArrivalMs).coerceIn(2_000L, 45_000L)
                                val realDistM = prevTarget.distanceToAsDouble(riderGeo)
                                val instantSpeed = (realDistM / (rawGapMs / 1000.0)).coerceIn(0.0, 15.0)
                                state.measuredSpeedMps = if (state.measuredSpeedMps == 0.0) {
                                    instantSpeed
                                } else {
                                    state.measuredSpeedMps * 0.5 + instantSpeed * 0.5
                                }
                                state.cruiseSpeedMps = (state.measuredSpeedMps * 0.60 + 0.4).coerceIn(2.4, 6.9)
                            }
                            state.lastGpsArrivalMs = nowArrival
                            state.gpsFixCount++
                            state.isWaitingTracking = false
                            waitTrackingText = false

                            state.lastTargetGeo = riderGeo
                            val tracker = state.routeTracker
                            val bikeNow = state.lastAnimatedGeo
                            // CRITICAL shortcut detection (fixes "followed old 10km loop after 8km shortcut"):
                            // Stay on current blue path ONLY if:
                            //   1) Within 25m perpendicularly of the old road, AND
                            //   2) Traveling along the old road isn't a long loop (> 1.4x straight-line + 25m)!
                            val rawSnapped = tracker?.projectIfClose(riderGeo, maxSnapMeters = 25.0)
                            val snappedDist = if (rawSnapped != null && tracker != null && bikeNow != null && state.lastRoadDist != null) {
                                val roadDelta = abs(rawSnapped - state.lastRoadDist!!)
                                val straightDelta = bikeNow.distanceToAsDouble(riderGeo)
                                if (roadDelta <= straightDelta * 1.4 + 25.0) rawSnapped else null
                            } else {
                                rawSnapped
                            }

                            if (tracker != null && snappedDist != null) {
                                state.lastConfirmedRoadDist = snappedDist
                                cancelMotion()
                                val curDist = state.lastRoadDist
                                state.riderMarker?.let { m ->
                                    if (curDist == null) {
                                        val (pt, deg) = tracker.at(snappedDist)
                                        m.position = pt
                                        m.rotation = -deg
                                        state.activeRouteLine?.setPoints(tracker.remainingFrom(snappedDist))
                                        state.lastRoadDist = snappedDist
                                        state.lastAnimatedGeo = pt
                                        state.lastBearingDeg = deg
                                        startCappedPrediction(map, tracker, snappedDist)
                                    } else if (snappedDist < curDist - 4.0) {
                                        // Smoothly glide BACK along the same blue road at steady speed (never jump!)
                                        val backM = curDist - snappedDist
                                        if (backM > 25.0) {
                                            val steadySpeed = state.cruiseSpeedMps.coerceIn(2.4, 6.9)
                                            val backDurMs = ((backM / steadySpeed) * 1000.0).toLong().coerceIn(2_000L, 12_000L)
                                            val startD = curDist.toFloat()
                                            val endD = snappedDist.toFloat()
                                            val startDeg = state.lastBearingDeg
                                            state.animator = ValueAnimator.ofFloat(startD, endD).apply {
                                                duration = backDurMs
                                                interpolator = LinearInterpolator()
                                                addUpdateListener { anim ->
                                                    val dNow = (anim.animatedValue as Float).toDouble()
                                                    val (pt, rawDeg) = tracker.at(dNow)
                                                    val turnDeg = (rawDeg + 180f) % 360f
                                                    val curDeg = (state.lastBearingDeg + shortestDelta(state.lastBearingDeg, turnDeg) * 0.28f + 360f) % 360f
                                                    m.position = pt
                                                    m.rotation = -curDeg
                                                    state.activeRouteLine?.setPoints(tracker.remainingFrom(dNow))
                                                    state.lastRoadDist = dNow
                                                    state.lastAnimatedGeo = pt
                                                    state.lastBearingDeg = curDeg
                                                    map.postInvalidate()
                                                }
                                                start()
                                            }
                                        }
                                    } else if (abs(snappedDist - curDist) > 1.5) {
                                        val remainingM = snappedDist - curDist
                                        val constSpeedDurMs = ((remainingM / state.cruiseSpeedMps) * 1000.0)
                                            .toLong().coerceIn(1_500L, 28_000L)
                                        val startD = curDist.toFloat()
                                        val endD = snappedDist.toFloat()
                                        val startDeg = state.lastBearingDeg
                                        state.animator = ValueAnimator.ofFloat(startD, endD).apply {
                                            duration = constSpeedDurMs
                                            interpolator = LinearInterpolator()
                                            addUpdateListener { anim ->
                                                val dNow = (anim.animatedValue as Float).toDouble()
                                                val (pt, rawDeg) = tracker.at(dNow)
                                                val curDeg = (state.lastBearingDeg + shortestDelta(state.lastBearingDeg, rawDeg) * 0.28f + 360f) % 360f
                                                m.position = pt
                                                m.rotation = -curDeg
                                                state.activeRouteLine?.setPoints(tracker.remainingFrom(dNow))
                                                state.lastRoadDist = dNow
                                                state.lastAnimatedGeo = pt
                                                state.lastBearingDeg = curDeg
                                                map.postInvalidate()
                                            }
                                            start()
                                        }
                                        val afterGlide = Runnable {
                                            startCappedPrediction(map, tracker, snappedDist)
                                        }
                                        state.predictRunnable = afterGlide
                                        bikeMainHandler.postDelayed(afterGlide, constSpeedDurMs)
                                    } else {
                                        startCappedPrediction(map, tracker, snappedDist)
                                    }
                                }
                            } else {
                                // Different route / turn -> smoothly ride back/forward along roads at normal speed!
                                cancelMotion()
                                state.lastConfirmedRoadDist = null
                                if (tracker == null || state.lastAnimatedGeo == null) {
                                    state.riderMarker?.position = riderGeo
                                    state.lastAnimatedGeo = riderGeo
                                    requestShortestPath(riderGeo, isMedicinePickedUp, force = true)
                                } else {
                                    val arrowNow = GeoPoint(
                                        state.lastAnimatedGeo!!.latitude,
                                        state.lastAnimatedGeo!!.longitude
                                    )
                                    rerouteAlongRoadsOnly(map, arrowNow, riderGeo, isMedicinePickedUp)
                                }
                            }
                        }
                    }

                    if (!state.initialFitDone) {
                        state.initialFitDone = true
                        fitAllPins(map)
                    }
                    map.postInvalidate()
                },
                modifier = Modifier.fillMaxSize()
            )

            // Clean top status pill showing exact WebSocket push timestamp
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .widthIn(max = 250.dp)
                    .background(Color.White.copy(alpha = 0.96f), RoundedCornerShape(12.dp))
                    .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = topHeadline,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Slate900,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = liveSubtext,
                        fontSize = 10.sp,
                        color = Slate600,
                        maxLines = 1
                    )
                }
            }

            // Recenter + Manual Refresh buttons
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { state.mapView?.let { fitAllPins(it) } },
                    modifier = Modifier
                        .size(36.dp)
                        .background(Color.White.copy(alpha = 0.96f), CircleShape)
                        .border(1.dp, Color(0xFFE2E8F0), CircleShape)
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "Fit Pins", tint = PrimaryBlue, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = onRefreshClick,
                    modifier = Modifier
                        .size(36.dp)
                        .background(Color.White.copy(alpha = 0.96f), CircleShape)
                        .border(1.dp, Color(0xFFE2E8F0), CircleShape)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = Slate700, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Clean 3-stop progress strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFFF8FAFC))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            RouteCheckpoint("Rider", if (isSearchingRider) "Assigning" else "Live", !isSearchingRider, PrimaryBlue)
            Box(Modifier.weight(1f).padding(horizontal = 6.dp).height(2.dp).background(if (reachedShop) AccentGreen else Color(0xFFCBD5E1)))
            RouteCheckpoint("Shop", if (isMedicinePickedUp) "Picked ✓" else if (isAtShop) "Here" else "Pending", reachedShop, if (isMedicinePickedUp) AccentGreen else Color(0xFFD97706))
            Box(Modifier.weight(1f).padding(horizontal = 6.dp).height(2.dp).background(if (isDelivered) AccentGreen else if (isMedicinePickedUp) PrimaryBlue else Color(0xFFCBD5E1)))
            RouteCheckpoint("You", if (isDelivered) "Done ✓" else if (isMedicinePickedUp) "~$etaMinutes min" else "Waiting", isDelivered, AccentGreen)
        }
    }
}

@Composable
private fun RouteCheckpoint(label: String, status: String, done: Boolean, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(if (done) color else Color(0xFFE2E8F0)),
            contentAlignment = Alignment.Center
        ) {
            if (done) {
                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Slate800)
        Text(status, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = if (done) color else Slate500)
    }
}

private suspend fun fetchOsrmUrl(urlStr: String, userAgent: String): Pair<Double, List<GeoPoint>>? =
    withContext(Dispatchers.IO) {
        try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
                setRequestProperty("User-Agent", userAgent)
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val routes = JSONObject(body).optJSONArray("routes") ?: return@withContext null
            var bestRoute: JSONObject? = null
            var bestDist = Double.MAX_VALUE
            for (rIdx in 0 until routes.length()) {
                val r = routes.optJSONObject(rIdx) ?: continue
                val d = r.optDouble("distance", Double.MAX_VALUE)
                if (d < bestDist) {
                    bestDist = d
                    bestRoute = r
                }
            }
            val coords = bestRoute?.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@withContext null
            if (coords.length() < 2) return@withContext null
            val pts = buildList {
                for (i in 0 until coords.length()) {
                    val p = coords.optJSONArray(i) ?: continue
                    add(GeoPoint(p.getDouble(1), p.getDouble(0)))
                }
            }
            if (pts.size < 2) null else (bestDist to pts)
        } catch (_: Exception) {
            null
        }
    }

private suspend fun fetchShortestRoad(
    start: GeoPoint,
    end: GeoPoint,
    allowFootShortcut: Boolean = false
): List<GeoPoint>? = withContext(Dispatchers.IO) {
    val q = "${start.longitude},${start.latitude};${end.longitude},${end.latitude}?overview=full&geometries=geojson&alternatives=true"
    val driving = fetchOsrmUrl("https://router.project-osrm.org/route/v1/driving/$q", "QwikMeds24/1.0")
    val straightM = start.distanceToAsDouble(end)

    // For scooter shortcuts where car routing forces a huge U-turn loop (> 2.2x straight distance),
    // also query OSM's foot/lane router (picks whichever mapped path is genuinely shorter!).
    if (allowFootShortcut && (driving == null || driving.first > straightM * 2.2 + 120.0)) {
        val foot = fetchOsrmUrl("https://routing.openstreetmap.de/routed-foot/route/v1/foot/$q", "QwikMeds24/1.0")
        if (foot != null && (driving == null || foot.first < driving.first * 0.85)) {
            return@withContext foot.second
        }
    }
    driving?.second
}

private class SimpleRouteTracker(private val pts: List<GeoPoint>) {
    private val cum = DoubleArray(pts.size)
    val totalMeters: Double

    init {
        var acc = 0.0
        for (i in 1 until pts.size) {
            acc += pts[i - 1].distanceToAsDouble(pts[i])
            cum[i] = acc
        }
        totalMeters = acc
    }

    fun projectIfClose(raw: GeoPoint, maxSnapMeters: Double): Double? {
        if (pts.size < 2 || totalMeters <= 0.0) return null
        var bestSnap = Double.MAX_VALUE
        var bestAlong = 0.0
        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            val dx = b.longitude - a.longitude
            val dy = b.latitude - a.latitude
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq > 0.0) {
                (((raw.longitude - a.longitude) * dx + (raw.latitude - a.latitude) * dy) / lenSq).coerceIn(0.0, 1.0)
            } else 0.0
            val proj = GeoPoint(a.latitude + dy * t, a.longitude + dx * t)
            val d = raw.distanceToAsDouble(proj)
            if (d < bestSnap) {
                bestSnap = d
                bestAlong = cum[i] + (cum[i + 1] - cum[i]) * t
            }
        }
        return if (bestSnap <= maxSnapMeters) bestAlong else null
    }

    fun at(distMeters: Double): Pair<GeoPoint, Float> {
        val d = distMeters.coerceIn(0.0, totalMeters)
        for (i in 1 until pts.size) {
            if (cum[i] >= d) {
                val seg = cum[i] - cum[i - 1]
                val f = if (seg > 0.0) (d - cum[i - 1]) / seg else 0.0
                val a = pts[i - 1]
                val b = pts[i]
                return GeoPoint(a.latitude + (b.latitude - a.latitude) * f, a.longitude + (b.longitude - a.longitude) * f) to bearingBetween(a, b)
            }
        }
        return pts.last() to bearingBetween(pts[pts.size - 2], pts.last())
    }

    fun remainingFrom(distMeters: Double): List<GeoPoint> {
        val d = distMeters.coerceIn(0.0, totalMeters)
        val (curPt, _) = at(d)
        val out = mutableListOf(curPt)
        for (i in 1 until pts.size) {
            if (cum[i] > d) out.add(pts[i])
        }
        if (out.size < 2) out.add(pts.last())
        return out
    }
}

private fun shortestDelta(fromDeg: Float, toDeg: Float): Float {
    var diff = (toDeg - fromDeg) % 360f
    if (diff > 180f) diff -= 360f
    if (diff < -180f) diff += 360f
    return diff
}

private fun bearingBetween(from: GeoPoint, to: GeoPoint): Float {
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val dLng = Math.toRadians(to.longitude - from.longitude)
    val y = sin(dLng) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLng)
    return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
}

/**
 * Compact Rapido-style top-down delivery bike (22dp x 28dp) so the road stays wide and clear.
 * Zero blue circular background — created ONCE and rotated smoothly along every road turn.
 */
private fun createBikeArrowDrawable(context: Context): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val scale = 0.62f
    val w = (44f * d * scale).toInt().coerceAtLeast(18)
    val h = (56f * d * scale).toInt().coerceAtLeast(24)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val ds = d * scale
    val cx = w / 2f
    val cy = h / 2f

    // Subtle ground shadow
    c.drawOval(
        RectF(cx - 10f * ds, cy - 19f * ds, cx + 10f * ds, cy + 21f * ds),
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x330F172A }
    )
    val darkTire = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.parseColor("#1E293B") }
    c.drawRoundRect(RectF(cx - 2.6f * ds, cy - 22f * ds, cx + 2.6f * ds, cy - 12f * ds), 2.5f * ds, 2.5f * ds, darkTire)
    c.drawRoundRect(RectF(cx - 2.8f * ds, cy + 12f * ds, cx + 2.8f * ds, cy + 21f * ds), 2.6f * ds, 2.6f * ds, darkTire)

    val chassis = RectF(cx - 7.5f * ds, cy - 16f * ds, cx + 7.5f * ds, cy + 16f * ds)
    c.drawRoundRect(chassis, 7f * ds, 7f * ds, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
    c.drawRoundRect(chassis, 7f * ds, 7f * ds, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * ds
        color = android.graphics.Color.parseColor("#94A3B8")
    })
    c.drawOval(
        RectF(cx - 3.6f * ds, cy - 17f * ds, cx + 3.6f * ds, cy - 12.5f * ds),
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.parseColor("#FEF08A") }
    )
    val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#0F172A")
        strokeWidth = 2.8f * ds
        strokeCap = Paint.Cap.ROUND
    }
    c.drawLine(cx - 13f * ds, cy - 10f * ds, cx + 13f * ds, cy - 10f * ds, barPaint)
    c.drawCircle(cx - 13f * ds, cy - 10f * ds, 2.3f * ds, darkTire)
    c.drawCircle(cx + 13f * ds, cy - 10f * ds, 2.3f * ds, darkTire)

    val bagRect = RectF(cx - 7.8f * ds, cy + 4.5f * ds, cx + 7.8f * ds, cy + 16.5f * ds)
    c.drawRoundRect(bagRect, 3.2f * ds, 3.2f * ds, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#1D4ED8")
    })
    val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    c.drawRect(cx - 1.2f * ds, bagRect.centerY() - 3.6f * ds, cx + 1.2f * ds, bagRect.centerY() + 3.6f * ds, whitePaint)
    c.drawRect(cx - 3.6f * ds, bagRect.centerY() - 1.2f * ds, cx + 3.6f * ds, bagRect.centerY() + 1.2f * ds, whitePaint)

    c.drawRoundRect(
        RectF(cx - 9.2f * ds, cy - 6.5f * ds, cx + 9.2f * ds, cy + 4.5f * ds),
        5.2f * ds, 5.2f * ds,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.parseColor("#0F172A") }
    )
    c.drawCircle(cx, cy - 1.5f * ds, 6.4f * ds, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#FACC15")
    })
    c.drawArc(
        RectF(cx - 4.8f * ds, cy - 6.6f * ds, cx + 4.8f * ds, cy + 2.2f * ds),
        210f, 120f, false,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.8f * ds
            strokeCap = Paint.Cap.ROUND
            color = android.graphics.Color.parseColor("#0F172A")
        }
    )

    return BitmapDrawable(context.resources, bmp)
}

private fun createPulseHaloDrawable(context: Context): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val size = (64f * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f
    c.drawCircle(cx, cy, 28f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x382563EB })
    c.drawCircle(cx, cy, 28f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * d
        color = 0x662563EB
    })
    return BitmapDrawable(context.resources, bmp)
}

private fun createSolidPin(context: Context, label: String, color: Int): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = android.graphics.Color.WHITE
        textSize = 10f * d
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    val w = maxOf(tp.measureText(label) + 16f * d, 26f * d).toInt()
    val h = (26f * d).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val rect = RectF(1f * d, 1f * d, w - 1f * d, 19f * d)
    c.drawRoundRect(rect, 9f * d, 9f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    val ty = rect.centerY() - (tp.descent() + tp.ascent()) / 2f
    c.drawText(label, w / 2f, ty, tp)
    val tri = Path().apply {
        moveTo(w / 2f - 4f * d, 18.5f * d)
        lineTo(w / 2f + 4f * d, 18.5f * d)
        lineTo(w / 2f, 25f * d)
        close()
    }
    c.drawPath(tri, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    return BitmapDrawable(context.resources, bmp)
}
