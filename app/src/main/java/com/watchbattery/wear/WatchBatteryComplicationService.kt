package com.watchbattery.wear

import android.app.PendingIntent
import android.content.Intent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService

class WatchBatteryComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        return createComplicationData(
            type = type,
            level = 78,
            currentMa = -45,
            isCharging = false,
            drainRate = 2.1,
            remStr = "18s 30dk"
        )
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val st = if (System.currentTimeMillis() - WatchBatteryAnalyzer.state.value.updatedAtMs > 15_000L) {
            WatchBatteryAnalyzer.refresh(applicationContext)
        } else {
            WatchBatteryAnalyzer.state.value
        }
        return createComplicationData(
            type = request.complicationType,
            level = st.level,
            currentMa = st.currentMa,
            isCharging = st.isCharging,
            drainRate = st.drainRatePerHour,
            remStr = WatchBatteryAnalyzer.formatDuration(st.estimatedRemainingMs)
        )
    }

    private fun createComplicationData(
        type: ComplicationType,
        level: Int,
        currentMa: Int,
        isCharging: Boolean,
        drainRate: Double,
        remStr: String
    ): ComplicationData? {
        val tapIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val sign = if (currentMa > 0) "+" else ""
        val shortTitle = PlainComplicationText.Builder("$sign${currentMa}mA").build()
        val shortText = PlainComplicationText.Builder("${level}%").build()
        val desc = PlainComplicationText.Builder("Saat Pili ${level}% ($sign${currentMa}mA)").build()

        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = shortText,
                contentDescription = desc
            )
                .setTitle(shortTitle)
                .setTapAction(tapIntent)
                .build()

            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                value = level.toFloat().coerceIn(0f, 100f),
                min = 0f,
                max = 100f,
                contentDescription = desc
            )
                .setText(shortText)
                .setTitle(shortTitle)
                .setTapAction(tapIntent)
                .build()

            ComplicationType.LONG_TEXT -> {
                val longText = if (isCharging) {
                    "${level}% ($sign${currentMa}mA) • Şarj Oluyor"
                } else {
                    "${level}% ($sign${currentMa}mA) • -${drainRate}%/s • ~$remStr"
                }
                LongTextComplicationData.Builder(
                    text = PlainComplicationText.Builder(longText).build(),
                    contentDescription = desc
                )
                    .setTapAction(tapIntent)
                    .build()
            }

            else -> null
        }
    }
}
