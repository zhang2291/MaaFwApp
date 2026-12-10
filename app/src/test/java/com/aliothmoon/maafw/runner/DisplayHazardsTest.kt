package com.aliothmoon.maafw.runner

import com.aliothmoon.maafw.R
import com.aliothmoon.maafw.domain.ControllerDefinition
import com.aliothmoon.maafw.domain.ResourceDefinition
import com.aliothmoon.maafw.domain.RunConfigurationId
import com.aliothmoon.maafw.domain.RunMode
import com.aliothmoon.maafw.i18n.UiText
import com.aliothmoon.maafw.i18n.isResource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayHazardsTest {

    private val plan = RunPlan(
        projectName = "demo",
        projectVersion = "1",
        controller = ControllerDefinition(),
        resource = ResourceDefinition("官服", listOf("./base")),
        runConfigurationId = RunConfigurationId("c1"),
        tasks = emptyList(),
    )

    private class RecordingRunJournal : RunJournal {
        val notes = mutableListOf<Pair<RunNote, UiText>>()

        override suspend fun begin(plan: RunPlan, executionId: String) = Unit
        override suspend fun end(executionId: String, reason: RunEndReason) = Unit
        override fun note(executionId: String, level: RunNote, text: UiText) {
            notes += level to text
        }
    }

    private fun context(
        runMode: RunMode = RunMode.BACKGROUND,
        acknowledged: Set<ConfirmToken> = emptySet(),
        journal: RunJournal = DiscardingRunJournal,
    ) = RunContext(RunTrigger.Manual, runMode, plan, acknowledged, journal = journal)

    private val smartResolution = DisplayHazards(smartResolution = true)

    private fun precheck(hazards: DisplayHazards) = DisplayHazardPrecheck { hazards }

    // ── 检查 ─────────────────────────────────────────────────────────

    @Test
    fun `nothing on passes`() = runTest {
        assertEquals(Verdict.Pass, precheck(DisplayHazards()).evaluate(context()))
    }

    @Test
    fun `smart resolution is asked only in background mode`() = runTest {
        val background = precheck(smartResolution).evaluate(context())
        assertTrue(background is Verdict.NeedsConfirmation)
        background as Verdict.NeedsConfirmation
        assertEquals(DisplayHazardPrecheck.SMART_RESOLUTION, background.token)
        assertTrue(background.prompt.isResource(R.string.precheck_smart_resolution_enabled))
        // 只是提醒：定时与悬浮窗照跑
        assertTrue(background.advisory)

        val foreground = precheck(smartResolution).evaluate(context(RunMode.FOREGROUND))
        assertEquals(Verdict.Pass, foreground)
    }

    /** 点了没反应最难查，排在最前；只是提醒，定时照跑 */
    @Test
    fun `restricted adb input is asked before display settings`() = runTest {
        val verdict = precheck(smartResolution.copy(adbInputRestricted = true)).evaluate(context())

        verdict as Verdict.NeedsConfirmation
        assertEquals(DisplayHazardPrecheck.ADB_INPUT, verdict.token)
        assertTrue(verdict.prompt.isResource(R.string.precheck_adb_input_restricted))
        assertTrue(verdict.advisory)
    }

    @Test
    fun `both acknowledged passes without probing`() = runTest {
        var reads = 0
        val check = DisplayHazardPrecheck {
            reads++
            smartResolution.copy(adbInputRestricted = true)
        }
        val acked = setOf(
            DisplayHazardPrecheck.ADB_INPUT,
            DisplayHazardPrecheck.SMART_RESOLUTION,
        )

        assertEquals(Verdict.Pass, check.evaluate(context(acknowledged = acked)))
        assertEquals(0, reads)
    }

    // ── 运行日志 ─────────────────────────────────────────────────────

    @Test
    fun `notice hook warns about every hazard that is on`() = runTest {
        val journal = RecordingRunJournal()

        val result = DisplayHazardNoticeHook({ smartResolution.copy(adbInputRestricted = true) }, journal).engage(context(journal = journal))

        assertTrue(result is EngageResult.Engaged)
        assertEquals(listOf(RunNote.Warning, RunNote.Warning), journal.notes.map { it.first })
        assertTrue(journal.notes[0].second.isResource(R.string.run_log_adb_input_restricted))
        assertTrue(journal.notes[1].second.isResource(R.string.run_log_smart_resolution_enabled))
    }

    @Test
    fun `notice hook warns about restricted adb input first`() = runTest {
        val journal = RecordingRunJournal()

        val result = DisplayHazardNoticeHook({ DisplayHazards(adbInputRestricted = true) }, journal)
            .engage(context(RunMode.FOREGROUND, journal = journal))

        assertTrue(result is EngageResult.Engaged)
        assertEquals(1, journal.notes.size)
        assertTrue(journal.notes[0].second.isResource(R.string.run_log_adb_input_restricted))
    }

    /** 兼容档只会出现在后台虚拟屏上；前台模式没有虚拟屏，旧屏的档位不该记进这一轮 */
    @Test
    fun `notice hook warns about a compat virtual display only in background mode`() = runTest {
        val journal = RecordingRunJournal()
        val hook = DisplayHazardNoticeHook({ DisplayHazards(virtualDisplayCompat = true) }, journal)

        hook.engage(context(RunMode.BACKGROUND, journal = journal))
        assertTrue(journal.notes.single().second.isResource(R.string.run_log_virtual_display_compat))

        journal.notes.clear()
        assertTrue(hook.engage(context(RunMode.FOREGROUND, journal = journal)) is EngageResult.Skipped)
        assertTrue(journal.notes.isEmpty())
    }

    @Test
    fun `notice hook ignores smart resolution in foreground mode`() = runTest {
        val journal = RecordingRunJournal()
        val hook = DisplayHazardNoticeHook({ DisplayHazards(smartResolution = true) }, journal)

        val result = hook.engage(context(RunMode.FOREGROUND, journal = journal))

        assertTrue(result is EngageResult.Skipped)
        assertEquals(emptyList<Pair<RunNote, UiText>>(), journal.notes)
    }
}
