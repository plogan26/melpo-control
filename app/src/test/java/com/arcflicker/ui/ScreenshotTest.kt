package com.arcflicker.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.arcflicker.ArcApp
import com.arcflicker.data.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders screens to PNGs in build/screenshots so they can be looked at without a device. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w600dp-h1400dp-xhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<ArcApp>()

    private fun seed() {
        app.store.setLights((1..5).map { Light(it, listOf("Porch", "Garage", "Tree", "Fence", "Shed")[it - 1]) })
        app.store.setCollections(listOf(LightCollection("Front yard", setOf(1, 3, 4))))
        app.store.setRoutines(listOf(
            Routine("a", "Halloween", listOf(
                RoutinePart(setOf(1, 2), RoutineAction(ActionType.FLICKER)),
                RoutinePart(setOf(3), RoutineAction(ActionType.SOLID, LightColor.presets[7], 0.6f)),
            )),
            Routine("b", "All off", listOf(RoutinePart((1..5).toSet(), RoutineAction(ActionType.OFF)))),
        ))
        val red = LightColor.presets.first { it.label == "Red" }
        app.store.setSequences(listOf(
            Sequence("q", "Spooky hallway", 20, true, listOf(
                SeqRow(1, listOf(SeqBlock(0, 3, red), SeqBlock(4, 7, LightColor.WHITE, 0.6f))),
                SeqRow(3, listOf(SeqBlock(2, 5, LightColor.ARC))),
                SeqRow(2, listOf(SeqBlock(1, 2, LightColor.presets.first { it.label == "Purple" }), SeqBlock(6, 9, LightColor.presets.first { it.label == "Green" }))),
                SeqRow(5, listOf(SeqBlock(5, 8, LightColor.presets.first { it.label == "Orange" }, 0.3f))),
            )),
            Sequence("r", "Fence chase", 8, false, listOf(SeqRow(4))),
        ))
    }

    private fun shot(name: String, content: @Composable () -> Unit, before: () -> Unit = {}) {
        rule.setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { content() } } }
        before()
        rule.waitForIdle()
        val dir = File("build/screenshots").apply { mkdirs() }
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun routineTiles() { seed(); shot("routines_tiles", { RoutinesTab(app) }) }

    @Test fun routineEditor() {
        seed()
        shot("routines_editor", { RoutinesTab(app) }) { rule.onNodeWithText("+ New routine").performClick() }
    }

    @Test fun fadeTab() { seed(); shot("fade", { androidx.compose.foundation.layout.Column(Modifier.padding(12.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) { FadeControls(FadeParams(colors = listOf(LightColor.presets[6], LightColor.presets[3])), 150) {} } }) }

    @Test fun sequenceList() { seed(); shot("sequences_list", { SequencesTab(app) }) }

    @Test fun sequenceEditor() {
        seed()
        shot("sequences_editor", { SequencesTab(app) }) { rule.onAllNodesWithText("Edit")[0].performClick() }
    }

    @Test fun sequenceAddBlock() {
        seed()
        shot("sequences_new", { SequencesTab(app) }) {
            rule.onNodeWithText("+ New sequence").performClick()
            rule.onNodeWithText("Porch").performClick()
            rule.onNodeWithText("Shed").performClick()
        }
    }

    @Test fun backupImportDialog() {
        seed()
        shot("backup", { androidx.compose.foundation.layout.Column(Modifier.padding(12.dp)) { BackupSection(app) } })
    }

    @Test fun schedules() {
        seed()
        app.store.setSchedules(listOf(
            Schedule("s1", "b", 6, 0, Schedule.WEEKDAYS),
            Schedule("s2", "a", 18, 30, emptySet(), java.time.LocalDate.now().plusDays(3)),
        ))
        shot("schedules", { RoutinesTab(app) })
    }

    @Test fun scheduleEditor() {
        seed()
        shot("schedule_editor", { RoutinesTab(app) }) { rule.onNodeWithText("+ Add schedule").performScrollTo().performClick() }
    }

    @Test fun watchSection() {
        seed()
        app.store.setWatchRoutines(listOf("b", "a"))
        shot("watch", { RoutinesTab(app) })
    }
}
