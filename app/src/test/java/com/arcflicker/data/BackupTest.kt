package com.arcflicker.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.arcflicker.protocol.Fastcon
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    private fun filled(): Store = Store(ctx).apply {
        setKey(Fastcon.parseKey("5e367bc4")!!)
        setLights(listOf(Light(1, "Porch"), Light(2, "Garage", inFlicker = false)))
        setCollections(listOf(LightCollection("Front", setOf(1, 2))))
        saveColor(LightColor.custom(12, 34, 56))
        setParams(FlickerParams(calmMaxSec = 9f, flashColors = listOf(LightColor.ARC, LightColor.WHITE)))
        setFade(FadeParams(FadeMode.COLOURS, listOf(LightColor.ARC), fadeSec = 4f))
        setRoutines(listOf(Routine("r", "Party", listOf(RoutinePart(setOf(1), RoutineAction(ActionType.FADE))))))
        setSequences(listOf(Sequence("s", "Pulse", 10, false, listOf(SeqRow(2, listOf(SeqBlock(1, 4, LightColor.ARC, 0.5f)))))))
        setTx(TxSettings(300, 2))
        setGroupSelection(setOf(2))
        setSchedules(listOf(Schedule("sc", "r", 6, 0)))
        setWatchRoutines(listOf("r"))
    }

    @Test fun roundTripIntoFreshInstall() {
        val text = filled().exportBackup().toString(2)
        // a "new install": wipe everything
        ctx.getSharedPreferences("arcflicker", Context.MODE_PRIVATE).edit().clear().commit()
        val fresh = Store(ctx)
        assertTrue(fresh.routines.value.isEmpty())

        val b = Backup.parse(text)
        fresh.restore(b)
        val again = Store(ctx) // read back from storage, as after a restart
        assertEquals("5e367bc4", Fastcon.keyToString(again.key.value!!))
        assertEquals(listOf(Light(1, "Porch"), Light(2, "Garage", inFlicker = false)), again.lights.value)
        assertEquals(listOf(LightCollection("Front", setOf(1, 2))), again.collections.value)
        assertEquals(listOf(12, 34, 56), again.savedColors.value.single().let { listOf(it.r, it.g, it.b) })
        assertEquals(9f, again.params.value.calmMaxSec)
        assertEquals(2, again.params.value.flashColors.size)
        assertEquals(FadeMode.COLOURS, again.fade.value.mode)
        assertEquals("Party", again.routines.value.single().name)
        assertEquals(ActionType.FADE, again.routines.value.single().parts.single().action.type)
        assertEquals(SeqBlock(1, 4, LightColor.ARC, 0.5f), again.sequences.value.single().rows.single().blocks.single())
        assertFalse(again.sequences.value.single().loop)
        assertEquals(TxSettings(300, 2), again.tx.value)
        assertEquals(setOf(2), again.groupSelection.value)
        assertEquals(listOf(Schedule("sc", "r", 6, 0)), again.schedules.value)
        assertEquals(listOf("r"), again.watchRoutines.value)
        assertTrue(b.summary().startsWith("2 lights, 1 routines, 1 sequences"))
    }

    @Test fun rejectsOtherFiles() {
        val notJson = runCatching { Backup.parse("hello") }.exceptionOrNull()
        assertTrue(notJson is IllegalArgumentException)
        val other = runCatching { Backup.parse("""{"app":"something-else"}""") }.exceptionOrNull()
        assertEquals("This isn't a Melpo Control backup file.", other?.message)
        val newer = runCatching { Backup.parse("""{"app":"melpo-control","format":99}""") }.exceptionOrNull()
        assertTrue(newer!!.message!!.contains("newer version"))
    }
}
