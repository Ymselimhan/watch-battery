package com.watchbattery.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        BatteryOngoingService.startIfEnabled(this)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    WatchBatteryAnalyzer.refresh(applicationContext)
                    delay(15000L)
                }
            }
        }

        setContent {
            MaterialTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    WatchBatteryApp()
                }
            }
        }
    }
}

@Composable
fun WatchBatteryApp() {
    val pagerState = rememberPagerState(pageCount = { 3 })
    val st by WatchBatteryAnalyzer.state.collectAsState()

    Box(modifier = Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            when (page) {
                0 -> BatteryOverviewPage(st)
                1 -> BatteryCurveAndTimesPage(st)
                2 -> AppDrainAndKillerPage(st)
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            repeat(3) { index ->
                Box(
                    modifier = Modifier
                        .width(if (pagerState.currentPage == index) 10.dp else 4.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(if (pagerState.currentPage == index) Color.White else Color(0xFF3F3F46))
                )
            }
        }
    }
}

@Composable
fun BatteryOverviewPage(st: WatchBatteryState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Çevresel pil seviyesi halkası
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp)
        ) {
            drawArc(
                color = Color(0xFF1F1F23),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = Color.White,
                startAngle = -90f,
                sweepAngle = (st.level.coerceIn(0, 100) / 100f) * 360f,
                useCenter = false,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (st.isCharging) "⚡ ${st.plugType.uppercase()}" else "SON ŞARJ: ${st.lastChargedFormatted.uppercase()}",
                fontSize = 8.5.sp,
                color = Color(0xFFA1A1AA),
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.clickable {
                    scope.launch {
                        WatchBatteryAnalyzer.vibrateConfirm(context)
                        WatchBatteryAnalyzer.refresh(context)
                    }
                }
            ) {
                Text(
                    text = "${st.level}%",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Column(horizontalAlignment = Alignment.Start) {
                    Text(
                        text = "${st.remainingMah}/${st.capacityMah} mAh",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFD4D4D8)
                    )
                    Text(
                        text = if (st.isCharging) "Şarj Oluyor" else "-${st.drainRatePerHour}% / saat",
                        fontSize = 8.5.sp,
                        color = Color(0xFFA1A1AA)
                    )
                }
            }

            Spacer(modifier = Modifier.height(5.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF141416))
                    .border(1.dp, Color(0xFF27272A), RoundedCornerShape(12.dp))
                    .padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Akım", fontSize = 7.5.sp, color = Color(0xFFA1A1AA))
                    val sign = if (st.currentMa > 0) "+" else ""
                    Text("$sign${st.currentMa}mA", fontSize = 10.5.sp, color = Color.White, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Voltaj", fontSize = 7.5.sp, color = Color(0xFFA1A1AA))
                    val vStr = "%.2fV".format(st.voltageMv / 1000.0)
                    Text(vStr, fontSize = 10.5.sp, color = Color.White, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Sıcaklık", fontSize = 7.5.sp, color = Color(0xFFA1A1AA))
                    Text("${st.temperatureC}°C", fontSize = 10.5.sp, color = Color.White, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(5.dp))

            Text(
                text = if (st.isCharging) {
                    "Şarj Oluyor • %${st.level}"
                } else {
                    "Pilde: ${WatchBatteryAnalyzer.formatDuration(st.timeOnBatteryMs)} • Kalan: ~${WatchBatteryAnalyzer.formatDuration(st.estimatedRemainingMs)}"
                },
                fontSize = 8.5.sp,
                color = Color(0xFFD4D4D8),
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(4.dp))

            val ongoingRunning by BatteryOngoingService.running.collectAsState()
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF141416))
                    .border(1.dp, Color(0xFF27272A), RoundedCornerShape(10.dp))
                    .clickable {
                        WatchBatteryAnalyzer.vibrateConfirm(context)
                        if (ongoingRunning) {
                            BatteryOngoingService.stop(context)
                        } else {
                            BatteryOngoingService.start(context)
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (ongoingRunning) "NOW BAR: AÇIK" else "NOW BAR: KAPALI",
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (ongoingRunning) Color.White else Color(0xFF71717A)
                )
            }
        }
    }
}

@Composable
fun BatteryCurveAndTimesPage(st: WatchBatteryState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "DEŞARJ EĞRİSİ & SÜRELER",
            fontSize = 8.5.sp,
            color = Color(0xFFA1A1AA),
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(4.dp))

        // Gerçek Deşarj Eğrisi Grafiği Kartı
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(76.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF141416))
                .border(1.dp, Color(0xFF27272A), RoundedCornerShape(12.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${st.startLevel}%",
                        fontSize = 8.sp,
                        color = Color(0xFFA1A1AA),
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "→ ${st.level}% (-${st.dischargeMah} mAh)",
                        fontSize = 8.5.sp,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                BatteryDischargeChart(
                    points = st.levelHistory,
                    startLevel = st.startLevel,
                    currentLevel = st.level,
                    startTimeMs = st.lastChargedTimestampMs,
                    currentTimeMs = st.updatedAtMs,
                    isCharging = st.isCharging,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(5.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            MetricMiniBox(
                title = "Ekran Açık",
                value = WatchBatteryAnalyzer.formatDuration(st.screenOnTimeMs),
                sub = "${st.screenOnDischargeMah.roundToInt()} mAh",
                modifier = Modifier.weight(1f)
            )
            MetricMiniBox(
                title = "Ekran Kapalı",
                value = WatchBatteryAnalyzer.formatDuration(st.screenOffTimeMs),
                sub = "${st.screenOffDischargeMah.roundToInt()} mAh",
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        val dozePct = if (st.timeOnBatteryMs > 0) ((st.deepDozeTimeMs * 100) / st.timeOnBatteryMs).coerceIn(0, 100) else 0
        Text(
            text = "Derin Uyku (Doze): ${WatchBatteryAnalyzer.formatDuration(st.deepDozeTimeMs)} (%$dozePct)",
            fontSize = 8.sp,
            color = Color(0xFFA1A1AA),
            maxLines = 1
        )
    }
}

@Composable
fun MetricMiniBox(title: String, value: String, sub: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF141416))
            .border(1.dp, Color(0xFF27272A), RoundedCornerShape(10.dp))
            .padding(vertical = 4.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, fontSize = 7.5.sp, color = Color(0xFFA1A1AA))
        Text(value, fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(sub, fontSize = 7.5.sp, color = Color(0xFF71717A))
    }
}

@Composable
fun BatteryDischargeChart(
    points: List<BatteryHistoryPoint>,
    startLevel: Int,
    currentLevel: Int,
    startTimeMs: Long,
    currentTimeMs: Long,
    isCharging: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f || currentTimeMs <= 0L) return@Canvas

        val topPad = 3.dp.toPx()
        val botPad = 3.dp.toPx()
        val usableH = (h - topPad - botPad).coerceAtLeast(1f)

        fun calcY(level: Int): Float {
            val clamped = level.coerceIn(0, 100)
            return topPad + usableH * (1f - (clamped / 100f))
        }

        // Kılavuz çizgisi (%50)
        val y50 = calcY(50)
        drawLine(
            color = Color(0xFF27272A),
            start = Offset(0f, y50),
            end = Offset(w, y50),
            strokeWidth = 1.dp.toPx()
        )

        val basePoints = if (points.size >= 2) {
            points
        } else {
            val sTime = if (startTimeMs > 0L) startTimeMs else currentTimeMs - 3600_000L
            val endLevel = if (isCharging) (points.lastOrNull()?.level ?: startLevel) else currentLevel
            listOf(
                BatteryHistoryPoint(sTime, startLevel),
                BatteryHistoryPoint(currentTimeMs, endLevel)
            )
        }
        val drawPoints = if (!isCharging && basePoints.last().timestampMs < currentTimeMs) {
            basePoints + BatteryHistoryPoint(currentTimeMs, currentLevel)
        } else {
            basePoints
        }

        val minT = drawPoints.first().timestampMs
        val maxT = if (isCharging) {
            maxOf(drawPoints.last().timestampMs, minT + 1000L)
        } else {
            maxOf(drawPoints.last().timestampMs, currentTimeMs, minT + 1000L)
        }
        val timeSpan = (maxT - minT).toFloat()

        val strokePath = Path()
        val fillPath = Path()

        var firstX = 0f
        var firstY = 0f
        var lastX = 0f
        var lastY = 0f

        drawPoints.forEachIndexed { idx, p ->
            val tFrac = ((p.timestampMs - minT).toFloat() / timeSpan).coerceIn(0f, 1f)
            val x = tFrac * w
            val y = calcY(p.level)

            if (idx == 0) {
                firstX = x
                firstY = y
                strokePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                strokePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }

            if (idx == drawPoints.lastIndex) {
                lastX = x
                lastY = y
            }
        }

        fillPath.lineTo(lastX, h)
        fillPath.close()

        // 1. Degrade Alan Dolgusu (Modern Glow)
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0x3538BDF8),
                    Color(0x0238BDF8)
                ),
                startY = topPad,
                endY = h
            )
        )

        // 2. Deşarj Çizgisi
        drawPath(
            path = strokePath,
            color = Color(0xFF38BDF8),
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        // 3. Güncel Konum Göstergesi
        drawCircle(
            color = Color(0x6638BDF8),
            radius = 4.dp.toPx(),
            center = Offset(lastX, lastY)
        )
        drawCircle(
            color = Color(0xFF38BDF8),
            radius = 2.2.dp.toPx(),
            center = Offset(lastX, lastY)
        )
        drawCircle(
            color = Color.White,
            radius = 1.2.dp.toPx(),
            center = Offset(lastX, lastY)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppDrainAndKillerPage(st: WatchBatteryState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var statusBanner by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = statusBanner ?: "UYGULAMA TÜKETİMİ",
            fontSize = 8.5.sp,
            color = if (statusBanner != null) Color.White else Color(0xFFA1A1AA),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(3.dp))

        if (!st.hasDumpPermission) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF141416))
                    .border(1.dp, Color(0xFF38BDF8), RoundedCornerShape(10.dp))
                    .clickable {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Kullanım Erişimi İzni Ver →",
                    fontSize = 8.5.sp,
                    color = Color(0xFF38BDF8),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
        }

        if (st.appDrains.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (!st.hasDumpPermission) "Uygulama tüketimi için Kullanım Erişimi gerekli" else "Pil verisi okunuyor…",
                    fontSize = 9.5.sp,
                    color = Color(0xFFA1A1AA),
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                contentPadding = PaddingValues(bottom = 14.dp)
            ) {
                items(st.appDrains, key = { "${it.uid}_${it.packageName}" }) { app ->
                    val isActionable = app.uid != 1000 &&
                        !app.packageName.startsWith("uid:") &&
                        app.packageName != "android" &&
                        app.packageName != context.packageName &&
                        app.packageName != "com.watchbattery.wear" &&
                        app.packageName != "com.android.systemui" &&
                        app.packageName != "com.google.android.gms"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF141416))
                            .border(1.dp, Color(0xFF27272A), RoundedCornerShape(10.dp))
                            .combinedClickable(
                                enabled = isActionable,
                                onClick = {
                                    scope.launch {
                                        statusBanner = WatchBatteryAnalyzer.stopApp(context, app)
                                        WatchBatteryAnalyzer.refresh(context, forceApps = true)
                                    }
                                },
                                onLongClick = {
                                    WatchBatteryAnalyzer.openAppDetails(context, app.packageName)
                                }
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.label,
                                fontSize = 9.sp,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val detail = buildString {
                                if (app.foregroundTimeMs >= 1000L) {
                                    append("Ekran ${WatchBatteryAnalyzer.formatShortDuration(app.foregroundTimeMs)} • ")
                                }
                                append("CPU ${WatchBatteryAnalyzer.formatShortDuration(app.cpuTimeMs)}")
                                if (app.wakelockTimeMs >= 10_000L) {
                                    append(" • WL ${WatchBatteryAnalyzer.formatShortDuration(app.wakelockTimeMs)}")
                                }
                            }
                            Text(
                                text = detail,
                                fontSize = 7.sp,
                                color = Color(0xFFA1A1AA),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "${app.drainPercent}%",
                                fontSize = 9.sp,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            if (isActionable) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF27272A)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("✕", fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
