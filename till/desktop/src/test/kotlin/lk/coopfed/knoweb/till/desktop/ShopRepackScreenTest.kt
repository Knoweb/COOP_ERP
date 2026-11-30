package lk.coopfed.knoweb.till.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import lk.coopfed.knoweb.till.core.TillService
import lk.coopfed.knoweb.till.core.id.UuidV7
import lk.coopfed.knoweb.till.core.model.DeviceIdentity
import lk.coopfed.knoweb.till.core.port.Central
import lk.coopfed.knoweb.till.core.port.TillClock
import lk.coopfed.knoweb.till.core.port.UploadAnswer
import lk.coopfed.knoweb.till.core.snapshot.SnapshotVerifier
import lk.coopfed.knoweb.till.db.EncryptedJvmDatabase
import lk.coopfed.knoweb.till.db.SqlTillStore
import lk.coopfed.knoweb.till.peripherals.jvm.PreviewFolderPrinter
import lk.coopfed.knoweb.till.render.SkiaReceiptRasteriser
import lk.coopfed.knoweb.till.sync.Argon2PinVerifier
import lk.coopfed.knoweb.till.sync.JdkEd25519Verifier
import lk.coopfed.knoweb.till.ui.ShopRepackScreen
import lk.coopfed.knoweb.till.ui.TillController
import lk.coopfed.knoweb.till.ui.TillTheme

@OptIn(ExperimentalTestApi::class)
class ShopRepackScreenTest {

    private class RepackTestCentral(private val primaryTill: Boolean) : Central {
        private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

        override suspend fun enrol(
            serverUrl: String,
            deviceId: String,
            code: String,
            hardwareSerial: String,
            appVersion: String,
        ): JsonObject = buildJsonObject {
            put("device_id", "0190f0de-0000-7000-8000-0000000c0001")
            put("owner_entity_id", "0190f0de-0000-7000-8000-0000000000e3")
            put("location_id", "0190f0de-0000-7000-8000-000000000132")
            put("till_position_id", "0190f0de-0000-7000-8000-0000000d0001")
            put("position_no", if (primaryTill) 1 else 2)
            put("primary_till", primaryTill)
            putJsonObject("credential") {
                put("client_id", "device-test")
                put("client_secret", "not-a-secret")
                put("token_endpoint", "http://localhost/token")
            }
            put("next_device_seq", 1)
            putJsonArray("series") {
                add(buildJsonObject {
                    put("series_id", "0190f0de-0000-7000-8000-0000000e0001")
                    put("doc_type_code", "RCT")
                    put("scope", "TILL_POSITION")
                    put("prefix", if (primaryTill) "M101-S01-T1-RCT" else "M101-S01-T2-RCT")
                    put("next_number", 1)
                })
            }
            putJsonObject("snapshot") { put("version", 0); put("full_snapshot_required", true) }
            putJsonObject("signing_key") {
                put("key_id", "test")
                put("algorithm", "Ed25519")
                put("public_key", Base64.getEncoder().encodeToString(keys.public.encoded))
            }
        }

        override fun identify(device: DeviceIdentity) {}
        override suspend fun snapshot(since: Long): JsonObject = buildJsonObject { }
        override suspend fun upload(batch: JsonObject): UploadAnswer = UploadAnswer.Acknowledged(0, 0, null)
        override suspend fun heartbeat(report: JsonObject): JsonObject = buildJsonObject { }
    }

    private fun setupController(primaryTill: Boolean = true): TillController {
        val home = Files.createTempDirectory("repack-test")
        val driver = EncryptedJvmDatabase.open(home.resolve("till.db"), "0f".repeat(32))
        val zone = TimeZone.of("Asia/Colombo")
        val ids = UuidV7({ System.currentTimeMillis() })
        val service = TillService(
            SqlTillStore(driver), RepackTestCentral(primaryTill), SnapshotVerifier(JdkEd25519Verifier), Argon2PinVerifier,
            object : TillClock {
                override fun now() = Clock.System.now()
                override val zone = zone
            },
            ids, "0.1.0",
            trialCashierAllowed = true,
        )
        runBlocking {
            service.start()
            service.enrol("http://localhost:8080", "0190f0de-0000-7000-8000-0000000c0001", "TESTCODE", "DESKTOP-T1")
        }
        return TillController(
            service, PreviewFolderPrinter(home.resolve("print")), SkiaReceiptRasteriser(),
            CoroutineScope(SupervisorJob() + Dispatchers.Default), zone, syncEveryMillis = 3_600_000,
        )
    }

    @Test
    fun repackValidation_quantityZero_disablesButtonAndDisplaysError() = runComposeUiTest {
        val controller = setupController(primaryTill = true)
        setContent {
            TillTheme {
                ShopRepackScreen(controller)
            }
        }

        // Initially with default qty = "10", button is enabled
        onNodeWithText("Execute Repack").assertIsEnabled()

        // Replace quantity with 0
        val qtyField = onNode(hasSetTextAction() and hasText("10"))
        qtyField.performTextReplacement("0")

        // Button must now be disabled
        onNodeWithText("Execute Repack").assertIsNotEnabled()
        // Error message must be visible
        onNodeWithText("Quantity must be greater than zero").assertExists()

        // Clicking disabled button must not trigger submission
        onNodeWithText("Execute Repack").performClick()
        assertEquals(0L, controller.status.pendingFacts)
    }

    @Test
    fun repackValidation_negativeQuantity_disablesButtonAndDisplaysError() = runComposeUiTest {
        val controller = setupController(primaryTill = true)
        setContent {
            TillTheme {
                ShopRepackScreen(controller)
            }
        }

        val qtyField = onNode(hasSetTextAction() and hasText("10"))
        qtyField.performTextReplacement("-3.5")

        onNodeWithText("Execute Repack").assertIsNotEnabled()
        onNodeWithText("Quantity must be greater than zero").assertExists()
    }

    @Test
    fun repackValidation_invalidText_disablesButtonAndDisplaysError() = runComposeUiTest {
        val controller = setupController(primaryTill = true)
        setContent {
            TillTheme {
                ShopRepackScreen(controller)
            }
        }

        val qtyField = onNode(hasSetTextAction() and hasText("10"))
        qtyField.performTextReplacement("abc")

        onNodeWithText("Execute Repack").assertIsNotEnabled()
        onNodeWithText("Quantity must be a valid number").assertExists()
    }

    @Test
    fun repackValidation_emptyQuantity_disablesButtonWithoutInlineError() = runComposeUiTest {
        val controller = setupController(primaryTill = true)
        setContent {
            TillTheme {
                ShopRepackScreen(controller)
            }
        }

        val qtyField = onNode(hasSetTextAction() and hasText("10"))
        qtyField.performTextReplacement("")

        onNodeWithText("Execute Repack").assertIsNotEnabled()
        // No error message while blank
        onAllNodesWithText("Quantity must be greater than zero").assertCountEquals(0)
        onAllNodesWithText("Quantity must be a valid number").assertCountEquals(0)
    }

    @Test
    fun repackValidation_validPositiveQuantity_enablesButtonAndClearsError() = runComposeUiTest {
        val controller = setupController(primaryTill = true)
        setContent {
            TillTheme {
                ShopRepackScreen(controller)
            }
        }

        val qtyField = onNode(hasSetTextAction() and hasText("10"))
        // First set to 0 to trigger error
        qtyField.performTextReplacement("0")
        onNodeWithText("Execute Repack").assertIsNotEnabled()
        onNodeWithText("Quantity must be greater than zero").assertExists()

        // Then find the updated field with text "0" and replace with valid positive quantity 15.5
        val updatedQtyField = onNode(hasSetTextAction() and hasText("0"))
        updatedQtyField.performTextReplacement("15.5")
        onNodeWithText("Execute Repack").assertIsEnabled()
        onAllNodesWithText("Quantity must be greater than zero").assertCountEquals(0)
    }

    @Test
    fun repackValidation_secondaryTill_alwaysDisablesButton() = runComposeUiTest {
        val controller = setupController(primaryTill = false)
        assertFalse(controller.isPrimaryTill)

        setContent {
            TillTheme {
                ShopRepackScreen(controller)
            }
        }

        // Secondary till warning must be visible
        onNodeWithText("Warning: This is a secondary till. Repack operations cannot be issued on this device.").assertExists()

        // Even with default positive quantity, Execute Repack button is disabled
        onNodeWithText("Execute Repack").assertIsNotEnabled()
    }
}
