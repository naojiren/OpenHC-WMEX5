package io.github.gcbond.openhc.core.session

import io.github.gcbond.openhc.core.common.MalformedMessageException
import io.github.gcbond.openhc.core.common.codec.JsonCodec
import io.github.gcbond.openhc.core.dmsdp.DmsdpEvent
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** One fresh turn-by-turn snapshot from the phone. */
class NavigationGuidance(
    val distanceMeters: Int?,
    val road: String,
    val turnCode: Int?,
    val turnImage: ByteArray?,
    val laneCodes: List<Int>,
    val waitingForInstruction: Boolean = false,
)

enum class NavigationInputStatus { REQUESTING, NO_REPLY, NOT_SHARED, WAITING_FOR_GUIDANCE, UNREADABLE, RECEIVING, CLOSED }

/** HiCar application metadata (514/517) over the authenticated DMSDP control connection. */
internal class NavigationMetadata(private val modelId: String, private val darkMode: Boolean) {
    private var requested = false
    private var modeAnnounced = false
    private var projectionStarted = false
    private var allowed: Boolean? = null
    private var firstPayloadNoted = false
    private var pendingPayload: JsonObject? = null
    var status: NavigationInputStatus? = null
        private set
    var nextTickAtMillis: Long? = null
        private set
    private var retried = false
    private var hasGuidance = false

    fun announceMode(send: (Int, ByteArray) -> Unit) {
        if (modeAnnounced) return
        modeAnnounced = true
        send(DAY_NIGHT, json { put("dayNightMode", if (darkMode) "night" else "day") })
    }

    fun request(nowMillis: Long, send: (Int, ByteArray) -> Unit): Boolean {
        if (requested) return false
        requested = true
        announceMode(send)
        status = NavigationInputStatus.REQUESTING
        nextTickAtMillis = nowMillis + REPLY_WAIT_MS
        requestAbility(send)
        return true
    }

    private fun requestAbility(send: (Int, ByteArray) -> Unit) {
        send(ABILITY, json {
            put("RequestAAData", 4)
            put("RequestCaller", modelId)
        })
    }

    fun onProjectionStarted(nowMillis: Long) {
        if (projectionStarted) return
        projectionStarted = true
        if (requested && allowed == null && !retried) nextTickAtMillis = nowMillis + REPLY_WAIT_MS
    }

    fun onTick(
        nowMillis: Long,
        send: (Int, ByteArray) -> Unit,
        update: (NavigationGuidance?) -> Unit,
        diagnostic: (String) -> Unit,
    ) {
        val deadline = nextTickAtMillis ?: return
        if (nowMillis < deadline) return
        if (hasGuidance) {
            clear(update)
            status = NavigationInputStatus.WAITING_FOR_GUIDANCE
        } else if (retried) {
            nextTickAtMillis = null
            pendingPayload = null
            status = NavigationInputStatus.NO_REPLY
            diagnostic("手机未回应仪表导航请求（514）")
        } else {
            retried = true
            nextTickAtMillis = nowMillis + REPLY_WAIT_MS
            requestAbility(send)
            diagnostic("再次请求仪表导航元数据（514）")
        }
    }

    fun onChannelClosed(update: (NavigationGuidance?) -> Unit, diagnostic: (String) -> Unit) {
        nextTickAtMillis = null
        pendingPayload = null
        clear(update)
        if (requested) {
            allowed = false
            status = NavigationInputStatus.CLOSED
            diagnostic("HiCar 设备控制通道已关闭，仪表导航订阅结束")
        }
    }

    fun receive(
        event: DmsdpEvent.UnhandledDeviceData,
        nowMillis: Long,
        send: (Int, ByteArray) -> Unit,
        update: (NavigationGuidance?) -> Unit,
        diagnostic: (String) -> Unit,
    ): Boolean {
        if (event.type == MESSAGE && event.module == MODULE && requested) {
            diagnostic("收到 HiCar 消息元数据（531），导航授权由手机设置决定")
            return true
        }
        if (event.type != ABILITY && event.type != NAVIGATION) return false
        // These records can contain personal route details. Keep payloads out of diagnostics.
        if (event.module != MODULE || !requested) {
            diagnostic("忽略未订阅的 HiCar 导航元数据（module=${event.module}，type=${event.type}）")
            return true
        }
        val body = try {
            JsonCodec.parseObject(
                event.data.toString(Charsets.UTF_8).trimEnd { it == '\u0000' || it.isWhitespace() }.removePrefix("\uFEFF"),
                "HiCar 导航元数据",
            )
        } catch (_: MalformedMessageException) {
            if (event.type == NAVIGATION && allowed == true) {
                if (!hasGuidance) status = NavigationInputStatus.UNREADABLE
                acknowledge(false, send)
            }
            diagnostic("HiCar 导航元数据格式无效（${event.type}）")
            return true
        }
        if (event.type == ABILITY) {
            val capability = (body["ResponseAAData"] as? JsonObject)?.field("NAVIGATION")?.booleanOrNull
            if (capability != null) {
                allowed = capability
                if (!hasGuidance) nextTickAtMillis = null
                diagnostic(if (capability) "手机已开放仪表导航元数据" else "手机未开放仪表导航元数据")
                val waiting = pendingPayload
                pendingPayload = null
                if (capability) {
                    if (status != NavigationInputStatus.RECEIVING) status = NavigationInputStatus.WAITING_FOR_GUIDANCE
                    if (waiting != null) receiveGuidance(waiting, nowMillis, send, update, diagnostic)
                } else {
                    status = NavigationInputStatus.NOT_SHARED
                    clear(update)
                }
            } else {
                diagnostic("HiCar 514 应答缺少 NAVIGATION 状态")
            }
            return true
        }
        if (!firstPayloadNoted) {
            firstPayloadNoted = true
            diagnostic("收到 HiCar 导航数据（517），授权状态：${when (allowed) {
                true -> "已允许"
                false -> "未开放"
                null -> "无 514 应答"
            }}")
        }
        when (allowed) {
            true -> receiveGuidance(body, nowMillis, send, update, diagnostic)
            false -> Unit
            null -> if (status == NavigationInputStatus.REQUESTING) {
                val type = body.field("type")?.content
                pendingPayload = body.takeIf { type == "create" || type == "update" }
            }
        }
        return true
    }

    private fun receiveGuidance(
        body: JsonObject,
        nowMillis: Long,
        send: (Int, ByteArray) -> Unit,
        update: (NavigationGuidance?) -> Unit,
        diagnostic: (String) -> Unit,
    ) {
        val state = body.field("type")?.content
        when (state) {
            "remove" -> {
                clear(update)
                status = NavigationInputStatus.WAITING_FOR_GUIDANCE
                acknowledge(true, send)
            }
            "create", "update" -> {
                val data = body["navData"] as? JsonObject
                if (data == null && !hasGuidance) status = NavigationInputStatus.UNREADABLE
                val guidance = data?.let(::guidance)
                if (guidance != null || (data != null && (state == "create" || !hasGuidance))) {
                    if (guidance != null && status != NavigationInputStatus.RECEIVING) {
                        status = NavigationInputStatus.RECEIVING
                        diagnostic("收到 HiCar 仪表导航指引（517）")
                    }
                    if (guidance == null) status = NavigationInputStatus.WAITING_FOR_GUIDANCE
                    hasGuidance = true
                    // Expire the session state too, so a recreated activity cannot redisplay stale directions.
                    nextTickAtMillis = nowMillis + GUIDANCE_TIMEOUT_MS
                    update(guidance ?: NavigationGuidance(null, "", null, null, emptyList(), waitingForInstruction = true))
                }
                acknowledge(data != null, send)
            }
            else -> acknowledge(false, send)
        }
    }

    private fun clear(update: (NavigationGuidance?) -> Unit) {
        if (!hasGuidance) return
        nextTickAtMillis = null
        hasGuidance = false
        update(null)
    }

    private fun guidance(data: JsonObject): NavigationGuidance? {
        val distance = data.field("Distance")?.intOrNull?.takeIf { it >= 0 }
        val road = (data.field("RoadName")?.takeIf { it.isString }?.content.orEmpty())
            .filterNot { it.isISOControl() }.trim().take(80)
        val turn = data.field("NaviTurnMode")?.content?.toIntOrNull(16)?.takeIf { it in 1 until 0x03E7 }
        val lanes = data.field("TrafficLane")?.content.orEmpty().let { raw ->
            if (raw.length !in 4..32 || raw.length % 4 != 0) emptyList()
            else raw.chunked(4).mapNotNull { it.toIntOrNull(16)?.takeIf { code -> code in 1 until 0x03E7 } }
                .takeIf { it.size == raw.length / 4 }.orEmpty()
        }
        val image = when (val icon = data["NavTurnImage"]) {
            is JsonArray -> imageBytes(icon)
            is JsonPrimitive -> icon.takeIf { it.isString }?.content?.let(::decodeImage)
            else -> null
        }
        if (distance == null && road.isEmpty() && turn == null && image == null && lanes.isEmpty()) return null
        return NavigationGuidance(distance, road, turn, image, lanes)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun decodeImage(encoded: String): ByteArray? {
        if (encoded.length !in 1..MAX_IMAGE_BYTES * 4 / 3) return null
        return try {
            Base64.Default.decode(encoded).takeIf { it.size in 1..MAX_IMAGE_BYTES }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun imageBytes(image: JsonArray): ByteArray? {
        if (image.size !in 1..MAX_IMAGE_BYTES) return null
        val bytes = ByteArray(image.size)
        for ((i, element) in image.withIndex()) {
            val value = (element as? JsonPrimitive)?.intOrNull?.takeIf { it in -128..255 } ?: return null
            bytes[i] = value.toByte()
        }
        return bytes
    }

    private fun acknowledge(ok: Boolean, send: (Int, ByteArray) -> Unit) {
        send(NAVIGATION, json {
            put("NavigationDataResp", buildJsonObject { put("RespCode", if (ok) 100000 else 100001) })
        })
    }

    private fun JsonObject.field(key: String) = this[key] as? JsonPrimitive

    private fun json(body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        JsonCodec.encodeToUtf8(buildJsonObject(body))

    companion object {
        // App control types such as 504/505 use this module on the existing receiver.
        const val MODULE = 1L
        private const val DAY_NIGHT = 501
        private const val ABILITY = 514
        private const val NAVIGATION = 517
        private const val MESSAGE = 531
        private const val REPLY_WAIT_MS = 4_000L
        private const val GUIDANCE_TIMEOUT_MS = 15_000L
        private const val MAX_IMAGE_BYTES = 48_000
    }
}
