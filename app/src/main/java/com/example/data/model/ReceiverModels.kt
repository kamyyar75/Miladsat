package com.example.data.model

enum class ReceiverProtocol(
    val displayNameFa: String,
    val defaultPort: Int,
    val defaultStreamPort: Int,
    val descriptionFa: String
) {
    AUTO_DETECT(
        displayNameFa = "تشخیص خودکار (همه رسیورها)",
        defaultPort = 20000,
        defaultStreamPort = 554,
        descriptionFa = "تست خودکار مدیااستار، استارمکس، استارست، انیگما۲، سانپلاس و RTSP"
    ),
    GMSCREEN_TCP(
        displayNameFa = "G-MScreen (مدیااستار / استارمکس / سانپلاس)",
        defaultPort = 20000,
        defaultStreamPort = 554,
        descriptionFa = "پروتکل سوکت TCP پورت ۲۰۰۰۰ برای رسیورهای ALi / Sunplus / GX"
    ),
    ENIGMA2_OPENWEBIF(
        displayNameFa = "Enigma2 / OpenWebif",
        defaultPort = 80,
        defaultStreamPort = 8001,
        descriptionFa = "پروتکل HTTP API برای رسیورهای لینوکسی و انیگما۲"
    ),
    DIRECT_STREAM(
        displayNameFa = "جریان مستقیم RTSP / HTTP / M3U",
        defaultPort = 8080,
        defaultStreamPort = 554,
        descriptionFa = "پخش مستقیم لینک استریم یا لیست M3U بدون نیاز به ریموت سوکت"
    )
}

enum class BufferProfile(
    val titleFa: String,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferAfterRebufferMs: Int
) {
    ANTI_FREEZE(
        titleFa = "ضد قطع و وصلی (پایدار - ۶ث)",
        minBufferMs = 6000,
        maxBufferMs = 24000,
        bufferForPlaybackMs = 1500,
        bufferAfterRebufferMs = 3000
    ),
    BALANCED(
        titleFa = "متعادل (۳ث)",
        minBufferMs = 3000,
        maxBufferMs = 12000,
        bufferForPlaybackMs = 1000,
        bufferAfterRebufferMs = 2000
    ),
    LOW_LATENCY(
        titleFa = "کم‌تاخیر (پخش آنی)",
        minBufferMs = 1500,
        maxBufferMs = 5000,
        bufferForPlaybackMs = 500,
        bufferAfterRebufferMs = 1000
    )
}

enum class RemoteKey(val labelFa: String) {
    POWER("پاور"),
    MUTE("بی‌صدا"),
    UP("بالا"),
    DOWN("پایین"),
    LEFT("چپ"),
    RIGHT("راست"),
    OK("تایید"),
    MENU("منو"),
    EXIT("خروج"),
    INFO("اطلاعات"),
    EPG("جدول"),
    FAV("علاقه"),
    SAT("ماهواره"),
    AUDIO("صدا"),
    SUBTITLE("زیرنویس"),
    RECALL("برگشت"),
    TV_RADIO("TV/R"),
    VOL_UP("صدا +"),
    VOL_DOWN("صدا -"),
    CH_UP("شبکه +"),
    CH_DOWN("شبکه -"),
    PLAY_PAUSE("پخش/مکث"),
    STOP("توقف"),
    REWIND("عقب"),
    FAST_FORWARD("جلو"),
    RECORD("ضبط"),
    RED("قرمز"),
    GREEN("سبز"),
    YELLOW("زرد"),
    BLUE("آبی"),
    NUM_0("0"),
    NUM_1("1"),
    NUM_2("2"),
    NUM_3("3"),
    NUM_4("4"),
    NUM_5("5"),
    NUM_6("6"),
    NUM_7("7"),
    NUM_8("8"),
    NUM_9("9")
}

data class ReceiverProfile(
    val id: Long = 0,
    val name: String,
    val ipAddress: String,
    val controlPort: Int,
    val streamPort: Int,
    val protocol: ReceiverProtocol,
    val streamUrlOverride: String = "",
    val lastConnectedAt: Long = 0L
)

data class ChannelItem(
    val id: String,
    val number: Int,
    val name: String,
    val satellite: String = "",
    val transponder: String = "",
    val streamUrl: String = "",
    val serviceRef: String = "",
    val isHd: Boolean = false,
    val isScrambled: Boolean = false,
    val isFavorite: Boolean = false,
    val isRadio: Boolean = false
)

data class SignalTelemetry(
    val strengthPercent: Int = 0,
    val qualityPercent: Int = 0,
    val snrDb: Float = 0f,
    val agcDbm: Int = -95,
    val ber: Int = 0,
    val isLocked: Boolean = false,
    val activeSatellite: String = "",
    val activeTransponder: String = "",
    val activeChannelName: String = "",
    val timestampMs: Long = 0L
)

data class CurrentChannelInfo(
    val programId: String = "",
    val number: Int = 0,
    val name: String = "",
    val satellite: String = "",
    val transponder: String = "",
    val streamUrl: String = ""
)

data class DiscoveredDevice(
    val ipAddress: String,
    val openPort: Int,
    val guessedProtocol: ReceiverProtocol,
    val latencyMs: Long,
    val hostLabel: String
)

sealed interface ConnectionStatus {
    data object Disconnected : ConnectionStatus
    data class Connecting(val targetName: String) : ConnectionStatus
    data class Connected(
        val receiver: ReceiverProfile,
        val modelInfo: String = "",
        val pingMs: Long = 0L
    ) : ConnectionStatus
    data class Error(val messageFa: String) : ConnectionStatus
}

data class SatelliteInfo(
    val id: String,
    val nameFa: String,
    val nameEn: String,
    val orbitalDegreesEast: Double, // negative for West
    val defaultLnbFreqMhz: Int = 9750
)

data class TransponderItem(
    val id: Long = 0,
    val satelliteId: String,
    val frequencyMhz: Int,
    val polarization: String, // "V" or "H"
    val symbolRateKbps: Int,
    val fec: String = "3/4",
    val noteFa: String = "",
    val isCustom: Boolean = false
) {
    val formatted: String
        get() = "$frequencyMhz $polarization $symbolRateKbps"
}

data class CityLocation(
    val nameFa: String,
    val latitude: Double,
    val longitude: Double
)

data class DishAlignmentAngles(
    val azimuthTrueDeg: Double,
    val elevationDeg: Double,
    val lnbSkewDeg: Double
)
