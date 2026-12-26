package com.quickmeds24.app.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.view.MotionEvent
import android.view.animation.DecelerateInterpolator
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MyLocation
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
import com.quickmeds24.app.data.model.Coordinates
import com.quickmeds24.app.data.model.TargetedPharmacy
import com.quickmeds24.app.data.model.TrackingStatus
import com.quickmeds24.app.theme.*
import kotlinx.coroutines.Dispatchers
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
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Native 60fps OpenStreetMap SDK (osmdroid) — Rapido / Zomato style live tracking map:
 * - Zero WebView, zero API key, zero Google Cloud billing
 * - Official OpenStreetMap MAPNIK street tiles + on-device disk caching
 * - Real road-snapped route polylines from OSRM (Rider -> Medical Shop -> You)
 * - Smooth ValueAnimator gliding & rotating scooter pin between real GPS updates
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
    onMapClick: () -> Unit,
    onRefreshClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        initOsmdroid(context)
    }

    val shopCoord = targetedPharmacy.coordinates
    val dropCoord = routeCoordinates.lastOrNull() ?: Coordinates(
        shopCoord.latitude - 0.004,
        shopCoord.longitude - 0.004
    )

    val reachedShop = isMedicinePickedUp ||
        trackingStatus == TrackingStatus.ARRIVED_AT_PHARMACY ||
        trackingStatus == TrackingStatus.MEDICINES_PICKED_UP ||
        trackingStatus == TrackingStatus.ON_THE_WAY ||
        trackingStatus == TrackingStatus.NEARBY ||
        trackingStatus == TrackingStatus.DELIVERED

    val isSearchingRider = trackingStatus == TrackingStatus.ORDER_PLACED
    val isAtShop = trackingStatus == TrackingStatus.ARRIVED_AT_PHARMACY
    val isDelivered = trackingStatus == TrackingStatus.DELIVERED

    val topHeadline = when {
        isDelivered -> "Delivered to you ✓"
        trackingStatus == TrackingStatus.NEARBY -> "$riderName is almost at your doorstep"
        isMedicinePickedUp -> "Coming to you • ${String.format(Locale.US, "%.2f", distanceRemainingKm)} km ($etaMinutes min)"
        isAtShop -> "$riderName reached medical shop"
        isSearchingRider -> "Finding nearest rider…"
        else -> "$riderName heading to medical shop"
    }

    val topSubtext = when {
        isDelivered -> "Completed at $destinationArea"
        trackingStatus == TrackingStatus.NEARBY -> "Keep your delivery OTP ready"
        isMedicinePickedUp -> "Picked up from ${targetedPharmacy.name}"
        isAtShop -> "Collecting medicines from ${targetedPharmacy.name}"
        isSearchingRider -> "Pharmacy accepted • Waiting for rider"
        else -> "Not yet at medical shop"
    }

    val pillColor = when {
        isDelivered || isMedicinePickedUp -> AccentGreen
        isAtShop -> Color(0xFFD97706)
        isSearchingRider -> PrimaryBlue
        else -> Color(0xFFF59E0B)
    }

    val hasValidRider = !isSearchingRider &&
        !(currentLocation.latitude == 0.0 && currentLocation.longitude == 0.0)

    // Fetch ONE clean OSRM road route per leg, AND auto-reroute (rate-limited: > 90m off-route, max once / 10s)
    // whenever the rider actually takes a shortcut or turns onto a different road!
    var pickupRoadLine by remember { mutableStateOf<List<GeoPoint>>(emptyList()) }
    var dropRoadLine by remember { mutableStateOf<List<GeoPoint>>(emptyList()) }
    var pickupOriginLocked by remember { mutableStateOf<GeoPoint?>(null) }
    var lastRerouteMs by remember { mutableStateOf(0L) }
    var rerouteTrigger by remember { mutableStateOf(0) }

    val shopGeo = remember(shopCoord.latitude, shopCoord.longitude) {
        GeoPoint(shopCoord.latitude, shopCoord.longitude)
    }
    val dropGeo = remember(dropCoord.latitude, dropCoord.longitude) {
        GeoPoint(dropCoord.latitude, dropCoord.longitude)
    }

    // Fetch Shop -> Home road line ONCE per order/shop/drop pair
    LaunchedEffect(shopGeo.latitude, shopGeo.longitude, dropGeo.latitude, dropGeo.longitude) {
        dropRoadLine = fetchOsrmPolyline(shopGeo, dropGeo) ?: listOf(shopGeo, dropGeo)
    }

    // Fetch Rider -> Shop road line ONCE when first valid pre-pickup rider coordinate arrives
    LaunchedEffect(hasValidRider, isMedicinePickedUp, shopGeo.latitude, shopGeo.longitude) {
        if (hasValidRider && !isMedicinePickedUp && pickupOriginLocked == null) {
            val origin = GeoPoint(currentLocation.latitude, currentLocation.longitude)
            pickupOriginLocked = origin
            pickupRoadLine = fetchOsrmPolyline(origin, shopGeo) ?: listOf(origin, shopGeo)
        }
    }

    // Live auto-reroute when rider takes a different road / U-turn (debounced >= 10s)
    LaunchedEffect(rerouteTrigger) {
        if (rerouteTrigger == 0 || !hasValidRider || isDelivered) return@LaunchedEffect
        val from = GeoPoint(currentLocation.latitude, currentLocation.longitude)
        val dest = if (isMedicinePickedUp) dropGeo else shopGeo
        val fresh = fetchOsrmPolyline(from, dest)
        if (fresh != null && fresh.size >= 2) {
            if (isMedicinePickedUp) {
                dropRoadLine = fresh
            } else {
                pickupRoadLine = fresh
                pickupOriginLocked = from
            }
        }
    }

    var mapRef by remember { mutableStateOf<MapView?>(null) }
    var shopMarkerRef by remember { mutableStateOf<Marker?>(null) }
    var homeMarkerRef by remember { mutableStateOf<Marker?>(null) }
    var riderMarkerRef by remember { mutableStateOf<Marker?>(null) }
    var leg1LineRef by remember { mutableStateOf<Polyline?>(null) }
    var leg2LineRef by remember { mutableStateOf<Polyline?>(null) }
    var initialFitDone by remember { mutableStateOf(false) }
    var lastRoadDistMeters by remember { mutableStateOf<Double?>(null) }
    var lastRoadLegPickedUp by remember { mutableStateOf(isMedicinePickedUp) }
    var lastAnimatedGeo by remember { mutableStateOf<GeoPoint?>(null) }
    var lastBearingDeg by remember { mutableStateOf(0f) }
    var activeAnimator by remember { mutableStateOf<ValueAnimator?>(null) }

    fun fitCameraToBounds(map: MapView) {
        val pts = buildList {
            add(GeoPoint(shopCoord.latitude, shopCoord.longitude))
            add(GeoPoint(dropCoord.latitude, dropCoord.longitude))
            if (hasValidRider) add(GeoPoint(currentLocation.latitude, currentLocation.longitude))
        }
        if (pts.isEmpty()) return
        val minLat = pts.minOf { it.latitude }
        val maxLat = pts.maxOf { it.latitude }
        val minLng = pts.minOf { it.longitude }
        val maxLng = pts.maxOf { it.longitude }
        val latPad = maxOf((maxLat - minLat) * 0.65, 0.0032)
        val lngPad = maxOf((maxLng - minLng) * 0.45, 0.0032)
        // Extra top padding so pins & labels never hide behind the top status pill
        val box = BoundingBox(maxLat + latPad * 1.25, maxLng + lngPad, minLat - latPad * 0.75, minLng - lngPad)
        map.post {
            try {
                map.zoomToBoundingBox(box, true, 90)
            } catch (_: Exception) {
                map.controller.setCenter(GeoPoint(shopCoord.latitude, shopCoord.longitude))
                map.controller.setZoom(15.0)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activeAnimator?.cancel()
            mapRef?.onDetach()
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White)
            .border(1.dp, Color(0xFFDCE3EC), RoundedCornerShape(22.dp))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(315.dp)
                .background(Color(0xFFEEF3F7))
        ) {
            AndroidView(
                factory = { ctx ->
                    initOsmdroid(ctx)
                    MapView(ctx).apply {
                        setTileSource(TileSourceFactory.MAPNIK)
                        setMultiTouchControls(true)
                        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                        minZoomLevel = 4.0
                        maxZoomLevel = 19.0
                        controller.setZoom(15.5)
                        controller.setCenter(GeoPoint(shopCoord.latitude, shopCoord.longitude))
                        setOnTouchListener { v, event ->
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                                    v.parent?.requestDisallowInterceptTouchEvent(true)
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                                    v.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                            false
                        }

                        val baseLine = Polyline(this).apply {
                            outlinePaint.strokeCap = Paint.Cap.ROUND
                            outlinePaint.strokeJoin = Paint.Join.ROUND
                        }
                        val activeLine = Polyline(this).apply {
                            outlinePaint.strokeCap = Paint.Cap.ROUND
                            outlinePaint.strokeJoin = Paint.Join.ROUND
                        }
                        overlays.add(baseLine)
                        overlays.add(activeLine)

                        val shopM = Marker(this).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) }
                        val homeM = Marker(this).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) }
                        val riderM = Marker(this).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER) }
                        overlays.add(shopM)
                        overlays.add(homeM)
                        overlays.add(riderM)

                        leg2LineRef = baseLine
                        leg1LineRef = activeLine
                        shopMarkerRef = shopM
                        homeMarkerRef = homeM
                        riderMarkerRef = riderM
                        mapRef = this
                        onResume()
                    }
                },
                update = { map ->
                    val shopGeo = GeoPoint(shopCoord.latitude, shopCoord.longitude)
                    val dropGeo = GeoPoint(dropCoord.latitude, dropCoord.longitude)

                    val activeRoad = if (!isMedicinePickedUp) pickupRoadLine else dropRoadLine
                    val tracker = if (activeRoad.size >= 2) RoadRouteTracker(activeRoad) else null

                    // Reset progress smoothly when transitioning from pre-pickup leg -> post-pickup leg
                    if (lastRoadLegPickedUp != isMedicinePickedUp) {
                        activeAnimator?.cancel()
                        lastRoadLegPickedUp = isMedicinePickedUp
                        lastRoadDistMeters = null
                        lastAnimatedGeo = null
                    }

                    // 1. Base route (Shop -> Home). After pickup, shows remaining road ahead (trims trail behind bike!)
                    leg2LineRef?.let { line ->
                        if (isDelivered) {
                            line.setPoints(emptyList())
                        } else if (isMedicinePickedUp) {
                            val remain = if (tracker != null && lastRoadDistMeters != null) {
                                tracker.remainingFrom(lastRoadDistMeters!!)
                            } else {
                                dropRoadLine.ifEmpty { listOf(shopGeo, dropGeo) }
                            }
                            line.setPoints(remain)
                            line.outlinePaint.color = android.graphics.Color.parseColor("#1D4ED8")
                            line.outlinePaint.strokeWidth = 10f
                            line.outlinePaint.pathEffect = null
                        } else {
                            // Preview Shop -> Home calmly while rider goes to shop
                            line.setPoints(dropRoadLine.ifEmpty { listOf(shopGeo, dropGeo) })
                            line.outlinePaint.color = android.graphics.Color.parseColor("#94A3B8")
                            line.outlinePaint.strokeWidth = 7f
                            line.outlinePaint.pathEffect = DashPathEffect(floatArrayOf(16f, 14f), 0f)
                        }
                    }

                    // 2. Pre-pickup active amber line (trims behind scooter as it approaches the shop!)
                    leg1LineRef?.let { line ->
                        if (hasValidRider && !isMedicinePickedUp && !isDelivered) {
                            val startGeo = pickupOriginLocked ?: GeoPoint(currentLocation.latitude, currentLocation.longitude)
                            val remain = if (tracker != null && lastRoadDistMeters != null) {
                                tracker.remainingFrom(lastRoadDistMeters!!)
                            } else {
                                pickupRoadLine.ifEmpty { listOf(startGeo, shopGeo) }
                            }
                            line.setPoints(remain)
                            line.outlinePaint.color = android.graphics.Color.parseColor("#D97706")
                            line.outlinePaint.strokeWidth = 10f
                            line.outlinePaint.pathEffect = DashPathEffect(floatArrayOf(20f, 14f), 0f)
                        } else {
                            line.setPoints(emptyList())
                        }
                    }

                    // 3. Medical Shop marker
                    shopMarkerRef?.let { m ->
                        val label = when {
                            isMedicinePickedUp -> "✓ Shop"
                            isAtShop -> "Shop • Rider Here"
                            else -> targetedPharmacy.name.take(16)
                        }
                        m.position = shopGeo
                        m.icon = createLabeledPinDrawable(
                            context = context,
                            label = label,
                            dotColor = android.graphics.Color.parseColor("#16A34A"),
                            chipBg = android.graphics.Color.parseColor(if (isAtShop) "#FEF3C7" else "#DCFCE7"),
                            chipFg = android.graphics.Color.parseColor(if (isAtShop) "#92400E" else "#166534"),
                            isCross = true
                        )
                    }

                    // 4. Home marker
                    homeMarkerRef?.let { m ->
                        val label = if (isDelivered) "✓ Delivered" else "You • ${destinationArea.take(12)}"
                        m.position = dropGeo
                        m.icon = createLabeledPinDrawable(
                            context = context,
                            label = label,
                            dotColor = android.graphics.Color.parseColor("#DC2626"),
                            chipBg = android.graphics.Color.parseColor("#FEE2E2"),
                            chipFg = android.graphics.Color.parseColor("#991B1B"),
                            isCross = false
                        )
                    }

                    // 5. Bulletproof live rider tracking — smooth rotation, auto-reroute on detours, ZERO freezes!
                    riderMarkerRef?.let { m ->
                        m.setVisible(hasValidRider && !isDelivered)
                        if (hasValidRider && !isDelivered) {
                            val rawTarget = GeoPoint(currentLocation.latitude, currentLocation.longitude)
                            val projectedDist = tracker?.projectDistanceIfClose(rawTarget, maxSnapMeters = 90.0)
                            val activeLine = if (isMedicinePickedUp) leg2LineRef else leg1LineRef

                            if (tracker != null && projectedDist != null) {
                                // Rider is on the planned road -> glide turn-by-turn along vertices & trim trail
                                val prevDist = lastRoadDistMeters
                                if (prevDist == null) {
                                    val (pt, deg) = tracker.pointAndBearingAt(projectedDist)
                                    m.position = pt
                                    m.icon = createRiderArrowDrawable(context, deg, android.graphics.Color.parseColor("#1D4ED8"))
                                    activeLine?.setPoints(tracker.remainingFrom(projectedDist))
                                    lastRoadDistMeters = projectedDist
                                    lastAnimatedGeo = pt
                                    lastBearingDeg = deg
                                } else if (kotlin.math.abs(projectedDist - prevDist) > 4.0) {
                                    // Handles forward progress AND real reversals/U-turns without freezing!
                                    activeAnimator?.cancel()
                                    val startD = prevDist.toFloat()
                                    val endD = projectedDist.toFloat()
                                    val startDeg = lastBearingDeg
                                    val distDelta = kotlin.math.abs(projectedDist - prevDist)
                                    val animDur = when {
                                        distDelta > 150 -> 1000L
                                        distDelta > 60 -> 1300L
                                        else -> 1600L
                                    }
                                    activeAnimator = ValueAnimator.ofFloat(startD, endD).apply {
                                        duration = animDur
                                        interpolator = DecelerateInterpolator()
                                        addUpdateListener { anim ->
                                            val curD = (anim.animatedValue as Float).toDouble()
                                            val (pt, rawDeg) = tracker.pointAndBearingAt(curD)
                                            val targetDeg = if (endD >= startD) rawDeg else (rawDeg + 180f) % 360f
                                            val blendedDeg = (startDeg + shortestAngleDelta(startDeg, targetDeg) * anim.animatedFraction)
                                            m.position = pt
                                            m.icon = createRiderArrowDrawable(context, blendedDeg, android.graphics.Color.parseColor("#1D4ED8"))
                                            activeLine?.setPoints(tracker.remainingFrom(curD))
                                            lastRoadDistMeters = curD
                                            lastAnimatedGeo = pt
                                            lastBearingDeg = blendedDeg
                                            map.invalidate()
                                        }
                                        start()
                                    }
                                }
                            } else {
                                // Rider took a DIFFERENT road / shortcut (> 90m off current route):
                                // 1) Trigger a rate-limited live OSRM reroute (max once per 10s)
                                // 2) ALWAYS move arrow smoothly to real GPS right now — ZERO freeze!
                                val nowMs = System.currentTimeMillis()
                                if (activeRoad.size >= 2 && nowMs - lastRerouteMs >= 10_000L) {
                                    lastRerouteMs = nowMs
                                    rerouteTrigger++
                                }

                                lastRoadDistMeters = null
                                val prev = lastAnimatedGeo
                                if (prev == null) {
                                    m.position = rawTarget
                                    m.icon = createRiderArrowDrawable(context, lastBearingDeg, android.graphics.Color.parseColor("#1D4ED8"))
                                    lastAnimatedGeo = rawTarget
                                } else if (prev.distanceToAsDouble(rawTarget) > 4.0) {
                                    val startDeg = lastBearingDeg
                                    val targetDeg = computeBearingDeg(prev, rawTarget)
                                    val angleDiff = shortestAngleDelta(startDeg, targetDeg)
                                    val jumpDist = prev.distanceToAsDouble(rawTarget)
                                    val animDur = when {
                                        jumpDist > 150 -> 950L
                                        jumpDist > 60 -> 1250L
                                        else -> 1550L
                                    }
                                    activeAnimator?.cancel()
                                    activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                                        duration = animDur
                                        interpolator = DecelerateInterpolator()
                                        addUpdateListener { anim ->
                                            val f = anim.animatedValue as Float
                                            val cur = GeoPoint(
                                                prev.latitude + (rawTarget.latitude - prev.latitude) * f,
                                                prev.longitude + (rawTarget.longitude - prev.longitude) * f
                                            )
                                            val curDeg = startDeg + angleDiff * f
                                            m.position = cur
                                            m.icon = createRiderArrowDrawable(context, curDeg, android.graphics.Color.parseColor("#1D4ED8"))
                                            lastAnimatedGeo = cur
                                            lastBearingDeg = curDeg
                                            map.invalidate()
                                        }
                                        start()
                                    }
                                }
                            }
                        }
                    }

                    if (!initialFitDone) {
                        initialFitDone = true
                        fitCameraToBounds(map)
                    }
                    map.invalidate()
                },
                modifier = Modifier.fillMaxSize()
            )

            // Clean Top Status Pill
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .widthIn(max = 265.dp)
                    .background(Color.White.copy(alpha = 0.96f), RoundedCornerShape(14.dp))
                    .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(pillColor)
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
                        text = topSubtext,
                        fontSize = 10.sp,
                        color = Slate600,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Recenter & Refresh Button
            IconButton(
                onClick = {
                    mapRef?.let { fitCameraToBounds(it) }
                    onRefreshClick()
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(38.dp)
                    .background(Color.White.copy(alpha = 0.96f), CircleShape)
                    .border(1.dp, Color(0xFFE2E8F0), CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Default.MyLocation,
                    contentDescription = "Recenter Map",
                    tint = PrimaryBlue,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // Ultra-clear 3-Stop Strip: Rider -> Medical Shop -> You
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFFF8FAFC))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            MiniCheckpoint(
                label = "Rider",
                statusText = if (isSearchingRider) "Assigning" else "Live GPS",
                done = !isSearchingRider,
                activeColor = PrimaryBlue
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
                    .height(2.dp)
                    .background(if (reachedShop) AccentGreen else Color(0xFFCBD5E1))
            )
            MiniCheckpoint(
                label = "Medical Shop",
                statusText = when {
                    isMedicinePickedUp -> "Picked Up ✓"
                    isAtShop -> "Reached!"
                    else -> "Not yet"
                },
                done = reachedShop,
                activeColor = if (isMedicinePickedUp) AccentGreen else Color(0xFFD97706)
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp)
                    .height(2.dp)
                    .background(if (isDelivered) AccentGreen else if (isMedicinePickedUp) PrimaryBlue else Color(0xFFCBD5E1))
            )
            MiniCheckpoint(
                label = "You",
                statusText = if (isDelivered) "Delivered ✓" else if (isMedicinePickedUp) "~$etaMinutes min" else "Waiting",
                done = isDelivered,
                activeColor = AccentGreen
            )
        }
    }
}

@Composable
private fun MiniCheckpoint(
    label: String,
    statusText: String,
    done: Boolean,
    activeColor: Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(if (done) activeColor else Color(0xFFE2E8F0)),
            contentAlignment = Alignment.Center
        ) {
            if (done) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = Slate800
        )
        Text(
            text = statusText,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (done) activeColor else Slate500
        )
    }
}

private fun initOsmdroid(context: Context) {
    val cfg = Configuration.getInstance()
    cfg.userAgentValue = "QwikMeds24/1.0 (https://qwikmeds24.com)"
    val base = File(context.cacheDir, "osmdroid").apply { mkdirs() }
    cfg.osmdroidBasePath = base
    cfg.osmdroidTileCache = File(base, "tiles").apply { mkdirs() }
}

private suspend fun fetchOsrmPolyline(start: GeoPoint, end: GeoPoint): List<GeoPoint>? =
    withContext(Dispatchers.IO) {
        try {
            val url = URL(
                "https://router.project-osrm.org/route/v1/driving/" +
                    "${start.longitude},${start.latitude};${end.longitude},${end.latitude}" +
                    "?overview=full&geometries=geojson"
            )
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
                setRequestProperty("User-Agent", "QwikMeds24/1.0")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val coords = JSONObject(body)
                .optJSONArray("routes")
                ?.optJSONObject(0)
                ?.optJSONObject("geometry")
                ?.optJSONArray("coordinates")
                ?: return@withContext null
            if (coords.length() < 2) return@withContext null
            buildList {
                for (i in 0 until coords.length()) {
                    val p = coords.optJSONArray(i) ?: continue
                    add(GeoPoint(p.getDouble(1), p.getDouble(0)))
                }
            }
        } catch (_: Exception) {
            null
        }
    }

private class RoadRouteTracker(private val pts: List<GeoPoint>) {
    private val cumDist = DoubleArray(pts.size)
    val totalMeters: Double

    init {
        var acc = 0.0
        for (i in 1 until pts.size) {
            acc += pts[i - 1].distanceToAsDouble(pts[i])
            cumDist[i] = acc
        }
        totalMeters = acc
    }

    fun projectDistanceIfClose(raw: GeoPoint, maxSnapMeters: Double): Double? {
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
                bestAlong = cumDist[i] + (cumDist[i + 1] - cumDist[i]) * t
            }
        }
        return if (bestSnap <= maxSnapMeters) bestAlong else null
    }

    fun pointAndBearingAt(distMeters: Double): Pair<GeoPoint, Float> {
        val d = distMeters.coerceIn(0.0, totalMeters)
        for (i in 1 until pts.size) {
            if (cumDist[i] >= d) {
                val seg = cumDist[i] - cumDist[i - 1]
                val f = if (seg > 0.0) (d - cumDist[i - 1]) / seg else 0.0
                val a = pts[i - 1]
                val b = pts[i]
                val pt = GeoPoint(a.latitude + (b.latitude - a.latitude) * f, a.longitude + (b.longitude - a.longitude) * f)
                return pt to computeBearingDeg(a, b)
            }
        }
        val last = pts.last()
        val prev = pts[pts.size - 2]
        return last to computeBearingDeg(prev, last)
    }

    fun remainingFrom(distMeters: Double): List<GeoPoint> {
        val d = distMeters.coerceIn(0.0, totalMeters)
        val (curPt, _) = pointAndBearingAt(d)
        val out = mutableListOf(curPt)
        for (i in 1 until pts.size) {
            if (cumDist[i] > d) out.add(pts[i])
        }
        if (out.size < 2) out.add(pts.last())
        return out
    }
}

private fun shortestAngleDelta(fromDeg: Float, toDeg: Float): Float {
    var diff = (toDeg - fromDeg) % 360f
    if (diff > 180f) diff -= 360f
    if (diff < -180f) diff += 360f
    return diff
}

private fun computeBearingDeg(from: GeoPoint, to: GeoPoint): Float {
    val lat1 = Math.toRadians(from.latitude)
    val lat2 = Math.toRadians(to.latitude)
    val dLng = Math.toRadians(to.longitude - from.longitude)
    val y = sin(dLng) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLng)
    return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
}

private fun createLabeledPinDrawable(
    context: Context,
    label: String,
    dotColor: Int,
    chipBg: Int,
    chipFg: Int,
    isCross: Boolean
): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = chipFg
        textSize = 10.5f * density
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    val textW = textPaint.measureText(label)
    val chipW = textW + 14f * density
    val chipH = 20f * density
    val dotR = 12f * density
    val gap = 4f * density
    val width = maxOf(chipW + 6f * density, dotR * 2 + 8f * density).toInt()
    val height = (chipH + gap + dotR * 2 + 6f * density).toInt()
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = width / 2f

    // Chip pill
    val chipRect = RectF(cx - chipW / 2f, 2f * density, cx + chipW / 2f, 2f * density + chipH)
    c.drawRoundRect(chipRect, chipH / 2f, chipH / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = chipBg
        setShadowLayer(4f, 0f, 2f, 0x330F172A)
    })
    c.drawRoundRect(chipRect, chipH / 2f, chipH / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = android.graphics.Color.WHITE
    })
    val textY = chipRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
    c.drawText(label, cx, textY, textPaint)

    // Pin dot
    val cy = chipRect.bottom + gap + dotR
    c.drawCircle(cx, cy, dotR + 2f * density, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
    c.drawCircle(cx, cy, dotR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotColor })

    val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    if (isCross) {
        val bar = 2.6f * density
        val len = 6.2f * density
        c.drawRect(cx - bar / 2f, cy - len, cx + bar / 2f, cy + len, iconPaint)
        c.drawRect(cx - len, cy - bar / 2f, cx + len, cy + bar / 2f, iconPaint)
    } else {
        val p = Path().apply {
            moveTo(cx, cy - 6f * density)
            lineTo(cx + 6f * density, cy - 0.5f * density)
            lineTo(cx + 4f * density, cy - 0.5f * density)
            lineTo(cx + 4f * density, cy + 5.5f * density)
            lineTo(cx - 4f * density, cy + 5.5f * density)
            lineTo(cx - 4f * density, cy - 0.5f * density)
            lineTo(cx - 6f * density, cy - 0.5f * density)
            close()
        }
        c.drawPath(p, iconPaint)
    }
    return BitmapDrawable(context.resources, bmp)
}

private fun createRiderArrowDrawable(
    context: Context,
    bearingDeg: Float,
    color: Int
): BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val size = (44f * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f

    // Halo
    c.drawCircle(cx, cy, 20f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0x331D4ED8 })
    // White ring
    c.drawCircle(cx, cy, 14f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = android.graphics.Color.WHITE })
    // Core blue circle
    c.drawCircle(cx, cy, 12f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })

    // Rotated navigation arrow
    c.save()
    c.rotate(bearingDeg, cx, cy)
    val arrow = Path().apply {
        moveTo(cx, cy - 6.8f * d)
        lineTo(cx + 5.5f * d, cy + 5.5f * d)
        lineTo(cx, cy + 2.6f * d)
        lineTo(cx - 5.5f * d, cy + 5.5f * d)
        close()
    }
    c.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = android.graphics.Color.WHITE })
    c.restore()
    return BitmapDrawable(context.resources, bmp)
}



