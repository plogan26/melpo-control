package com.arcflicker.watch

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DeviceParametersBuilders.DeviceParameters
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.Chip
import androidx.wear.protolayout.material.ChipColors
import androidx.wear.protolayout.material.Colors
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture

/** Tile with up to 3 routine buttons: one tap from the watch face runs a routine. */
class MelpoTile : TileService() {
    override fun onTileRequest(req: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val device = req.deviceConfiguration
        val items = Phone.cached(this).take(MAX)
        val content: LayoutElementBuilders.LayoutElement = if (items.isEmpty()) {
            Text.Builder(this, "Pick routines in Melpo Control on your phone")
                .setTypography(Typography.TYPOGRAPHY_CAPTION1).setMaxLines(3).setColor(androidx.wear.protolayout.ColorBuilders.argb(Colors.DEFAULT.onSurface)).build()
        } else {
            LayoutElementBuilders.Column.Builder().apply {
                items.forEachIndexed { i, r ->
                    if (i > 0) addContent(LayoutElementBuilders.Spacer.Builder().setHeight(androidx.wear.protolayout.DimensionBuilders.dp(4f)).build())
                    addContent(chip(r, device))
                }
            }.build()
        }
        val layout = PrimaryLayout.Builder(device)
            .setPrimaryLabelTextContent(Text.Builder(this, "Melpo").setTypography(Typography.TYPOGRAPHY_CAPTION1)
                .setColor(androidx.wear.protolayout.ColorBuilders.argb(Colors.DEFAULT.primary)).build())
            .setContent(content)
            .build()
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RES_VERSION)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout))
            .build()
        return CallbackToFutureAdapter.getFuture { it.set(tile); "tile" }
    }

    private fun chip(r: WatchProtocol.Item, device: DeviceParameters): LayoutElementBuilders.LayoutElement {
        val launch = ActionBuilders.LaunchAction.Builder().setAndroidActivity(
            ActionBuilders.AndroidActivity.Builder()
                .setPackageName(packageName)
                .setClassName(MainActivity::class.java.name)
                .addKeyToExtraMapping(MainActivity.EXTRA_RUN, ActionBuilders.AndroidStringExtra.Builder().setValue(r.id).build())
                .build()
        ).build()
        val click = ModifiersBuilders.Clickable.Builder().setId("run:${r.id}").setOnClick(launch).build()
        return Chip.Builder(this, click, device)
            .setPrimaryLabelContent(r.name)
            .setChipColors(ChipColors.primaryChipColors(Colors.DEFAULT))
            .build()
    }

    override fun onTileResourcesRequest(req: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { it.set(ResourceBuilders.Resources.Builder().setVersion(RES_VERSION).build()); "res" }

    companion object {
        const val MAX = 3
        private const val RES_VERSION = "1"
    }
}
