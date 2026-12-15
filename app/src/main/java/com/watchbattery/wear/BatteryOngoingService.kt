package com.watchbattery.wear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class BatteryOngoingService : Service() {

    companion object {
        private const val CHANNEL_ID = "watch_battery_ongoing_channel"
        private const val NOTIF_ID = 901

        private const val PREFS_NOW_BAR = "watch_battery_nowbar_prefs"
        private const val KEY_NOW_BAR_ENABLED = "now_bar_enabled"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running

        fun isNowBarEnabled(context: Context): Boolean =
            context.applicationContext
                .getSharedPreferences(PREFS_NOW_BAR, Context.MODE_PRIVATE)
                .getBoolean(KEY_NOW_BAR_ENABLED, true)

        private fun saveNowBarEnabled(context: Context, enabled: Boolean) {
            context.applicationContext
                .getSharedPreferences(PREFS_NOW_BAR, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_NOW_BAR_ENABLED, enabled)
                .apply()
        }

        fun startIfEnabled(context: Context) {
            if (isNowBarEnabled(context)) {
                start(context)
            } else {
                _running.value = false
            }
        }

        fun start(context: Context) {
            saveNowBarEnabled(context, true)
            val intent = Intent(context, BatteryOngoingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            saveNowBarEnabled(context, false)
            _running.value = false
            context.stopService(Intent(context, BatteryOngoingService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var refreshJob: Job? = null
    private var lastStatusStr: String = ""

    override fun onCreate() {
        super.onCreate()
        _running.value = true
        createChannel()
        val notif = buildNotification(WatchBatteryAnalyzer.state.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
        startObserver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        _running.value = true
        if (job?.isActive != true || refreshJob?.isActive != true) {
            startObserver()
        }
        return START_STICKY
    }

    private fun startObserver() {
        job?.cancel()
        job = scope.launch {
            WatchBatteryAnalyzer.state.collectLatest { st ->
                val nextStr = formatOngoingStatus(st)
                if (nextStr != lastStatusStr) {
                    lastStatusStr = nextStr
                    val nm = getSystemService(NotificationManager::class.java)
                    nm?.notify(NOTIF_ID, buildNotification(st))
                }
            }
        }
        refreshJob?.cancel()
        refreshJob = scope.launch {
            while (isActive) {
                try {
                    WatchBatteryAnalyzer.refresh(applicationContext)
                } catch (_: Exception) {}
                delay(60_000L)
            }
        }
    }

    private fun formatOngoingStatus(st: WatchBatteryState): String {
        return if (st.isCharging) {
            "Şarj Oluyor • %${st.level}"
        } else {
            val sign = if (st.currentMa > 0) "+" else ""
            "%${st.level} (${sign}${st.currentMa}mA) • ~${WatchBatteryAnalyzer.formatDuration(st.estimatedRemainingMs)}"
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pil Analizi Now Bar",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(st: WatchBatteryState): Notification {
        val openPi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusStr = formatOngoingStatus(st)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Pil Analizi")
            .setContentText(statusStr)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPi)

        try {
            val ongoingStatus = Status.Builder()
                .addTemplate("#status#")
                .addPart("status", Status.TextPart(statusStr))
                .build()
            val ongoingActivity = OngoingActivity.Builder(applicationContext, NOTIF_ID, builder)
                .setStaticIcon(R.drawable.ic_launcher_foreground)
                .setTouchIntent(openPi)
                .setStatus(ongoingStatus)
                .build()
            ongoingActivity.apply(applicationContext)
        } catch (_: Exception) {}

        return builder.build()
    }

    override fun onDestroy() {
        _running.value = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
