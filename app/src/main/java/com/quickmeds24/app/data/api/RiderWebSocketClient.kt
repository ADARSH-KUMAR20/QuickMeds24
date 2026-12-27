package com.quickmeds24.app.data.api

import android.util.Log
import com.quickmeds24.app.data.local.TokenManager
import io.socket.client.IO
import io.socket.client.Socket
import org.json.JSONObject
import java.net.URI

data class RiderSocketEvent(
    val orderId: String,
    val statusName: String?,
    val stage: String?,
    val riderName: String?,
    val riderPhone: String?,
    val vehicleNumber: String?,
    val courierName: String?,
    val lat: Double?,
    val lng: Double?,
    val pickupOtp: String?,
    val dropOtp: String?,
    val mode: String?,
    val updatedAt: String?
)

/**
 * Lightweight Socket.IO v4 listener for a single order room (`order:{orderId}`).
 * Zero HTTP polling: stays completely idle until EC2 pushes `rider.updated`
 * when Shiprocket delivers a webhook or poll update.
 */
class RiderWebSocketClient {
    private val tag = "RiderWS"
    @Volatile private var socket: Socket? = null
    @Volatile private var subscribedOrderId: String? = null

    fun connect(
        orderId: String,
        onRiderUpdated: (RiderSocketEvent) -> Unit,
        onReconnected: () -> Unit
    ) {
        disconnect()
        val token = TokenManager.accessToken?.takeIf { it.isNotBlank() } ?: run {
            Log.w(tag, "No access token; skipping WebSocket connect")
            return
        }
        subscribedOrderId = orderId

        try {
            val baseUrl = ApiConfig.apiBaseUrl.trimEnd('/')
            val opts = IO.Options().apply {
                transports = arrayOf("websocket", "polling")
                reconnection = true
                reconnectionAttempts = Int.MAX_VALUE
                reconnectionDelay = 2000L
                reconnectionDelayMax = 10000L
                auth = mapOf("token" to token)
            }
            val s = IO.socket(URI.create(baseUrl), opts)
            var isFirstConnect = true

            s.on(Socket.EVENT_CONNECT) {
                Log.i(tag, "Connected; subscribing order=$orderId")
                val payload = JSONObject().put("orderId", orderId)
                s.emit("order.subscribe", payload)
                if (!isFirstConnect) {
                    onReconnected()
                }
                isFirstConnect = false
            }

            s.on("rider.updated") { args ->
                val raw = args.firstOrNull() ?: return@on
                val obj = when (raw) {
                    is JSONObject -> raw
                    is String -> try { JSONObject(raw) } catch (_: Exception) { return@on }
                    else -> return@on
                }
                val evtOrderId = obj.optString("orderId", orderId)
                if (evtOrderId.isNotBlank() && evtOrderId != orderId) return@on

                val lat = if (obj.has("lat") && !obj.isNull("lat")) obj.optDouble("lat").takeIf { it.isFinite() } else null
                val lng = if (obj.has("lng") && !obj.isNull("lng")) obj.optDouble("lng").takeIf { it.isFinite() } else null

                onRiderUpdated(
                    RiderSocketEvent(
                        orderId = evtOrderId,
                        statusName = obj.optString("statusName", "").ifBlank { null },
                        stage = obj.optString("stage", "").ifBlank { null },
                        riderName = obj.optString("riderName", "").ifBlank { null },
                        riderPhone = obj.optString("riderPhone", "").ifBlank { null },
                        vehicleNumber = obj.optString("vehicleNumber", "").ifBlank { null },
                        courierName = obj.optString("courierName", "").ifBlank { null },
                        lat = lat,
                        lng = lng,
                        pickupOtp = obj.optString("pickupOtp", "").ifBlank { null },
                        dropOtp = obj.optString("dropOtp", "").ifBlank { null },
                        mode = obj.optString("mode", "").ifBlank { null },
                        updatedAt = obj.optString("updatedAt", "").ifBlank { null }
                    )
                )
            }

            s.on(Socket.EVENT_CONNECT_ERROR) { args ->
                Log.w(tag, "WS connect error: ${args.firstOrNull()}")
            }

            socket = s
            s.connect()
        } catch (e: Exception) {
            Log.e(tag, "Failed to open Rider WebSocket: ${e.message}", e)
        }
    }

    fun disconnect() {
        val old = socket
        socket = null
        subscribedOrderId = null
        if (old != null) {
            try {
                old.off()
                old.disconnect()
                old.close()
            } catch (_: Exception) {
            }
        }
    }
}

