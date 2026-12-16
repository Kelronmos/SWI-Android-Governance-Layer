package com.example

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.example.swi.audit.AuditRepository
import com.example.swi.boot.BootDiagnosticCoordinator
import com.example.swi.boot.DeviceObservation
import com.example.swi.boot.DiagnosticChecksRunner
import com.example.swi.boot.SwiClock
import com.example.swi.core.CheckStatus
import com.example.swi.core.DiagnosticOutcome
import com.example.swi.notifications.BootNotificationManager
import com.example.swi.sentinel.SentinelVerifier
import com.example.ui.theme.SwiUniversalTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.swi.universal.BootReceiver
import org.swi.universal.BootState
import org.swi.universal.DiagnosticStateMachine
import org.swi.universal.StartupDiagnosticWorker
import org.swi.universal.TransitionResult
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SwiAndroidBootAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `boot receiver schedules StartupDiagnosticWorker via WorkManager without launching activity`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val shadowApp = shadowOf(context)
        val receiver = BootReceiver()

        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        // Must NEVER auto-start MainActivity or any other Activity on boot
        assertNull(shadowApp.nextStartedActivity)

        val workInfos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(StartupDiagnosticWorker.UNIQUE_WORK_NAME)
            .get()
        assertEquals(1, workInfos.size)
        assertTrue(
            workInfos.first().state in setOf(
                WorkInfo.State.ENQUEUED,
                WorkInfo.State.RUNNING,
                WorkInfo.State.SUCCEEDED
            )
        )
        assertTrue(workInfos.first().tags.contains(StartupDiagnosticWorker.WORK_TAG))

        // Wait cleanly on real wall time for synchronous test worker coroutine to finish
        val coordinator = com.example.swi.SwiServiceLocator.getInstance(context).bootCoordinator
        var spins = 0
        while (coordinator.isRunActive() && spins < 100) {
            Thread.sleep(20L)
            spins++
        }
    }

    @Test
    fun `startup diagnostic worker executes bounded run and persists record across AuditRepository reload`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val coordinator = com.example.swi.SwiServiceLocator.getInstance(context).bootCoordinator
        var spins = 0
        while (coordinator.isRunActive() && spins < 100) {
            Thread.sleep(20L)
            spins++
        }

        val worker = TestListenableWorkerBuilder<StartupDiagnosticWorker>(context)
            .setInputData(
                workDataOf(
                    StartupDiagnosticWorker.KEY_TRIGGER to Intent.ACTION_BOOT_COMPLETED,
                    StartupDiagnosticWorker.KEY_RUN_ID to "swi-worker-test-1",
                    // Attempt to loosen bounds above 9.4s: worker must clamp strictly to <= 9400ms
                    StartupDiagnosticWorker.KEY_NORMAL_TARGET_MS to 60_000L,
                    StartupDiagnosticWorker.KEY_ABSOLUTE_DEADLINE_MS to 120_000L
                )
            )
            .build()

        val result = worker.doWork()
        assertTrue(result is ListenableWorker.Result.Success)
        val output = (result as ListenableWorker.Result.Success).outputData
        assertEquals("swi-worker-test-1", output.getString(StartupDiagnosticWorker.KEY_RUN_ID))
        assertEquals(BootState.COMPLETED.name, output.getString(StartupDiagnosticWorker.KEY_TERMINAL_STATE))
        assertFalse(output.getBoolean(StartupDiagnosticWorker.KEY_TIMED_OUT, true))

        // Verify persistence across fresh AuditRepository instantiation (process restart simulation)
        val reloadedRepo = AuditRepository(context)
        val persisted = reloadedRepo.diagnosticRecords.value.firstOrNull { it.runId == "swi-worker-test-1" }
        assertNotNull(persisted)
        assertEquals(Intent.ACTION_BOOT_COMPLETED, persisted!!.trigger)
        assertEquals(StartupDiagnosticWorker.NORMAL_TARGET_MS, persisted.normalTargetMs)
        assertEquals(StartupDiagnosticWorker.ABSOLUTE_DEADLINE_MS, persisted.absoluteDeadlineMs)
        assertEquals(BootState.COMPLETED, persisted.stateTransitions.last().destinationState)
    }

    @Test
    fun `diagnostic state machine tracks full path plus failure and timeout paths`() {
        val sm = DiagnosticStateMachine("run-sm-1", 10L)
        assertEquals(BootState.ANDROID_BOOTED, sm.currentState)
        assertTrue(sm.canAcceptLateWorkerUpdate())

        assertTrue(sm.transitionTo(BootState.SWI_INITIALIZING, "init", 20L, "ref", "OK") is TransitionResult.Accepted)
        assertTrue(sm.markStartupRestricted("OEM restricted", 30L) is TransitionResult.Accepted)
        assertEquals(BootState.STARTUP_RESTRICTED, sm.currentState)

        val smTimeout = DiagnosticStateMachine("run-sm-2", 0L)
        assertTrue(smTimeout.transitionTo(BootState.SWI_INITIALIZING, "init", 10L, "ref", "OK") is TransitionResult.Accepted)
        assertTrue(smTimeout.markTimeout(9400L, 9401L) is TransitionResult.Accepted)
        assertFalse(smTimeout.canAcceptLateWorkerUpdate())
        assertTrue(smTimeout.transitionTo(BootState.DEVICE_OBSERVED, "late", 9500L, "ref", "LATE") is TransitionResult.Rejected)

        val smPerm = DiagnosticStateMachine("run-sm-3", 0L)
        assertTrue(smPerm.markPermissionMissing("POST_NOTIFICATIONS", 5L) is TransitionResult.Accepted)
        assertEquals(BootState.PERMISSION_MISSING, smPerm.currentState)
    }

    @Test
    fun `notification manager suppresses duplicates and detects denied permission on Android 13+`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val manager = BootNotificationManager(context)
        val shadowApp = shadowOf(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = shadowOf(nm)

        val deniedResult = manager.publishBootSummary(
            runId = "run-denied",
            outcome = DiagnosticOutcome.DEGRADED
        )
        assertFalse(deniedResult.published)
        assertEquals(BootState.NOTIFICATION_UNAVAILABLE, deniedResult.state)

        shadowApp.grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val first = manager.publishBootSummary(
            runId = "run-dup-1",
            outcome = DiagnosticOutcome.DEGRADED
        )
        assertTrue(first.published)
        assertEquals(1, shadowNm.allNotifications.size)

        val dup = manager.publishBootSummary(
            runId = "run-dup-1",
            outcome = DiagnosticOutcome.DEGRADED
        )
        assertFalse(dup.published)
        assertEquals(1, shadowNm.allNotifications.size)

        val late = manager.publishBootSummary(
            runId = "run-late-2",
            outcome = DiagnosticOutcome.READY,
            isCancelledOrLate = true
        )
        assertFalse(late.published)
        assertEquals(BootState.DIAGNOSTIC_CANCELLED, late.state)
    }

    @Test
    fun `boot diagnostic enforces hard execution deadline and classifies incomplete checks as UNKNOWN`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val notificationManager = BootNotificationManager(context)

        var fakeMonotonic = 1000L
        val clock = object : SwiClock {
            override fun monotonicMillis(): Long = fakeMonotonic
            override fun wallEpochMillis(): Long = 1_700_000_000_000L
        }

        val slowRunner = object : DiagnosticChecksRunner {
            override suspend fun observeDevice(): DeviceObservation {
                fakeMonotonic += 100L
                return DeviceObservation(
                    manufacturer = "samsung",
                    model = "SM-A127F",
                    androidRelease = "13",
                    androidApi = 33,
                    supportedAbis = listOf("arm64-v8a"),
                    primaryAbi = "arm64-v8a",
                    appVersionName = "0.2.0",
                    appVersionCode = 2,
                    applicationId = "org.swi.universal",
                    apkSigningSha256 = "abc123",
                    notificationPermissionGranted = true,
                    notificationsEnabledInSystem = true,
                    backgroundRestricted = false,
                    ignoringBatteryOptimizations = false,
                    networkStateLabel = "WIFI_CONNECTED",
                    checkStatus = CheckStatus.PASS,
                    limitations = emptyList()
                )
            }

            override suspend fun verifySentinel(): Pair<CheckStatus, CheckStatus> {
                delay(500L)
                return CheckStatus.PASS to CheckStatus.PASS
            }

            override suspend fun checkComponentRegistry(): Pair<CheckStatus, List<String>> {
                return CheckStatus.PASS to emptyList()
            }
        }

        val coordinator = BootDiagnosticCoordinator(
            checksRunner = slowRunner,
            notificationManager = notificationManager,
            clock = clock
        )

        val record = coordinator.runDiagnostic(
            trigger = "TEST_TIMEOUT",
            absoluteDeadlineMs = 150L,
            normalTargetMs = 100L
        )
        assertNotNull(record)
        assertTrue(record!!.timedOut)
        assertEquals(DiagnosticOutcome.UNKNOWN, record.result)
        assertEquals(CheckStatus.UNKNOWN, record.sentinelIntegrationStatus)
        assertEquals("NOT_GRANTED", record.authorization)
    }

    @Test
    fun `sentinel verifier verifies local test fixture and detects tamper without mutating file`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val verifier = SentinelVerifier(context)
        verifier.clearLocalTestEvidence()

        // Empty -> UNKNOWN + NOT_CONNECTED
        val emptyReport = verifier.verify()
        assertEquals(CheckStatus.NOT_CONNECTED, emptyReport.sentinelCheckStatus)
        assertEquals(CheckStatus.UNKNOWN, emptyReport.evidenceCheckStatus)

        // Fixture created -> evidence PASS, external Sentinel still NOT_CONNECTED
        verifier.createLocalTestEvidenceSnapshot("SM-A127F", 33)
        val verifiedReport = verifier.verify()
        assertEquals(CheckStatus.PASS, verifiedReport.evidenceCheckStatus)
        assertEquals(CheckStatus.NOT_CONNECTED, verifiedReport.sentinelCheckStatus)

        // Tamper -> FAIL without altering file back
        assertTrue(verifier.simulateLocalTamperForTest())
        val tamperedReport = verifier.verify()
        assertEquals(CheckStatus.FAIL, tamperedReport.evidenceCheckStatus)

        verifier.clearLocalTestEvidence()
    }

    @Test
    fun `privacy check ensures no embedded Gemini API key in BuildConfig`() {
        val fields = BuildConfig::class.java.declaredFields.map { it.name }
        assertFalse("APK BuildConfig must not expose GEMINI_API_KEY", fields.contains("GEMINI_API_KEY"))
    }

    @Test
    fun `dashboard renders honest status and navigates to diagnostics with WorkManager actions`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        composeRule.setContent {
            SwiUniversalTheme {
                SwiUniversalApp()
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_list").performScrollToNode(hasTestTag("card_diagnostics"))
        composeRule.onNodeWithTag("card_diagnostics").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("diagnostics_run_button").assertIsDisplayed()
        composeRule.onNodeWithTag("schedule_worker_button").assertIsDisplayed()
        composeRule.onNodeWithTag("simulate_boot_receiver_button").assertIsDisplayed()
    }

    @Test
    fun `qr bitmap and 1200 dpi binding jpg embed JFIF 1200 DPI headers and export via FileProvider`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val qrModule = com.example.swi.security.QrEnrolmentModule()
        val challenge = qrModule.generateChallenge("SM-A127F", nowEpochMs = 1_700_000_000_000L)
        val payload = com.example.swi.security.QrEnrolmentModule.encodePayload(challenge)

        val qrBmp = com.example.swi.security.QrCodeBitmapGenerator.generateQrMatrixBitmap(payload, sizePx = 240)
        assertEquals(240, qrBmp.width)
        assertEquals(240, qrBmp.height)

        val observation = com.example.swi.boot.DeviceObserver(context).observe()
        val spec = com.example.swi.security.MachineBindingJpgSpec(
            loggedInOperator = "operator@swi",
            operatorRole = "OPERATOR",
            activeLocalGrantsCount = 2,
            deviceObservation = observation,
            challenge = challenge,
            qrPayload = payload,
            humanVerification = com.example.swi.security.HumanVerificationBundle(
                nose = com.example.swi.security.SwiNoseCheckState(verified = true, detail = "NOSE_BASE tracked"),
                proximityTouch = com.example.swi.security.ProximityTouchCheckState(verified = true, touchHoldDurationMs = 640L, detail = "Hold 640ms"),
                fingerprint = com.example.swi.security.FingerprintCheckState(verified = true, detail = "BiometricPrompt OK")
            ),
            latestDiagnostic = null,
            recentAuditEntries = emptyList(),
            generatedAtEpochMs = 1_700_000_005_000L
        )
        val encoded = com.example.swi.security.QrCodeBitmapGenerator.generate1200DpiBindingJpg(spec, widthPx = 600)
        assertTrue(encoded.jpegBytes.size > 1024)
        assertEquals(0xFF.toByte(), encoded.jpegBytes[0])
        assertEquals(0xD8.toByte(), encoded.jpegBytes[1])
        assertEquals(1200 to 1200, com.example.swi.security.QrCodeBitmapGenerator.readJpegDpi(encoded.jpegBytes))

        val (pngFile, pngUri) = com.example.swi.security.QrTransportManager.writeShareableQrPng(context, challenge, payload)
        assertTrue(pngFile.exists())
        assertTrue(pngUri.toString().startsWith("content://org.swi.universal.fileprovider/"))

        val (artifact, jpgUri) = com.example.swi.security.QrTransportManager.write1200DpiBindingJpg(context, spec, widthPx = 600)
        assertTrue(File(artifact.filePath).exists())
        assertEquals(1200, artifact.dpiX)
        assertEquals(1200, artifact.dpiY)
        assertEquals("VERIFIED_3_OF_3", artifact.humanSummary)
        assertTrue(jpgUri.toString().startsWith("content://org.swi.universal.fileprovider/"))
    }

    @Test
    fun `connected local probes and kernels report honest observations and preserve kernel guard boundaries`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val alita = com.example.swi.security.AlitaHardwareProbe(context).probe()
        assertEquals(com.example.swi.core.IntegrationStatus.NOT_CONNECTED, alita.kernelGuardStatus)
        assertTrue(alita.limitations.isNotEmpty())

        val firefly = com.example.swi.security.FireflyLocalRouter(context).inspectRoutes()
        assertEquals(com.example.swi.core.IntegrationStatus.CONNECTED, firefly.status)
        assertTrue(firefly.scopeSummary.contains("zero approval authority"))

        val linux = com.example.swi.security.AndroidLinuxKernelProbe(context).observeKernel(
            listOf("SWI_KERNEL", "JOE", "ALITA", "SENTINEL", "FIREFLY", "CEK", "UNIVERSAL_ADAPTER")
        )
        assertEquals(com.example.swi.core.IntegrationStatus.CONNECTED, linux.status)
        assertTrue(linux.cpuCores >= 1)
        assertTrue(linux.kernelMeshConnected.contains("SWI_KERNEL"))
    }

    @Test
    fun `nist proof framework separates Dec 2026 final vs draft standards, emits 10 artifacts, and matches SHA256SUMS`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val locator = com.example.swi.SwiServiceLocator.getInstance(context)
        val obs = locator.deviceObserver.observe()
        val sentinelReport = locator.sentinelVerifier.verify()
        val alita = locator.alitaProbe.probe()
        val firefly = locator.fireflyRouter.inspectRoutes()
        val assistant = locator.assistantGovernor.inspectDeviceAssistant(context)

        val result = locator.nistFramework.runAndGenerateEvidencePackage(
            deviceObservation = obs,
            sentinelReport = sentinelReport,
            alitaReport = alita,
            fireflySnapshot = firefly,
            latestDiagnostic = locator.auditRepository.diagnosticRecords.value.firstOrNull(),
            auditEntries = locator.auditRepository.entries.value,
            assistantStatusPkg = assistant.resolvedAssistPackage
        )

        // Draft vs Final distinction for Dec 2026
        val draftStandards = result.standards.filter { it.publicationStatus == com.example.swi.nist.PublicationStatus.DRAFT }
        assertEquals(1, draftStandards.size)
        assertTrue(draftStandards.first().reference.contains("2.0"))
        assertTrue(result.standards.any { it.reference.contains("SP 800-53") && it.publicationStatus == com.example.swi.nist.PublicationStatus.FINAL })

        // Reproducibility checks pass locally; remote remains NOT_OBSERVABLE -> NOT_PROVEN overall
        val testById = result.testMatrix.associateBy { it.testId }
        assertEquals(com.example.swi.nist.ReproducibilityTestState.PASS, testById["NIST-REPRO-05"]?.state)
        assertEquals(com.example.swi.nist.ReproducibilityTestState.PASS, testById["NIST-REPRO-07"]?.state)
        assertEquals(com.example.swi.nist.ReproducibilityTestState.PASS, testById["NIST-REPRO-08"]?.state)
        assertEquals(com.example.swi.nist.ReproducibilityTestState.PASS, testById["NIST-REPRO-09"]?.state)
        assertEquals(com.example.swi.nist.ReproducibilityTestState.PASS, testById["NIST-REPRO-10"]?.state)
        assertEquals(com.example.swi.nist.ReproducibilityTestState.NOT_OBSERVABLE, testById["NIST-REPRO-11"]?.state)
        assertEquals(com.example.swi.nist.IndependentReviewOutcome.NOT_PROVEN, result.reviewOutcome)

        // All 10 deliverables written + SHA256SUMS matches actual file bytes
        assertEquals(10, result.artifacts.size)
        val outDir = File(result.outputDirectoryPath)
        val shaLines = File(outDir, "SHA256SUMS.txt").readLines().filter { it.isNotBlank() }
        assertEquals(9, shaLines.size)
        shaLines.forEach { line ->
            val parts = line.split("  ")
            assertEquals(2, parts.size)
            val expectedHash = parts[0]
            val targetFile = File(outDir, parts[1])
            assertTrue(targetFile.exists())
            assertEquals(expectedHash, SentinelVerifier.computeSha256(targetFile))
        }
    }

    @Test
    fun `qr camera 1200dpi, joe assistant governor, and nist screens render interactive controls`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        composeRule.setContent {
            SwiUniversalTheme {
                SwiUniversalApp()
            }
        }
        composeRule.waitForIdle()

        // Navigate to QR, Camera & 1200 DPI Proof
        composeRule.onNodeWithTag("dashboard_list").performScrollToNode(hasTestTag("card_qr"))
        composeRule.onNodeWithTag("card_qr").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("generate_qr_challenge_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("cast_qr_button"))
        composeRule.onNodeWithTag("cast_qr_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("share_qr_image_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("print_qr_button").performScrollTo().assertIsDisplayed()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("open_back_cam_qr_button"))
        composeRule.onNodeWithTag("open_back_cam_qr_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("open_front_cam_face_button").performScrollTo().assertIsDisplayed()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("proximity_touch_hold_pad"))
        composeRule.onNodeWithTag("proximity_touch_hold_pad").performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("verify_fingerprint_button"))
        composeRule.onNodeWithTag("verify_fingerprint_button").performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("generate_1200dpi_jpg_button"))
        composeRule.onNodeWithTag("generate_1200dpi_jpg_button").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("back_button").performClick()
        composeRule.waitForIdle()

        // Navigate to JOE Authority & Device Assistant Governor
        composeRule.onNodeWithTag("dashboard_list").performScrollToNode(hasTestTag("card_joe"))
        composeRule.onNodeWithTag("card_joe").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("bind_assistant_role_button"))
        composeRule.onNodeWithTag("bind_assistant_role_button").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("back_button").performClick()
        composeRule.waitForIdle()

        // Navigate to NIST Proof & Reproducibility
        composeRule.onNodeWithTag("dashboard_list").performScrollToNode(hasTestTag("card_nist"))
        composeRule.onNodeWithTag("card_nist").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("run_nist_repro_button").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("share_nist_manifest_button"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag("share_nist_manifest_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `kelronmos repo json parser extracts public and private repository metadata`() {
        val sampleJson = """
            [
              {
                "name": "SWI-UNIVERSAL-DASHBOARD",
                "full_name": "Kelronmos/SWI-UNIVERSAL-DASHBOARD",
                "private": true,
                "default_branch": "main",
                "language": "Kotlin",
                "updated_at": "2026-12-16T10:00:00Z",
                "html_url": "https://github.com/Kelronmos/SWI-UNIVERSAL-DASHBOARD",
                "stargazers_count": 3,
                "open_issues_count": 1
              },
              {
                "name": "swi-firefly-memory",
                "full_name": "Kelronmos/swi-firefly-memory",
                "private": false,
                "default_branch": "main",
                "language": "",
                "updated_at": "2026-12-10T08:00:00Z",
                "html_url": "https://github.com/Kelronmos/swi-firefly-memory",
                "stargazers_count": 0,
                "open_issues_count": 0
              }
            ]
        """.trimIndent()

        val parsed = com.example.swi.registry.KelronmosRepoVerifier.parseRepoListJson(sampleJson)
        assertEquals(2, parsed.size)
        assertEquals("SWI-UNIVERSAL-DASHBOARD", parsed[0].name)
        assertTrue(parsed[0].isPrivate)
        assertEquals("Kotlin", parsed[0].primaryLanguage)
        assertEquals("Multi", parsed[1].primaryLanguage)
        assertFalse(parsed[1].isPrivate)
    }

    @Test
    fun `production features start enabled and camera verification unlocks production authorization in ViewModel`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val locator = com.example.swi.SwiServiceLocator.getInstance(context)
        locator.setCameraVerified(false, "TEST_RESET")

        val vm = com.example.swi.ui.SwiDashboardViewModel(context)
        vm.revokeCameraProductionGate()
        assertTrue(vm.uiState.value.productionFeaturesEnabled)
        assertFalse(vm.uiState.value.cameraVerificationPassed)
        assertFalse(vm.uiState.value.productionAuthorization)

        val faceObs = com.example.swi.security.FacePresenceObservation(
            capturedAtEpochMs = 1_700_000_000_000L,
            faceCount = 1,
            trackingId = 7,
            noseBaseX = 140f,
            noseBaseY = 220f,
            leftEyeOpenProb = 0.95f,
            rightEyeOpenProb = 0.94f,
            smilingProb = 0.25f,
            headEulerAngleY = 1.5f,
            headEulerAngleZ = 0.5f,
            statusLabel = "LIVE_FACE_LOCKED",
            livenessNote = "NOSE_BASE tracked"
        )
        vm.confirmSwiNoseHumanProof(faceObs, noseMovementDeltaPx = 18f)

        assertTrue(vm.uiState.value.cameraVerificationPassed)
        assertTrue(vm.uiState.value.productionAuthorization)
        assertTrue(vm.uiState.value.humanVerification.nose.verified)
    }

    @Test
    fun `accept leads directly to camera verification screen and registry shows kelronmos repo verifier`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        composeRule.setContent {
            SwiUniversalTheme {
                SwiUniversalApp()
            }
        }
        composeRule.waitForIdle()

        // Dashboard -> Enrolment -> Accept -> Camera Verification screen
        composeRule.onNodeWithTag("open_welcome_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("accept_accountability_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("open_front_cam_face_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("open_back_cam_qr_button").performScrollTo().assertIsDisplayed()

        // Back to Dashboard -> Registry -> Kelronmos GitHub repo verifier controls visible
        composeRule.onNodeWithTag("back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("back_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dashboard_list").performScrollToNode(hasTestTag("card_registry"))
        composeRule.onNodeWithTag("card_registry").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("kelronmos_optional_token_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("check_kelronmos_repo_button").performScrollTo().assertIsDisplayed()
    }
}
