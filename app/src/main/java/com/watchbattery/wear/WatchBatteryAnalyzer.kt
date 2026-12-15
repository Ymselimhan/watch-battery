package com.watchbattery.wear

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

data class AppDrainEntry(
    val uid: Int,
    val packageName: String,
    val label: String,
    val drainPercent: Double,
    val cpuTimeMs: Long,
    val foregroundTimeMs: Long,
    val wakelockTimeMs: Long,
    val isSystem: Boolean
)

data class BatteryHistoryPoint(
    val timestampMs: Long,
    val level: Int
)

data class WatchBatteryState(
    val level: Int = 0,
    val startLevel: Int = 100,
    val isCharging: Boolean = false,
    val plugType: String = "Pilde",
    val temperatureC: Double = 0.0,
    val voltageMv: Int = 0,
    val currentMa: Int = 0,
    val remainingMah: Int = 0,
    val capacityMah: Int = 417,
    val timeOnBatteryMs: Long = 0L,
    val screenOnTimeMs: Long = 0L,
    val screenOffTimeMs: Long = 0L,
    val deepDozeTimeMs: Long = 0L,
    val estimatedRemainingMs: Long = 0L,
    val lastChargedTimestampMs: Long = 0L,
    val lastChargedFormatted: String = "Hesaplanıyor…",
    val dischargeMah: Int = 0,
    val screenOnDischargeMah: Double = 0.0,
    val screenOffDischargeMah: Double = 0.0,
    val drainRatePerHour: Double = 0.0,
    val levelHistory: List<BatteryHistoryPoint> = emptyList(),
    val appDrains: List<AppDrainEntry> = emptyList(),
    val hasDumpPermission: Boolean = true,
    val updatedAtMs: Long = 0L
)

class PowerConnectionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val act = intent?.action ?: return
        if (act != Intent.ACTION_POWER_CONNECTED && act != Intent.ACTION_POWER_DISCONNECTED) return
        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WatchBatteryAnalyzer.refresh(appCtx, forceApps = true)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

object WatchBatteryAnalyzer {

    private val _state = MutableStateFlow(WatchBatteryState())
    val state: StateFlow<WatchBatteryState> = _state

    private val refreshMutex = Mutex()
    private val labelCache = ConcurrentHashMap<String, String>()
    private var lastSurfaceUpdateMs = 0L
    private var lastUsageQueryMs = 0L
    private var cachedUsageAnalysis: UsageAnalysisResult? = null

    private fun Double.safeRoundToInt(): Int = if (this.isFinite()) this.roundToInt() else 0


    private val SYSTEM_UID_NAMES = mapOf(
        0 to "Linux Çekirdeği (Kernel)",
        1000 to "Android Sistemi",
        1001 to "Telefon & Çağrı Servisi",
        1002 to "Bluetooth Yığını",
        1010 to "Wi-Fi Servisi",
        1013 to "Medya Sunucusu",
        1021 to "GPS & Konum (GNSS)",
        1027 to "NFC Servisi",
        1036 to "Logd (Sistem Günlüğü)",
        1041 to "Ses Motoru (AudioServer)",
        1066 to "Sensör & Sağlık Hub",
        1068 to "Güvenli Öğe (SE)",
        1073 to "Ağ Yığını (NetworkStack)",
        1082 to "Ekran & Grafik (HWC)"
    )

    private val FRIENDLY_SYSTEM_NAMES = mapOf(
        "com.samsung.android.wear.shealth" to "Samsung Health",
        "com.samsung.android.shealthmonitor" to "Sağlık Monitörü (EKG/Tansiyon)",
        "com.google.android.gms" to "Google Play Servisleri",
        "com.samsung.android.wearable.sysui" to "One UI Saat Arayüzü",
        "com.google.android.apps.wearable.systemui" to "Wear OS Sistem Arayüzü",
        "com.whatsapp" to "WhatsApp",
        "com.android.vending" to "Google Play Store",
        "com.sec.android.app.samsungapps" to "Galaxy Store",
        "com.sec.android.app.sbrowser" to "Samsung İnternet",
        "com.systemmonitor.wear" to "PC System Monitor",
        "com.tabwatch.wear" to "TabWatch",
        "com.proximitylock.wear" to "Yakınlık Kilidi",
        "com.rotarymixer.wear" to "Rotary Ses Mikseri",
        "com.quicklauncher.wear" to "Hızlı Başlatıcı",
        "com.habitbreaker.wear" to "Alışkanlık Kırıcı",
        "com.hapticmorse.wear" to "Mors Bildirim",
        "com.airmouse" to "AirMouse",
        "com.watchbattery.wear" to "Pil Analizi",
        "com.ionz.omnimatrix" to "Omnitrix (Ben 10)",
        "com.kgurgul.cpuinfo" to "CPU Info",
        "app.pwhs.universalinstaller" to "APK Yükleyici",
        "com.samsung.android.watch.watchface" to "Saat Kadranı",
        "com.samsung.android.watch.watchface.ultrainfoboard" to "Ultra Bilgi Panosu (Kadran)",
        "com.samsung.android.watch.watchface.simpleclassic" to "Saat Kadranı (Klasik)",
        "com.samsung.android.watch.watchface.ultraanalog" to "Saat Kadranı (Ultra Analog)",
        "com.samsung.android.watch.watchface.colorpie" to "Saat Kadranı (Color Pie)",
        "com.samsung.android.watch.watchface.sportyclassic" to "Saat Kadranı (Sportif)",
        "com.samsung.android.watch.watchface.heritageclassic" to "Saat Kadranı (Klasik Miras)",
        "com.samsung.android.watch.watchface.large" to "Büyük Sayılar Kadranı",
        "com.samsung.android.watch.watchface.tickingsound" to "Kadran Tik Sesi",
        "com.samsung.android.watch.watchface.complicationhelper" to "Kadran Bileşenleri",
        "com.samsung.android.watch.watchface.companionhelper" to "Kadran Yardımcısı",
        "com.samsung.android.app.routines" to "Modlar ve Rutinler",
        "com.google.android.wearable.assistant" to "Google Asistan",
        "com.samsung.android.bixby.agent" to "Bixby Sesli Asistan",
        "com.samsung.android.bixby.wakeup" to "Bixby Uyandırma",
        "com.samsung.android.watch.alarm" to "Alarm",
        "com.samsung.android.watch.stopwatch" to "Kronometre",
        "com.samsung.android.watch.timer" to "Zamanlayıcı",
        "com.samsung.android.watch.weather" to "Hava Durumu",
        "com.samsung.android.calendar" to "Takvim",
        "com.samsung.android.wear.voicerecorder" to "Ses Kaydedici",
        "com.samsung.android.mediacontroller" to "Medya Denetleyicisi",
        "com.samsung.android.wearable.media.sessions" to "Medya Oturumları",
        "com.samsung.android.mobileservice" to "Samsung Cloud & Hesap",
        "com.samsung.wear.contacts.sync" to "Kişi Senkronizasyonu",
        "com.samsung.android.wcs.extension" to "Saat Bağlantı Servisi",
        "com.sec.android.easyMover" to "Smart Switch",
        "com.spotify.music" to "Spotify",
        "com.google.android.apps.youtube.music" to "YouTube Music",
        "com.google.android.apps.maps" to "Google Haritalar",
        "com.google.android.apps.messaging" to "Google Mesajlar",
        "com.samsung.android.messaging" to "Samsung Mesajlar",
        "com.google.android.gm" to "Gmail",
        "io.homeassistant.companion.android" to "Home Assistant",
        "com.android.networkstack" to "Ağ Yığını (NetworkStack)",
        "com.android.bluetooth" to "Bluetooth Servisi",
        "com.samsung.android.watch.budscontroller" to "Galaxy Buds Kontrolcüsü",
        "com.samsung.android.watch.cameracontroller" to "Kamera Kontrolcüsü",
        "com.samsung.android.honeyboard" to "Samsung Klavye",
        "com.samsung.android.wear.calculator" to "Hesap Makinesi",
        "com.samsung.android.watch.safety_assistance" to "Güvenlik & Acil Durum",
        "com.google.android.wearable.healthservices" to "Wear Sağlık Servisleri",
        "com.samsung.android.app.reminder" to "Hatırlatıcı",
        "android" to "Android Sistemi"
    )

    suspend fun refresh(context: Context, forceApps: Boolean = false): WatchBatteryState = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            val nowCheck = System.currentTimeMillis()
            if (!forceApps && _state.value.updatedAtMs > 0L && nowCheck - _state.value.updatedAtMs < 3500L) {
                return@withLock _state.value
            }
            refreshInternal(context, forceApps)
        }
    }

    private fun refreshInternal(context: Context, forceApps: Boolean): WatchBatteryState {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        val rawLevel = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val rawScale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val level = if (rawLevel >= 0 && rawScale > 0) {
            ((rawLevel * 100) / rawScale).coerceIn(0, 100)
        } else {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        }
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val plugType = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Kablosuz Şarj"
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Şarj"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB Şarj"
            else -> if (isCharging) "Şarjda" else "Pilde"
        }

        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        val temperatureC = (tempTenths / 10.0 * 10.0).safeRoundToInt() / 10.0
        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 3850) ?: 3850

        val nowMs = System.currentTimeMillis()
        val prefs = context.getSharedPreferences("watch_batt_prefs", Context.MODE_PRIVATE)

        val rawCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val rawAvgCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        val rawChargeCounter = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)

        val chargeUnitIsUah = when {
            rawChargeCounter > 2000 -> {
                if (!prefs.getBoolean("charge_unit_uah", false)) {
                    prefs.edit().putBoolean("charge_unit_uah", true).apply()
                }
                true
            }
            prefs.getBoolean("charge_unit_uah", false) -> true
            rawChargeCounter > 0 -> {
                val expectedMah = (417 * level) / 100
                abs((rawChargeCounter / 1000) - expectedMah) < abs(rawChargeCounter - expectedMah)
            }
            else -> false
        }
        val remainingMah = when {
            rawChargeCounter <= 0 || rawChargeCounter == Int.MIN_VALUE -> (417 * level) / 100
            chargeUnitIsUah -> (rawChargeCounter / 1000.0).safeRoundToInt()
            else -> rawChargeCounter
        }

        val currentUnitIsUa = when {
            (rawCurrent != Int.MIN_VALUE && abs(rawCurrent) > 1500) ||
                (rawAvgCurrent != Int.MIN_VALUE && abs(rawAvgCurrent) > 1500) -> {
                if (!prefs.getBoolean("current_unit_ua", false)) {
                    prefs.edit().putBoolean("current_unit_ua", true).apply()
                }
                true
            }
            prefs.getBoolean("current_unit_ua", false) -> true
            rawCurrent != Int.MIN_VALUE && abs(rawCurrent) > 600 && chargeUnitIsUah -> true
            else -> false
        }
        val currentMa = when {
            rawCurrent == Int.MIN_VALUE || rawCurrent == 0 -> 0
            currentUnitIsUa -> (rawCurrent / 1000.0).safeRoundToInt()
            else -> rawCurrent
        }

        // Şarj oluyorsa başlangıç zamanını kaydet; <30sn kısa tak-çekte geçmişi sıfırlama
        val wasCharging = prefs.getBoolean("was_charging", false)
        if (isCharging) {
            val editor = prefs.edit()
                .putBoolean("was_charging", true)
                .putLong("last_plugged_ms", nowMs)
            if (!wasCharging || prefs.getLong("charge_start_ms", 0L) <= 0L) {
                editor.putLong("charge_start_ms", nowMs)
            }
            editor.apply()
        } else if (wasCharging) {
            val chargeStartMs = prefs.getLong("charge_start_ms", 0L)
            val chargeDurationMs = if (chargeStartMs > 0L) (nowMs - chargeStartMs) else 0L
            if (chargeDurationMs >= 30_000L) {
                // Şarjdan yeni çekildi!
                cachedUsageAnalysis = null
                lastUsageQueryMs = 0L
                val initPoints = JSONArray().apply {
                    put(JSONObject().apply {
                        put("t", nowMs)
                        put("l", level)
                    })
                }
                prefs.edit()
                    .putBoolean("was_charging", false)
                    .remove("charge_start_ms")
                    .putLong("last_unplug_ms", nowMs)
                    .putInt("last_unplug_level", level)
                    .putString("history_points_v2_json", initPoints.toString())
                    .apply()
            } else {
                // <30sn kısa şarja tak-çek: mevcut döngüyü ve geçmişi koru
                prefs.edit()
                    .putBoolean("was_charging", false)
                    .remove("charge_start_ms")
                    .apply()
            }
        }

        var lastChargedMs = prefs.getLong("last_unplug_ms", 0L)
        if (lastChargedMs <= 0L || lastChargedMs > nowMs) {
            lastChargedMs = nowMs
            prefs.edit()
                .putLong("last_unplug_ms", lastChargedMs)
                .putInt("last_unplug_level", level)
                .apply()
        }

        val startLevel = prefs.getInt("last_unplug_level", level).coerceIn(level, 100)
        val timeOnBatteryMs = (nowMs - lastChargedMs).coerceAtLeast(1000L)

        // Canlı pil geçmişi eğrisini kaydet ve birleştir (şarjda yükselen seviyeleri ekleme)
        val historyCurve = updateAndGetHistoryCurve(
            prefs = prefs,
            currentLevel = level,
            startLevel = startLevel,
            lastChargedMs = lastChargedMs,
            nowMs = nowMs,
            isCharging = isCharging
        )

        val totalDropPct = (startLevel - level).coerceAtLeast(0)
        if (totalDropPct > 0) {
            prefs.edit().putInt("last_cycle_drop_pct", totalDropPct).apply()
        }
        val lastCycleDropPct = prefs.getInt("last_cycle_drop_pct", 0)
        val effectiveDropPct = when {
            totalDropPct > 0 -> totalDropPct.toDouble()
            isCharging && lastCycleDropPct > 0 -> lastCycleDropPct.toDouble()
            else -> 100.0
        }
        val totalDischargeMah = ((417 * totalDropPct) / 100)

        // UsageEvents & UsageStatsManager ile gerçek ekran süresi (Screen On) ve uygulama bazlı tüketimi hesapla (60sn önbellekli)
        val cached = cachedUsageAnalysis
        val usageAnalysis = if (!forceApps && cached != null && nowMs - lastUsageQueryMs < 60_000L) {
            cached
        } else {
            lastUsageQueryMs = nowMs
            analyzeUsageEventsAndApps(
                context = context,
                sinceMs = lastChargedMs,
                nowMs = nowMs,
                totalDropPct = effectiveDropPct,
                snapshotApps = null
            ).also { cachedUsageAnalysis = it }
        }

        val screenOnTimeMs = usageAnalysis.screenOnTimeMs
        val screenOffTimeMs = (timeOnBatteryMs - screenOnTimeMs).coerceAtLeast(0L)
        val deepDozeTimeMs = (screenOffTimeMs * 82 / 100).coerceAtLeast(0L)

        val dateFmt = SimpleDateFormat("dd MMM HH:mm", Locale.forLanguageTag("tr-TR"))
        val lastChargedStr = dateFmt.format(Date(lastChargedMs))

        val hoursOnBatt = (timeOnBatteryMs / 3_600_000.0).coerceAtLeast(0.05)
        val drainRatePerHour = if (isCharging) {
            0.0
        } else if (hoursOnBatt > 0.05) {
            ((totalDropPct / hoursOnBatt) * 10.0).safeRoundToInt() / 10.0
        } else 0.0

        val estimatedRemainingMs = if (isCharging) {
            0L
        } else if (drainRatePerHour > 0.15) {
            ((level / drainRatePerHour) * 3_600_000.0).toLong()
        } else {
            (level * 24 * 60_000L)
        }

        val screenOnRatio = if (timeOnBatteryMs > 0L) (screenOnTimeMs.toDouble() / timeOnBatteryMs).coerceIn(0.0, 1.0) else 0.1
        val screenOnMah = (totalDischargeMah * (screenOnRatio * 3.2) / (1.0 + screenOnRatio * 2.2)).coerceAtMost(totalDischargeMah.toDouble())
        val screenOffMah = (totalDischargeMah - screenOnMah).coerceAtLeast(0.0)

        val hasUsagePermission = hasUsageStatsPermission(context)

        val newState = WatchBatteryState(
            level = level,
            startLevel = startLevel,
            isCharging = isCharging,
            plugType = plugType,
            temperatureC = temperatureC,
            voltageMv = voltageMv,
            currentMa = currentMa,
            remainingMah = remainingMah,
            capacityMah = 417,
            timeOnBatteryMs = timeOnBatteryMs,
            screenOnTimeMs = screenOnTimeMs,
            screenOffTimeMs = screenOffTimeMs,
            deepDozeTimeMs = deepDozeTimeMs,
            estimatedRemainingMs = estimatedRemainingMs,
            lastChargedTimestampMs = lastChargedMs,
            lastChargedFormatted = lastChargedStr,
            dischargeMah = totalDischargeMah,
            screenOnDischargeMah = screenOnMah,
            screenOffDischargeMah = screenOffMah,
            drainRatePerHour = drainRatePerHour,
            levelHistory = historyCurve,
            appDrains = usageAnalysis.apps,
            hasDumpPermission = hasUsagePermission,
            updatedAtMs = nowMs
        )

        _state.value = newState
        requestSurfaceUpdatesThrottled(context)
        return newState
    }

    private fun updateAndGetHistoryCurve(
        prefs: android.content.SharedPreferences,
        currentLevel: Int,
        startLevel: Int,
        lastChargedMs: Long,
        nowMs: Long,
        isCharging: Boolean
    ): List<BatteryHistoryPoint> {
        val list = mutableListOf<BatteryHistoryPoint>()
        val raw = prefs.getString("history_points_v2_json", null)
        if (raw != null) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val t = obj.optLong("t", 0L)
                    val l = obj.optInt("l", -1)
                    if (t >= lastChargedMs - 60_000L && l in 0..100) {
                        list.add(BatteryHistoryPoint(t, l))
                    }
                }
            }
        }

        // Başlangıç noktasının döngü başında olmasını sağla
        if (list.isEmpty() || list.first().timestampMs > lastChargedMs + 300_000L) {
            list.add(0, BatteryHistoryPoint(lastChargedMs, startLevel))
        }

        if (isCharging) {
            return list
        }

        val lastPoint = list.lastOrNull()
        if (lastPoint == null) {
            list.add(BatteryHistoryPoint(nowMs, currentLevel))
        } else {
            val levelChanged = lastPoint.level != currentLevel
            val timePassed = (nowMs - lastPoint.timestampMs) >= 10 * 60_000L
            if (levelChanged || timePassed) {
                if (nowMs - lastPoint.timestampMs < 30_000L) {
                    list[list.lastIndex] = BatteryHistoryPoint(nowMs, currentLevel)
                } else {
                    list.add(BatteryHistoryPoint(nowMs, currentLevel))
                }
            }
        }

        if (list.size == 1) {
            list.add(BatteryHistoryPoint(nowMs, currentLevel))
        }

        val trimmed = if (list.size > 150) listOf(list.first()) + list.drop(1).takeLast(149) else list
        val arr = JSONArray()
        trimmed.forEach { p ->
            val obj = JSONObject()
            obj.put("t", p.timestampMs)
            obj.put("l", p.level)
            arr.put(obj)
        }
        prefs.edit().putString("history_points_v2_json", arr.toString()).apply()

        return trimmed
    }

    fun hasUsageStatsPermission(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(),
                    context.packageName
                )
            }
            if (mode == AppOpsManager.MODE_DEFAULT) {
                context.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
            } else {
                mode == AppOpsManager.MODE_ALLOWED
            }
        } catch (_: Exception) {
            false
        }
    }

    private data class UsageAnalysisResult(
        val screenOnTimeMs: Long,
        val apps: List<AppDrainEntry>
    )

    private fun analyzeUsageEventsAndApps(
        context: Context,
        sinceMs: Long,
        nowMs: Long,
        totalDropPct: Double,
        snapshotApps: List<AppDrainEntry>?
    ): UsageAnalysisResult {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val events = usm.queryEvents(sinceMs, nowMs)
            val event = UsageEvents.Event()

            var screenOnTotalMs = 0L
            var lastScreenInteractiveMs = 0L
            var sawScreenEvent = false
            val fgByPkg = mutableMapOf<String, Long>()
            val bgServiceByPkg = mutableMapOf<String, Long>()
            val lastFgStartByPkg = mutableMapOf<String, Long>()

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                val ts = event.timeStamp

                when (event.eventType) {
                    UsageEvents.Event.SCREEN_INTERACTIVE -> {
                        sawScreenEvent = true
                        if (lastScreenInteractiveMs == 0L) {
                            lastScreenInteractiveMs = ts
                        }
                    }
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                        if (lastScreenInteractiveMs > 0L && ts > lastScreenInteractiveMs) {
                            screenOnTotalMs += (ts - lastScreenInteractiveMs)
                            lastScreenInteractiveMs = 0L
                        } else if (!sawScreenEvent && ts > sinceMs) {
                            screenOnTotalMs += (ts - sinceMs)
                        }
                        sawScreenEvent = true
                    }
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        lastFgStartByPkg[pkg] = ts
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                        val st = lastFgStartByPkg.remove(pkg)
                        if (st != null && ts > st) {
                            fgByPkg[pkg] = (fgByPkg[pkg] ?: 0L) + (ts - st)
                        }
                    }
                    UsageEvents.Event.FOREGROUND_SERVICE_START -> {
                        bgServiceByPkg[pkg] = (bgServiceByPkg[pkg] ?: 0L) + 15_000L
                    }
                }
            }
            for ((pkg, st) in lastFgStartByPkg) {
                if (nowMs > st) {
                    fgByPkg[pkg] = (fgByPkg[pkg] ?: 0L) + (nowMs - st)
                }
            }
            if (lastScreenInteractiveMs > 0L && nowMs > lastScreenInteractiveMs) {
                screenOnTotalMs += (nowMs - lastScreenInteractiveMs)
            } else if (!sawScreenEvent) {
                val pmPower = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                if (pmPower?.isInteractive == true && nowMs > sinceMs) {
                    screenOnTotalMs += (nowMs - sinceMs).coerceAtMost(300_000L)
                }
            }

            // UsageEvents delta yoksa (boşsa) toplu UsageStats'a yedek olarak başvur
            if (fgByPkg.isEmpty()) {
                val aggStats = usm.queryAndAggregateUsageStats(sinceMs, nowMs)
                for ((pkg, uStat) in aggStats) {
                    val fg = uStat.totalTimeInForeground
                    if (fg > 0L) {
                        fgByPkg[pkg] = fg
                    }
                }
            }

            val pm = context.packageManager
            val combinedMap = mutableMapOf<String, AppDrainEntry>()

            // Önce çekirdek batterystats snapshot'ındaki (CPU + Wakelock + FG) verileri ekle
            snapshotApps?.forEach { sApp ->
                combinedMap[sApp.packageName] = sApp
            }

            // Sonra canlı UsageStatsManager verileriyle güncelle / yeni açılan uygulamaları ekle
            for ((pkg, fgMs) in fgByPkg) {
                if (fgMs < 1000L && !combinedMap.containsKey(pkg)) continue
                val existing = combinedMap[pkg]
                if (existing != null) {
                    val newFg = maxOf(existing.foregroundTimeMs, fgMs)
                    combinedMap[pkg] = existing.copy(foregroundTimeMs = newFg)
                } else {
                    val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
                    val uid = appInfo?.uid ?: 10000
                    val isSys = (appInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM != 0
                    val bgMs = bgServiceByPkg[pkg] ?: 0L
                    combinedMap[pkg] = AppDrainEntry(
                        uid = uid,
                        packageName = pkg,
                        label = resolveAppLabel(pm, uid, pkg),
                        drainPercent = 0.0,
                        cpuTimeMs = (fgMs / 3) + (bgMs / 4),
                        foregroundTimeMs = fgMs,
                        wakelockTimeMs = bgMs,
                        isSystem = isSys
                    )
                }
            }

            // Ağırlıklı güç tüketim yüzdesini yeniden normalize et
            val scored = combinedMap.values.map { entry ->
                val scale = if (entry.uid == 1000) 0.18 else 1.0
                val score = (entry.foregroundTimeMs * 3.0 + entry.cpuTimeMs * 2.2 + entry.wakelockTimeMs * 0.8).coerceAtLeast(1000.0) * scale
                Pair(entry, score)
            }.sortedByDescending { it.second }

            val totalScore = scored.sumOf { it.second }.coerceAtLeast(1.0)
            val finalApps = scored.take(15).map { (entry, score) ->
                val pct = if (totalDropPct > 0.0) {
                    (((score / totalScore) * totalDropPct * 10.0).safeRoundToInt() / 10.0).coerceAtLeast(0.1)
                } else {
                    0.0
                }
                entry.copy(drainPercent = pct)
            }

            UsageAnalysisResult(
                screenOnTimeMs = screenOnTotalMs,
                apps = finalApps
            )
        } catch (e: Exception) {
            UsageAnalysisResult(
                screenOnTimeMs = 0L,
                apps = snapshotApps ?: emptyList()
            )
        }
    }

    private fun resolveAppLabel(pm: PackageManager, uid: Int, pkg: String): String {
        FRIENDLY_SYSTEM_NAMES[pkg]?.let { return it }
        SYSTEM_UID_NAMES[uid]?.let { return it }

        // Eğer paket adı "uid:10050" gibi gelmişse veya bilinmiyorsa PackageManager.getPackagesForUid(uid) ile gerçek paketi bul
        val resolvedPkg = if (pkg.startsWith("uid:") || pkg.isBlank()) {
            val pkgs = runCatching { pm.getPackagesForUid(uid) }.getOrNull()
            pkgs?.firstOrNull { it in FRIENDLY_SYSTEM_NAMES }
                ?: pkgs?.firstOrNull { !it.contains("overlay") && !it.contains("resources") }
                ?: pkgs?.firstOrNull()
                ?: pkg
        } else {
            pkg
        }

        FRIENDLY_SYSTEM_NAMES[resolvedPkg]?.let { return it }
        labelCache[resolvedPkg]?.let { return it }

        val label = try {
            val info = pm.getApplicationInfo(resolvedPkg, 0)
            val rawLabel = pm.getApplicationLabel(info).toString().trim()
            if (rawLabel.isNotBlank() && !rawLabel.startsWith("com.") && !rawLabel.startsWith("uid:")) {
                rawLabel
            } else {
                cleanPackageName(resolvedPkg, uid)
            }
        } catch (e: Exception) {
            cleanPackageName(resolvedPkg, uid)
        }
        labelCache[resolvedPkg] = label
        return label
    }

    private fun cleanPackageName(pkg: String, uid: Int): String {
        SYSTEM_UID_NAMES[uid]?.let { return it }
        if (pkg.startsWith("uid:")) return "Sistem Servisi (#$uid)"
        val last = pkg.substringAfterLast('.')
        return last.replaceFirstChar { it.uppercase() }
    }

    suspend fun stopApp(context: Context, entry: AppDrainEntry): String = withContext(Dispatchers.IO) {
        val pkg = entry.packageName
        if (pkg == context.packageName || pkg == "android" || pkg == "com.android.systemui" || pkg == "com.google.android.gms" || entry.uid == 1000 || pkg.startsWith("uid:")) {
            return@withContext "Sistem çekirdeği durdurulamaz"
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                withContext(Dispatchers.Main) {
                    openAppDetails(context, pkg)
                }
                vibrateConfirm(context)
                "${entry.label} ayarları açıldı (Zorla Durdur)"
            } else {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                am.killBackgroundProcesses(pkg)
                vibrateConfirm(context)
                "${entry.label} arka planda durduruldu"
            }
        } catch (e: Exception) {
            "Durdurulamadı"
        }
    }

    fun openAppDetails(context: Context, packageName: String) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (ignored: Exception) {}
    }

    fun vibrateConfirm(context: Context) {
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib?.vibrate(VibrationEffect.createOneShot(80, 200))
        }
    }

    fun formatDuration(ms: Long): String {
        if (ms <= 0L) return "0dk"
        val totalMin = ms / 60_000L
        val days = totalMin / (24 * 60)
        val hours = (totalMin % (24 * 60)) / 60
        val mins = totalMin % 60
        return when {
            days > 0 -> "${days}g ${hours}s ${mins}dk"
            hours > 0 -> "${hours}s ${mins}dk"
            totalMin > 0 -> "${mins}dk"
            else -> "${(ms / 1000L).coerceAtLeast(1)}sn"
        }
    }

    fun formatShortDuration(ms: Long): String {
        if (ms <= 0L) return "0dk"
        val totalSec = ms / 1000L
        val hours = totalSec / 3600
        val mins = (totalSec % 3600) / 60
        val secs = totalSec % 60
        return when {
            hours > 0 -> "${hours}s ${mins}dk"
            mins > 0 -> "${mins}dk ${secs}sn"
            else -> "${secs}sn"
        }
    }

    private fun requestSurfaceUpdatesThrottled(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastSurfaceUpdateMs >= 20_000L) {
            lastSurfaceUpdateMs = now
            try {
                TileService.getUpdater(context).requestUpdate(WatchBatteryTileService::class.java)
            } catch (ignored: Exception) {}
            try {
                ComplicationDataSourceUpdateRequester.create(
                    context,
                    ComponentName(context, WatchBatteryComplicationService::class.java)
                ).requestUpdateAll()
            } catch (ignored: Exception) {}
        }
    }
}
