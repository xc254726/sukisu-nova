package com.sukisu.nova.data.repository

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit
import com.sukisu.nova.ksuApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * 卡密（授权）状态。
 *
 * [activated] 只表示「本地记录 + 上次服务端校验通过」，真正的判定永远以服务端
 * /api/verify 的结果为准，本地缓存只是为了让页面打开时不闪。
 */
data class LicenseState(
    val code: String = "",
    val activated: Boolean = false,
    val expireAt: Long = 0L,
    val days: Int = 0,
    val device: String = "",
    val message: String = "",
    val needPay: Boolean = false,
    val payUrl: String = "",
    /** 服务端一次都没连上时为 false，用来区分「卡密错了」和「网络不通」。 */
    val reachable: Boolean = true,
) {
    val remainingDays: Int
        get() = if (expireAt <= 0L) -1
        else (((expireAt - System.currentTimeMillis()) / 86_400_000L).toInt()).coerceAtLeast(0)

    val expired: Boolean
        get() = expireAt > 0L && System.currentTimeMillis() > expireAt
}

/**
 * 卡密服务客户端。
 *
 * 服务端就是那个 Cloudflare Worker（sbkey），客户端只需要三个接口：
 *   POST /api/activate   首次绑定设备
 *   POST /api/verify     每次打开核对
 *   POST /api/heartbeat  保活（这里只在页面停留时用，不做后台常驻）
 *
 * 域名做了一主一备：主域 404/超时就换备用域，避免换域名后又得重新发版。
 */
class LicenseRepository(
    context: Context,
    private val client: OkHttpClient = ksuApp.okhttpClient,
) {
    private companion object {
        private const val PREFS = "chen_license"
        private const val KEY_CODE = "code"
        private const val KEY_EXPIRE = "expire_at"
        private const val KEY_DAYS = "days"
        private const val KEY_DEVICE = "device"
        private const val KEY_MESSAGE = "message"
        private const val KEY_ACTIVATED = "activated"
        private const val KEY_PAY_URL = "pay_url"

        private val BASES = listOf("https://sbmh.my", "https://sbkey.dpdns.org")
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile
    private var cachedDeviceId: String? = null

    /** 设备指纹：ANDROID_ID + 包名做 SHA-256，取前 32 位，够唯一且不可逆。 */
    fun deviceId(): String {
        cachedDeviceId?.let { return it }
        val androidId = runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val seed = androidId + "|" + appContext.packageName
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
        val hex = digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }.uppercase(Locale.US).take(32)
        cachedDeviceId = hex
        return hex
    }

    fun load(): LicenseState {
        val expire = prefs.getLong(KEY_EXPIRE, 0L)
        return LicenseState(
            code = prefs.getString(KEY_CODE, "").orEmpty(),
            activated = prefs.getBoolean(KEY_ACTIVATED, false),
            expireAt = expire,
            days = prefs.getInt(KEY_DAYS, 0),
            device = prefs.getString(KEY_DEVICE, "").orEmpty(),
            message = prefs.getString(KEY_MESSAGE, "").orEmpty(),
            payUrl = prefs.getString(KEY_PAY_URL, "").orEmpty(),
        )
    }

    /** 清掉本地记录（服务器上的绑定不动，换卡密时用）。 */
    fun clear() {
        prefs.edit { clear() }
    }

    suspend fun activate(code: String): LicenseState = call("/api/activate", code)

    suspend fun verify(code: String): LicenseState = call("/api/verify", code)

    suspend fun heartbeat(code: String): LicenseState = call("/api/heartbeat", code)

    private suspend fun call(path: String, code: String): LicenseState = withContext(Dispatchers.IO) {
        val normalized = code.trim()
        if (normalized.isEmpty()) {
            return@withContext LicenseState(message = "先填卡密")
        }

        val body = buildJsonObject {
            put("code", normalized)
            put("device_id", deviceId())
            put("device", deviceId())
            put("model", Build.MODEL.orEmpty())
            put("device_model", Build.MODEL.orEmpty())
            put("brand", Build.BRAND.orEmpty())
            put("manufacturer", Build.BRAND.orEmpty())
        }.toString()

        var text: String? = null
        for (base in BASES) {
            text = postJson(base + path, body)
            if (text != null) break
        }
        if (text == null) {
            return@withContext load().copy(message = "连不上卡密服务器，检查一下网络", reachable = false)
        }

        val parsed = parse(text, normalized)
        persist(parsed)
        parsed
    }

    private fun postJson(url: String, body: String): String? = runCatching {
        val request = Request.Builder()
            .url(url)
            .post(body.toRequestBody(JSON_MEDIA))
            .header("user-agent", "chen-manager/" + Build.MODEL.orEmpty())
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else response.body?.string()
        }
    }.getOrNull()

    private fun parse(raw: String, code: String): LicenseState {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return load().copy(message = "服务器返回看不懂，稍后再试", reachable = false)

        val status = root["code"]?.jsonPrimitive?.intOrNull ?: -1
        val msg = root["msg"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val data = root["data"] as? JsonObject

        val expire = parseIso(data?.get("expire_at")?.jsonPrimitive?.contentOrNull)
        val days = data?.get("days")?.jsonPrimitive?.intOrNull ?: 0
        val device = data?.get("device")?.jsonPrimitive?.contentOrNull.orEmpty()
        val needPay = data?.get("need_pay")?.jsonPrimitive?.booleanOrNull == true
        val payUrl = data?.get("pay_url")?.jsonPrimitive?.contentOrNull.orEmpty()

        return LicenseState(
            code = code,
            activated = status == 0,
            expireAt = expire,
            days = days,
            device = device.ifEmpty { if (status == 0) deviceId() else "" },
            message = msg.ifEmpty { if (status == 0) "验证通过" else "验证失败" },
            needPay = needPay,
            payUrl = payUrl,
        )
    }

    private fun persist(state: LicenseState) {
        prefs.edit {
            putString(KEY_CODE, state.code)
            putBoolean(KEY_ACTIVATED, state.activated)
            putLong(KEY_EXPIRE, state.expireAt)
            putInt(KEY_DAYS, state.days)
            putString(KEY_DEVICE, state.device)
            putString(KEY_MESSAGE, state.message)
            putString(KEY_PAY_URL, state.payUrl)
        }
    }

    /** 服务端给的是 ISO8601（2026-01-01T00:00:00.000Z），minSdk 24 不能直接用 Instant。 */
    private fun parseIso(value: String?): Long {
        val text = value?.trim().orEmpty()
        if (text.isEmpty() || text == "null") return 0L
        val cleaned = text.removeSuffix("Z")
        val pattern = if (cleaned.contains('.')) "yyyy-MM-dd'T'HH:mm:ss.SSS" else "yyyy-MM-dd'T'HH:mm:ss"
        return runCatching {
            SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(cleaned)?.time ?: 0L
        }.getOrDefault(0L)
    }
}
