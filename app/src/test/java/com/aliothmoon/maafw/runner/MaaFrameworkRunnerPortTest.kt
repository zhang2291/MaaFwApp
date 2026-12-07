package com.aliothmoon.maafw.runner

import com.aliothmoon.maafw.MaaDispatchers
import com.aliothmoon.maafw.constant.AppPaths
import com.aliothmoon.maafw.domain.ControllerDefinition
import com.aliothmoon.maafw.domain.ResourceDefinition
import com.aliothmoon.maafw.domain.RunConfigurationId
import com.aliothmoon.maafw.domain.RunMode
import com.aliothmoon.maafw.privileged.FakePrivilegedService
import com.aliothmoon.maafw.privileged.FakePrivilegedServicePort
import com.aliothmoon.maafw.project.PiInstaller
import com.aliothmoon.maafw.remote.MaaRunner
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MaaFrameworkRunnerPortTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        mockkObject(MaaDispatchers)
        every { MaaDispatchers.IO } returns dispatcher
        every { MaaDispatchers.Default } returns dispatcher
        mockkObject(AppPaths)
        val root = temp.newFolder("external")
        every { AppPaths.ROOT } returns root
        every { AppPaths.LOG_DIR } returns File(root, "log").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        unmockkObject(MaaDispatchers)
        unmockkObject(AppPaths)
    }

    private fun plan() = RunPlan(
        projectName = "demo",
        projectVersion = "1",
        controller = ControllerDefinition(),
        resource = ResourceDefinition("官服", listOf("./base")),
        runConfigurationId = RunConfigurationId("c1"),
        tasks = listOf(RuntimeTask("启动游戏", "Start", emptyList())),
    )

    private fun port(
        scope: TestScope,
        service: FakePrivilegedService = FakePrivilegedService(),
        servicePort: FakePrivilegedServicePort = FakePrivilegedServicePort(service),
        piDir: File = temp.newFolder("pi"),
    ): Pair<MaaFrameworkRunnerPort, FakePrivilegedServicePort> {
        val installer = mockk<PiInstaller>()
        every { installer.installedDir() } returns piDir
        val runner = MaaFrameworkRunnerPort(
            installer = installer,
            apkPath = "/apk",
            nativeLibraryDir = "/lib",
            runMode = { RunMode.BACKGROUND },
            resolutionPreference = { ResolutionPreference.P720 },
            debugMode = { false },
            scope = scope.backgroundScope,
            servicePort = servicePort,
        )
        // JVM 单测构造不了 AIDL Stub；本文件只测 phase，不测回调转发
        runner.bindRunnerCallback = {}
        return runner to servicePort
    }

    @Test
    fun `stop during prepare is retried after start returns`() = runTest(dispatcher) {
        val service = FakePrivilegedService()
        val hold = CompletableDeferred<Unit>()
        val servicePort = FakePrivilegedServicePort(service).apply { holdUseService = hold }
        val (runner, _) = port(this, service, servicePort)

        val started = async { runner.start(plan()) }
        advanceUntilIdle()
        assertEquals(RunnerPhase.Preparing, runner.state.value.phase)

        assertEquals(RunnerCommandResult.Accepted, runner.stop())
        assertEquals(RunnerPhase.Stopping, runner.state.value.phase)

        hold.complete(Unit)
        advanceUntilIdle()

        assertEquals(RunnerCommandResult.Accepted, started.await())
        assertEquals(RunnerPhase.Stopping, runner.state.value.phase)
        assertEquals(2, service.stopRunCount)
    }

    @Test
    fun `start rejection during Stopping returns to Idle`() = runTest(dispatcher) {
        val service = FakePrivilegedService()
        val hold = CompletableDeferred<Unit>()
        val servicePort = FakePrivilegedServicePort(service).apply { holdUseService = hold }
        val (runner, _) = port(this, service, servicePort)

        val started = async { runner.start(plan()) }
        advanceUntilIdle()
        assertEquals(RunnerPhase.Preparing, runner.state.value.phase)

        assertEquals(RunnerCommandResult.Accepted, runner.stop())
        service.startRunResult = false
        hold.complete(Unit)
        advanceUntilIdle()

        assertTrue(started.await() is RunnerCommandResult.Rejected)
        assertEquals(RunnerPhase.Idle, runner.state.value.phase)
        assertTrue(runner.state.value.latestResult is ExecutionResult.Cancelled)
    }

    @Test
    fun `cancellation during prepare rethrows and returns to Idle`() = runTest(dispatcher) {
        val hold = CompletableDeferred<Unit>()
        val servicePort = FakePrivilegedServicePort().apply { holdUseService = hold }
        val (runner, _) = port(this, servicePort = servicePort)

        val started = async { runner.start(plan()) }
        advanceUntilIdle()
        assertEquals(RunnerPhase.Preparing, runner.state.value.phase)

        started.cancel()
        advanceUntilIdle()

        try {
            started.await()
            error("expected CancellationException")
        } catch (_: CancellationException) {
        }
        assertEquals(RunnerPhase.Idle, runner.state.value.phase)
        assertTrue(runner.state.value.latestResult is ExecutionResult.Failed)
    }

    @Test
    fun `completion before startRun returns is still accepted`() = runTest(dispatcher) {
        lateinit var runner: MaaFrameworkRunnerPort
        val service = object : FakePrivilegedService() {
            override fun startRun(runPlanJson: String?): Boolean {
                runner.finishRun(RunOutcome.COMPLETED, null)
                return true
            }
        }
        runner = port(this, service).first

        assertEquals(RunnerCommandResult.Accepted, runner.start(plan()))
        assertTrue(runner.state.value.latestResult is ExecutionResult.Completed)
        assertEquals(RunnerPhase.Idle, runner.state.value.phase)
    }

    @Test
    fun `agent failure before startRun returns keeps the actual reason`() = runTest(dispatcher) {
        lateinit var runner: MaaFrameworkRunnerPort
        val service = object : FakePrivilegedService() {
            override fun startRun(runPlanJson: String?): Boolean {
                runner.finishRun(RunOutcome.FAILED, "agent exited: No module named PIL")
                return true
            }
        }
        runner = port(this, service).first

        val result = runner.start(plan()) as RunnerCommandResult.Rejected
        assertEquals(com.aliothmoon.maafw.i18n.uiTextFromFramework("agent exited: No module named PIL"), result.reason)
        assertEquals(result.reason, (runner.state.value.latestResult as ExecutionResult.Failed).reason)
    }

    @Test
    fun `cancellation before startRun returns is accepted rather than reported as failed`() = runTest(dispatcher) {
        lateinit var runner: MaaFrameworkRunnerPort
        val service = object : FakePrivilegedService() {
            override fun startRun(runPlanJson: String?): Boolean {
                runner.finishRun(RunOutcome.CANCELLED, null)
                return true
            }
        }
        runner = port(this, service).first

        assertEquals(RunnerCommandResult.Accepted, runner.start(plan()))
        assertTrue(runner.state.value.latestResult is ExecutionResult.Cancelled)
    }

    @Test
    fun `resourceRevision stays stable when unchanged and changes when resource marker updates`() = runTest(dispatcher) {
        val piDir = temp.newFolder("pi-rev")
        File(piDir, ".resource-version").writeText("20261126-032522")
        File(piDir, "interface.json").writeText("{}")

        val payloads = mutableListOf<RunPlanPayload>()
        lateinit var runner: MaaFrameworkRunnerPort
        val service = object : FakePrivilegedService() {
            override fun startRun(runPlanJson: String?): Boolean {
                payloads += runPlanWireJson.decodeFromString<RunPlanPayload>(requireNotNull(runPlanJson))
                runner.finishRun(RunOutcome.COMPLETED, null)
                return true
            }
        }
        runner = port(this, service = service, piDir = piDir).first

        assertEquals(RunnerCommandResult.Accepted, runner.start(plan()))
        assertEquals(RunnerCommandResult.Accepted, runner.start(plan()))
        assertEquals(2, payloads.size)
        assertTrue(payloads[0].resourceRevision.isNotEmpty())
        assertEquals(payloads[0].resourcePaths, payloads[1].resourcePaths)
        assertEquals(payloads[0].resourceRevision, payloads[1].resourceRevision)

        File(piDir, ".resource-version").writeText("20261126-040000")
        assertEquals(RunnerCommandResult.Accepted, runner.start(plan()))
        assertEquals(3, payloads.size)
        assertEquals(payloads[0].resourcePaths, payloads[2].resourcePaths)
        assertNotEquals(payloads[0].resourceRevision, payloads[2].resourceRevision)
    }

    @Test
    fun `shouldReloadResource triggers when revision changes even with identical paths`() {
        val paths = listOf("/sdcard/pi/resource/base")
        assertFalse(
            MaaRunner.shouldReloadResource(
                hasResource = true,
                loadedPaths = paths,
                loadedRevision = "rev-1",
                targetPaths = paths,
                targetRevision = "rev-1",
            ),
        )
        assertTrue(
            MaaRunner.shouldReloadResource(
                hasResource = true,
                loadedPaths = paths,
                loadedRevision = "rev-1",
                targetPaths = paths,
                targetRevision = "rev-2",
            ),
        )
        assertTrue(
            MaaRunner.shouldReloadResource(
                hasResource = true,
                loadedPaths = paths,
                loadedRevision = "rev-1",
                targetPaths = listOf("/sdcard/pi/resource/other"),
                targetRevision = "rev-1",
            ),
        )
        assertTrue(
            MaaRunner.shouldReloadResource(
                hasResource = false,
                loadedPaths = paths,
                loadedRevision = "rev-1",
                targetPaths = paths,
                targetRevision = "rev-1",
            ),
        )
    }
}
