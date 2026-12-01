package com.example.data.model

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

object SatelliteCatalog {

    val satellites: List<SatelliteInfo> = listOf(
        SatelliteInfo("yahsat_52e", "یاهست (Yahsat 1A)", "Yahsat 1A 52.5°E", 52.5),
        SatelliteInfo("eutelsat_7e", "یوتلست ۷ (Eutelsat 7B)", "Eutelsat 7B/7C 7.0°E", 7.0),
        SatelliteInfo("hotbird_13e", "هاتبرد (Hotbird 13G)", "Hotbird 13.0°E", 13.0),
        SatelliteInfo("turksat_42e", "ترکست (Turksat 42°E)", "Turksat 3A/4A 42.0°E", 42.0),
        SatelliteInfo("badr_26e", "بدر / عربست (Badr 26°E)", "Badr 4/5/6 26.0°E", 26.0),
        SatelliteInfo("nilesat_7w", "نایلست (Nilesat 7°W)", "Nilesat 201 7.0°W", -7.0),
        SatelliteInfo("intelsat_62e", "اینتل‌ست ۶۲ (ایران)", "Intelsat 39 62.0°E", 62.0),
        SatelliteInfo("express_53e", "اکسپرس ۵۳ (Express AM6)", "Express AM6 53.0°E", 53.0),
        SatelliteInfo("azer_46e", "آذراسپیس (Azerspace 46°E)", "Azerspace 1 46.0°E", 46.0)
    )

    val defaultTransponders: List<TransponderItem> = listOf(
        // Yahsat 52.5°E
        TransponderItem(1, "yahsat_52e", 11881, "V", 27500, "5/6", "فرکانس مرجع قوی یاهست"),
        TransponderItem(2, "yahsat_52e", 11766, "V", 27500, "5/6", "پکیج شبکه‌های فارسی"),
        TransponderItem(3, "yahsat_52e", 12073, "V", 27500, "5/6", "شبکه‌های HD یاهست"),
        TransponderItem(4, "yahsat_52e", 11958, "V", 27500, "7/8", "فرکانس دوم تنظیم دیش"),
        // Eutelsat 7°E
        TransponderItem(5, "eutelsat_7e", 11262, "H", 27500, "2/3", "فرکانس مرجع یوتلست"),
        TransponderItem(6, "eutelsat_7e", 11304, "H", 29700, "2/3", "فرکانس HD یوتلست"),
        TransponderItem(7, "eutelsat_7e", 10721, "H", 22000, "3/4", "بیم اصلی"),
        // Hotbird 13°E
        TransponderItem(8, "hotbird_13e", 11054, "H", 27500, "5/6", "فرکانس مرجع هاتبرد"),
        TransponderItem(9, "hotbird_13e", 11566, "H", 29900, "3/4", "فرکانس HD"),
        TransponderItem(10, "hotbird_13e", 12322, "H", 27500, "3/4", "فرکانس پرقدرت"),
        // Turksat 42°E
        TransponderItem(11, "turksat_42e", 11977, "H", 27500, "5/6", "بیم غربی و شرقی"),
        TransponderItem(12, "turksat_42e", 12380, "V", 27500, "3/4", "فرکانس مرجع ترکست"),
        // Badr 26°E
        TransponderItem(13, "badr_26e", 11881, "H", 27500, "3/4", "فوت‌اسپات ایران / بدر"),
        TransponderItem(14, "badr_26e", 12265, "H", 27500, "3/4", "پکیج ورزشی"),
        // Nilesat 7°W
        TransponderItem(15, "nilesat_7w", 11747, "V", 27500, "5/6", "فرکانس مرجع نایلست"),
        TransponderItem(16, "nilesat_7w", 11938, "V", 27500, "5/6", "فرکانس عمومی"),
        // Intelsat 62°E
        TransponderItem(17, "intelsat_62e", 11555, "V", 30000, "3/4", "فرکانس اصلی HD"),
        // Express 53°E
        TransponderItem(18, "express_53e", 12594, "V", 27500, "2/3", "فرکانس همجوار یاهست"),
        // Azerspace 46°E
        TransponderItem(19, "azer_46e", 11175, "H", 27500, "5/6", "فرکانس مرجع آذراسپیس")
    )

    val cities: List<CityLocation> = listOf(
        CityLocation("تهران", 35.6892, 51.3890),
        CityLocation("مشهد", 36.2605, 59.6168),
        CityLocation("اصفهان", 32.6539, 51.6660),
        CityLocation("شیراز", 29.5926, 52.5836),
        CityLocation("تبریز", 38.0962, 46.2738),
        CityLocation("اهواز", 31.3183, 48.6706),
        CityLocation("کرمانشاه", 34.3142, 47.0650),
        CityLocation("رشت", 37.2808, 49.5832),
        CityLocation("بندرعباس", 27.1832, 56.2666),
        CityLocation("دبی", 25.2048, 55.2708),
        CityLocation("استانبول", 41.0082, 28.9784)
    )

    /**
     * Calculates real geostationary satellite Azimuth (true north), Elevation, and LNB Skew.
     */
    fun calculateAlignment(
        userLatDeg: Double,
        userLonDeg: Double,
        satLonDeg: Double
    ): DishAlignmentAngles {
        val latRad = userLatDeg * PI / 180.0
        val deltaLonRad = (satLonDeg - userLonDeg) * PI / 180.0

        // Geostationary orbit ratio: R_earth / R_geo ≈ 0.15127
        val geoRatio = 0.15127
        val cosLat = cos(latRad)
        val sinLat = sin(latRad)
        val cosDelta = cos(deltaLonRad)
        val sinDelta = sin(deltaLonRad)

        // Azimuth from North clockwise
        val azRad = atan2(tan(deltaLonRad), sinLat)
        var azDeg = (azRad * 180.0 / PI) + 180.0
        azDeg = ((azDeg % 360.0) + 360.0) % 360.0

        // Elevation angle
        val cosPsi = cosLat * cosDelta
        val elRad = atan((cosPsi - geoRatio) / sqrt((1.0 - cosPsi * cosPsi).coerceAtLeast(1e-9)))
        val elDeg = elRad * 180.0 / PI

        // LNB Skew (clockwise looking into dish / counter-clockwise facing satellite)
        val skewRad = atan2(-sinDelta, tan(latRad))
        val skewDeg = skewRad * 180.0 / PI

        return DishAlignmentAngles(
            azimuthTrueDeg = azDeg,
            elevationDeg = elDeg,
            lnbSkewDeg = skewDeg
        )
    }
}
