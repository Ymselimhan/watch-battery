package com.watchbattery.wear

import android.content.Context
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.DimensionBuilders.wrap
import androidx.wear.protolayout.LayoutElementBuilders.*
import androidx.wear.protolayout.ModifiersBuilders.*
import androidx.wear.protolayout.ResourceBuilders.Resources
import androidx.wear.protolayout.TimelineBuilders.Timeline
import androidx.wear.protolayout.TimelineBuilders.TimelineEntry
import androidx.wear.tiles.RequestBuilders.ResourcesRequest
import androidx.wear.tiles.RequestBuilders.TileRequest
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executors

class WatchBatteryTileService : TileService() {

    companion object {
        private val bgExecutor = Executors.newSingleThreadExecutor()
    }

    override fun onTileRequest(requestParams: TileRequest): ListenableFuture<Tile> {
        return Futures.submit<Tile>({
            val st = if (System.currentTimeMillis() - WatchBatteryAnalyzer.state.value.updatedAtMs > 15_000L) {
                runBlocking { WatchBatteryAnalyzer.refresh(applicationContext) }
            } else {
                WatchBatteryAnalyzer.state.value
            }

            val timelineEntry = TimelineEntry.Builder()
                .setLayout(
                    Layout.Builder()
                        .setRoot(buildTileLayout(this, st))
                        .build()
                )
                .build()

            Tile.Builder()
                .setResourcesVersion("1")
                .setTileTimeline(Timeline.Builder().addTimelineEntry(timelineEntry).build())
                .setFreshnessIntervalMillis(30_000L)
                .build()
        }, bgExecutor)
    }

    override fun onTileResourcesRequest(requestParams: ResourcesRequest): ListenableFuture<Resources> {
        return Futures.immediateFuture(Resources.Builder().setVersion("1").build())
    }

    private fun buildTileLayout(context: Context, st: WatchBatteryState): LayoutElement {
        val clickAction = Clickable.Builder()
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(context.packageName)
                            .setClassName("${context.packageName}.MainActivity")
                            .build()
                    )
                    .build()
            )
            .build()

        val column = Column.Builder()
            .setWidth(wrap())
            .setHeight(wrap())
            .setHorizontalAlignment(HORIZONTAL_ALIGN_CENTER)
            .setModifiers(Modifiers.Builder().setClickable(clickAction).build())

        column.addContent(
            Text.Builder()
                .setText("⌚ GALAXY WATCH 7 PİL")
                .setMaxLines(1)
                .setOverflow(TEXT_OVERFLOW_ELLIPSIZE_END)
                .setFontStyle(FontStyle.Builder().setSize(sp(10f)).setColor(argb(0xFFA1A1AA.toInt())).build())
                .build()
        )

        val sign = if (st.currentMa > 0) "+" else ""
        column.addContent(
            Text.Builder()
                .setText("${st.level}% • $sign${st.currentMa}mA")
                .setMaxLines(1)
                .setOverflow(TEXT_OVERFLOW_ELLIPSIZE_END)
                .setFontStyle(FontStyle.Builder().setSize(sp(18f)).setWeight(FONT_WEIGHT_BOLD).setColor(argb(0xFFFFFFFF.toInt())).build())
                .build()
        )

        val detailText = if (st.isCharging) {
            "Şarj Oluyor • ${st.plugType}"
        } else {
            "Pilde: ${WatchBatteryAnalyzer.formatDuration(st.timeOnBatteryMs)} • -${st.drainRatePerHour}%/s"
        }
        column.addContent(
            Text.Builder()
                .setText(detailText)
                .setMaxLines(1)
                .setOverflow(TEXT_OVERFLOW_ELLIPSIZE_END)
                .setFontStyle(FontStyle.Builder().setSize(sp(11f)).setColor(argb(0xFFD4D4D8.toInt())).build())
                .build()
        )

        column.addContent(Spacer.Builder().setHeight(dp(4f)).build())

        val topApp = st.appDrains.firstOrNull()
        val topAppText = if (topApp != null) {
            "En Çok: ${topApp.label} (${topApp.drainPercent}%)"
        } else {
            "Son Şarj: ${st.lastChargedFormatted}"
        }

        column.addContent(
            Text.Builder()
                .setText(topAppText)
                .setMaxLines(1)
                .setOverflow(TEXT_OVERFLOW_ELLIPSIZE_END)
                .setFontStyle(FontStyle.Builder().setSize(sp(11f)).setWeight(FONT_WEIGHT_BOLD).setColor(argb(0xFFFFFFFF.toInt())).build())
                .build()
        )

        return Box.Builder()
            .setWidth(wrap())
            .setHeight(wrap())
            .setHorizontalAlignment(HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(VERTICAL_ALIGN_CENTER)
            .addContent(column.build())
            .build()
    }
}
