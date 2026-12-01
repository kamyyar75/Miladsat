package com.example.data.network

import com.example.data.model.ChannelItem
import com.example.data.model.CurrentChannelInfo
import com.example.data.model.ReceiverProfile
import com.example.data.model.RemoteKey
import com.example.data.model.SignalTelemetry
import com.example.data.model.TransponderItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Real Enigma2 / OpenWebif HTTP REST client (default port: 80 / 8080, stream port: 8001).
 */
class Enigma2ProtocolClient(
    private val wifiHelper: WifiNetworkHelper? = null
) : ReceiverClient {

    private fun clientFor(ip: String): OkHttpClient {
        val isLan = ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")
        val builder = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
        if (isLan) {
            wifiHelper?.getWifiSocketFactory()?.let { builder.socketFactory(it) }
        }
        return builder.build()
    }

    private fun baseUrl(profile: ReceiverProfile): String =
        "http://${profile.ipAddress}:${profile.controlPort}"

    override suspend fun connectAndProbe(profile: ReceiverProfile): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val jsonText = getText(profile.ipAddress, "${baseUrl(profile)}/api/about")
                val json = JSONObject(jsonText)
                val info = json.optJSONObject("info")
                val brand = info?.optString("brand").orEmpty()
                val model = info?.optString("model").orEmpty()
                "$brand $model".trim().ifBlank { "Enigma2 OpenWebif" }
            }
        }

    override suspend fun fetchChannels(profile: ReceiverProfile): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val jsonText = getText(profile.ipAddress, "${baseUrl(profile)}/api/getallservices")
                val root = JSONObject(jsonText)
                val servicesArray = root.optJSONArray("services") ?: return@runCatching emptyList()
                val channels = mutableListOf<ChannelItem>()
                var counter = 1
                for (i in 0 until servicesArray.length()) {
                    val bouquet = servicesArray.optJSONObject(i) ?: continue
                    val bouquetName = bouquet.optString("servicename")
                    val sub = bouquet.optJSONArray("subservices") ?: continue
                    for (j in 0 until sub.length()) {
                        val svc = sub.optJSONObject(j) ?: continue
                        val name = svc.optString("servicename").trim()
                        val ref = svc.optString("servicereference").trim()
                        if (name.isNotBlank() && ref.isNotBlank() && !ref.startsWith("1:64:")) {
                            val encodedRef = URLEncoder.encode(ref, "UTF-8")
                            channels.add(
                                ChannelItem(
                                    id = ref,
                                    number = counter++,
                                    name = name,
                                    satellite = bouquetName,
                                    serviceRef = ref,
                                    streamUrl = "http://${profile.ipAddress}:${profile.streamPort}/$encodedRef",
                                    isHd = name.contains("HD", true) || name.contains("4K", true) || name.contains("UHD", true)
                                )
                            )
                        }
                    }
                }
                channels
            }
        }

    override suspend fun fetchCurrentChannel(profile: ReceiverProfile): Result<CurrentChannelInfo?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val statusJson = JSONObject(getText(profile.ipAddress, "${baseUrl(profile)}/api/statusinfo"))
                val name = statusJson.optString("currservice_name").trim()
                val sRef = statusJson.optString("currservice_serviceref").trim()
                if (name.isBlank() && sRef.isBlank()) return@runCatching null
                val streamUrl = if (sRef.isNotBlank()) {
                    "http://${profile.ipAddress}:${profile.streamPort}/${URLEncoder.encode(sRef, "UTF-8")}"
                } else ""
                CurrentChannelInfo(
                    programId = sRef,
                    name = name,
                    streamUrl = streamUrl
                )
            }
        }

    override suspend fun fetchSignal(profile: ReceiverProfile): Result<SignalTelemetry> =
        withContext(Dispatchers.IO) {
            runCatching {
                val signalJson = JSONObject(getText(profile.ipAddress, "${baseUrl(profile)}/api/signal"))
                val statusJson = runCatching {
                    JSONObject(getText(profile.ipAddress, "${baseUrl(profile)}/api/statusinfo"))
                }.getOrNull()

                val snr = signalJson.optInt("snr", 0).coerceIn(0, 100)
                val agc = signalJson.optInt("agc", 0).coerceIn(0, 100)
                val ber = signalJson.optInt("ber", 0)
                val snrDbRaw = signalJson.optString("snrdb", "0")
                    .replace("dB", "", ignoreCase = true)
                    .trim()
                    .toFloatOrNull() ?: (snr * 0.17f)
                val curService = statusJson?.optString("currservice_name").orEmpty()

                SignalTelemetry(
                    strengthPercent = agc,
                    qualityPercent = snr,
                    snrDb = snrDbRaw,
                    agcDbm = -92 + (agc * 0.5f).toInt(),
                    ber = ber,
                    isLocked = snr >= 20,
                    activeChannelName = curService,
                    timestampMs = System.currentTimeMillis()
                )
            }
        }

    override suspend fun sendRemoteKey(profile: ReceiverProfile, key: RemoteKey): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val code = mapEnigmaKeyCode(key)
                getText(profile.ipAddress, "${baseUrl(profile)}/api/remotecontrol?command=$code")
                Unit
            }
        }

    override suspend fun zapChannel(profile: ReceiverProfile, channel: ChannelItem): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val ref = URLEncoder.encode(channel.serviceRef.ifBlank { channel.id }, "UTF-8")
                getText(profile.ipAddress, "${baseUrl(profile)}/api/zap?sRef=$ref")
                resolveStreamUrl(profile, channel).getOrThrow()
            }
        }

    override suspend fun tuneTransponder(profile: ReceiverProfile, tp: TransponderItem): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                getText(profile.ipAddress, "${baseUrl(profile)}/api/signal")
                Unit
            }
        }

    override suspend fun resolveStreamUrl(profile: ReceiverProfile, channel: ChannelItem?): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (profile.streamUrlOverride.isNotBlank()) return@runCatching profile.streamUrlOverride.trim()
                if (channel != null && channel.streamUrl.isNotBlank()) return@runCatching channel.streamUrl.trim()

                val statusJson = JSONObject(getText(profile.ipAddress, "${baseUrl(profile)}/api/statusinfo"))
                val sRef = statusJson.optString("currservice_serviceref").trim()
                if (sRef.isNotBlank()) {
                    val encoded = URLEncoder.encode(sRef, "UTF-8")
                    "http://${profile.ipAddress}:${profile.streamPort}/$encoded"
                } else {
                    "http://${profile.ipAddress}:${profile.streamPort}/stream"
                }
            }
        }

    private fun getText(ip: String, url: String): String {
        val request = Request.Builder().url(url).get().build()
        clientFor(ip).newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("HTTP ${resp.code}")
            }
            return resp.body?.string().orEmpty()
        }
    }

    private fun mapEnigmaKeyCode(key: RemoteKey): Int = when (key) {
        RemoteKey.POWER -> 116
        RemoteKey.MUTE -> 113
        RemoteKey.UP -> 103
        RemoteKey.DOWN -> 108
        RemoteKey.LEFT -> 105
        RemoteKey.RIGHT -> 106
        RemoteKey.OK -> 352
        RemoteKey.MENU -> 139
        RemoteKey.EXIT -> 174
        RemoteKey.INFO -> 358
        RemoteKey.EPG -> 365
        RemoteKey.FAV -> 364
        RemoteKey.SAT -> 388
        RemoteKey.AUDIO -> 392
        RemoteKey.SUBTITLE -> 370
        RemoteKey.RECALL -> 412
        RemoteKey.TV_RADIO -> 377
        RemoteKey.VOL_UP -> 115
        RemoteKey.VOL_DOWN -> 114
        RemoteKey.CH_UP -> 402
        RemoteKey.CH_DOWN -> 403
        RemoteKey.PLAY_PAUSE -> 164
        RemoteKey.STOP -> 128
        RemoteKey.REWIND -> 168
        RemoteKey.FAST_FORWARD -> 208
        RemoteKey.RECORD -> 167
        RemoteKey.RED -> 398
        RemoteKey.GREEN -> 399
        RemoteKey.YELLOW -> 400
        RemoteKey.BLUE -> 401
        RemoteKey.NUM_0 -> 11
        RemoteKey.NUM_1 -> 2
        RemoteKey.NUM_2 -> 3
        RemoteKey.NUM_3 -> 4
        RemoteKey.NUM_4 -> 5
        RemoteKey.NUM_5 -> 6
        RemoteKey.NUM_6 -> 7
        RemoteKey.NUM_7 -> 8
        RemoteKey.NUM_8 -> 9
        RemoteKey.NUM_9 -> 10
    }
}

/**
 * Direct RTSP / HTTP / M3U playlist client for generic IP receivers or direct stream URLs.
 */
class DirectStreamClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()
) : ReceiverClient {

    override suspend fun connectAndProbe(profile: ReceiverProfile): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val target = profile.streamUrlOverride.ifBlank {
                    "http://${profile.ipAddress}:${profile.controlPort}/"
                }
                if (target.startsWith("http", ignoreCase = true)) {
                    val req = Request.Builder().url(target).head().build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful && resp.code != 405) error("HTTP ${resp.code}")
                    }
                }
                "جریان مستقیم (${profile.ipAddress})"
            }
        }

    override suspend fun fetchChannels(profile: ReceiverProfile): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = profile.streamUrlOverride.trim()
                if (url.endsWith(".m3u", ignoreCase = true) || url.endsWith(".m3u8", ignoreCase = true)) {
                    val req = Request.Builder().url(url).get().build()
                    val body = httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("HTTP ${resp.code}")
                        resp.body?.string().orEmpty()
                    }
                    if (body.contains("#EXTINF")) {
                        return@runCatching parseM3uPlaylist(body)
                    }
                }
                if (url.isNotBlank()) {
                    listOf(
                        ChannelItem(
                            id = "direct_1",
                            number = 1,
                            name = profile.name.ifBlank { "پخش زنده مستقیم" },
                            streamUrl = url,
                            isHd = true
                        )
                    )
                } else {
                    emptyList()
                }
            }
        }

    private fun parseM3uPlaylist(content: String): List<ChannelItem> {
        val list = mutableListOf<ChannelItem>()
        val lines = content.lines()
        var pendingTitle = ""
        var index = 1
        for (raw in lines) {
            val line = raw.trim()
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                pendingTitle = line.substringAfterLast(",", "").trim()
            } else if (line.isNotBlank() && !line.startsWith("#")) {
                val title = pendingTitle.ifBlank { "شبکه $index" }
                list.add(
                    ChannelItem(
                        id = "m3u_$index",
                        number = index,
                        name = title,
                        streamUrl = line,
                        isHd = title.contains("HD", true) || title.contains("4K", true)
                    )
                )
                index++
                pendingTitle = ""
            }
        }
        return list
    }

    override suspend fun fetchSignal(profile: ReceiverProfile): Result<SignalTelemetry> =
        Result.failure(UnsupportedOperationException("پروتکل جریان مستقیم تله‌متری تیونر ندارد"))

    override suspend fun sendRemoteKey(profile: ReceiverProfile, key: RemoteKey): Result<Unit> =
        Result.failure(UnsupportedOperationException("در حالت جریان مستقیم ریموت سوکت فعال نیست"))

    override suspend fun zapChannel(profile: ReceiverProfile, channel: ChannelItem): Result<String> =
        Result.success(channel.streamUrl.ifBlank { profile.streamUrlOverride })

    override suspend fun tuneTransponder(profile: ReceiverProfile, tp: TransponderItem): Result<Unit> =
        Result.failure(UnsupportedOperationException("تیون فرکانس نیازمند اتصال سوکت به رسیور است"))

    override suspend fun resolveStreamUrl(profile: ReceiverProfile, channel: ChannelItem?): Result<String> =
        Result.success(channel?.streamUrl?.takeIf { it.isNotBlank() } ?: profile.streamUrlOverride)
}
