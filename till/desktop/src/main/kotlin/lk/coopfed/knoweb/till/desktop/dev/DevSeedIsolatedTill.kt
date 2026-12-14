package lk.coopfed.knoweb.till.desktop.dev

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import lk.coopfed.knoweb.till.core.TillPolicy
import lk.coopfed.knoweb.till.core.model.DeviceIdentity
import lk.coopfed.knoweb.till.core.snapshot.SnapshotRow
import lk.coopfed.knoweb.till.core.snapshot.SnapshotState
import lk.coopfed.knoweb.till.db.EncryptedJvmDatabase
import lk.coopfed.knoweb.till.db.NativeSqlite
import lk.coopfed.knoweb.till.db.SqlTillStore
import lk.coopfed.knoweb.till.desktop.DesktopConfig
import lk.coopfed.knoweb.till.desktop.PrivateFileKeyVault
import lk.coopfed.knoweb.till.desktop.WindowsDpapiKeyVault

/**
 * Seeds a completely isolated, disposable test till database (primary or secondary)
 * with documented demo operators, shop SKUs, and prices without requiring Docker or a running backend.
 *
 * Usage:
 *   .\gradlew.bat :desktop:devSeedIsolatedTill -Ptill.position=1   (primary till)
 *   .\gradlew.bat :desktop:devSeedIsolatedTill -Ptill.position=2   (secondary till)
 */
fun main(args: Array<String>) {
    val positionNo = System.getProperty("till.position")?.toIntOrNull()
        ?: System.getenv("TILL_POSITION_NO")?.toIntOrNull()
        ?: if (args.isNotEmpty()) args[0].toIntOrNull() ?: 1 else 1
    val isPrimary = positionNo == 1
    val defaultDir = if (isPrimary) "build/disposable-till-primary" else "build/disposable-till-secondary"
    val homeDir = System.getenv("COOP_TILL_HOME")?.let { Paths.get(it) } ?: Paths.get(defaultDir)
    seedIsolatedTill(homeDir.toAbsolutePath().normalize(), positionNo, isPrimary)
}

fun seedIsolatedTill(homeDir: Path, positionNo: Int, isPrimary: Boolean) {
    println("=================================================================")
    println("Seeding isolated Desktop Till test environment")
    println("Folder:       $homeDir")
    println("Position:     #$positionNo")
    println("Role:         ${if (isPrimary) "PRIMARY TILL (Authorized for shop operations)" else "SECONDARY TILL (Restricted from shop operations)"}")
    println("=================================================================")

    Files.createDirectories(homeDir)

    // 1. Write trial price book (prices.csv)
    val pricesCsv = listOf(
        "# sku_id or barcode,price",
        "4790000000013,1250.00",
        "4790000000020,385.50",
        "4790000000037,250.00",
    ).joinToString("\n")
    Files.writeString(homeDir.resolve("prices.csv"), pricesCsv)

    // 2. Write enrol prefill properties
    val prefill = listOf(
        "server=http://localhost:8080",
        "device_id=0190f0de-0000-7000-8000-0000000c000$positionNo",
        "code=TESTCODE",
        "hardware_serial=DESKTOP-TRIAL-S01-POS$positionNo",
        "trial_cashier=true",
    ).joinToString("\n")
    Files.writeString(homeDir.resolve("enrol-prefill.properties"), prefill)

    // 3. Open encrypted SQLite database using the OS key vault
    val databasePath = homeDir.resolve("till.db")
    val vault = if (DesktopConfig.isWindows) {
        WindowsDpapiKeyVault(homeDir, databasePath)
    } else {
        PrivateFileKeyVault(homeDir, databasePath)
    }
    val key = vault.databaseKey()
    NativeSqlite.useInstalledCopy(homeDir)

    EncryptedJvmDatabase.open(databasePath, key).use { driver ->
        val store = SqlTillStore(driver)

        // 4. Seed DeviceIdentity (isolated loopback endpoint cannot reach live Central)
        val isolatedServerUrl = System.getenv("COOP_TILL_ISOLATED_SERVER_URL")
            ?.trim()?.takeIf { it.isNotEmpty() } ?: "http://127.0.0.1:59999"
        val identity = DeviceIdentity(
            serverUrl = isolatedServerUrl,
            deviceId = "0190f0de-0000-7000-8000-0000000c000$positionNo",
            hardwareSerial = "DESKTOP-TRIAL-S01-POS$positionNo",
            ownerEntityId = "0190f0de-0000-7000-8000-0000000000e3",
            locationId = "0190f0de-0000-7000-8000-000000000132",
            tillPositionId = "0190f0de-0000-7000-8000-0000000d000$positionNo",
            positionNo = positionNo,
            primaryTill = isPrimary,
            clientId = "device-test",
            clientSecret = "not-a-secret",
            tokenEndpoint = "$isolatedServerUrl/token",
            signingKeyId = "dev-key-1",
            signingPublicKey = "dev-public-key",
            receiptSeriesId = "0190f0de-0000-7000-8000-0000000e000$positionNo",
            receiptPrefix = "M101-S01-T$positionNo-RCT",
            cprSeriesId = "0190f0de-0000-7000-8000-0000000f000$positionNo",
            cprPrefix = "M101-S01-T$positionNo-CPR",
        )

        store.putSetting("device", Json.encodeToString(DeviceIdentity.serializer(), identity))
        store.putSetting("next_device_seq", "1")
        store.putSetting("next_receipt_number", "1")
        store.putSetting("next_doc_number:CPR", "1")
        store.putSetting("enrolled_at", System.currentTimeMillis().toString())
        store.putSetting("trial_operator_id", "0190f0de-0000-7000-8000-000000000099")
        store.putSetting("operators_seen", "true")

        // 5. Seed SnapshotState with demo location, SKUs, prices, and operators
        val rows = mutableListOf<SnapshotRow>()

        // Location: Kuliyapitiya town shop (S01)
        rows.add(
            SnapshotRow(
                "location", "0190f0de-0000-7000-8000-000000000132", null,
                buildJsonObject {
                    put("location_code", "S01")
                    put("name_en", "Kuliyapitiya town shop")
                    put("name_si", "කුලියාපිටිය නගර වෙළඳසැල")
                    put("language", "si")
                },
            ),
        )

        // SKUs
        rows.add(
            SnapshotRow(
                "sku", "0190f0de-0000-7000-8000-0000000a0001", null,
                buildJsonObject {
                    put("sku_code", "RICE")
                    put("status", "ACTIVE")
                    put("short_name_en", "Samba Rice 5kg")
                    put("short_name_si", "සම්බා සහල් 5kg")
                    put("base_uom_code", "EA")
                    put("sold_by_weight", false)
                    put("batch_tracked", true)
                    put("expiry_tracked", true)
                    put("has_printed_mrp", true)
                    putJsonArray("barcodes") { add(buildJsonObject { put("barcode", "4790000000013") }) }
                },
            ),
        )
        rows.add(
            SnapshotRow(
                "sku", "0190f0de-0000-7000-8000-0000000a0002", null,
                buildJsonObject {
                    put("sku_code", "DHAL")
                    put("status", "ACTIVE")
                    put("short_name_en", "Mysore Dhal 1kg")
                    put("short_name_si", "මයිසූර් පරිප්පු 1kg")
                    put("base_uom_code", "EA")
                    put("sold_by_weight", false)
                    put("batch_tracked", true)
                    put("expiry_tracked", false)
                    put("has_printed_mrp", false)
                    putJsonArray("barcodes") { add(buildJsonObject { put("barcode", "4790000000020") }) }
                },
            ),
        )
        rows.add(
            SnapshotRow(
                "sku", "0190f0de-0000-7000-8000-0000000a0003", null,
                buildJsonObject {
                    put("sku_code", "SUGR")
                    put("status", "ACTIVE")
                    put("short_name_en", "White Sugar 1kg")
                    put("short_name_si", "සුදු සීනි 1kg")
                    put("base_uom_code", "EA")
                    put("sold_by_weight", false)
                    put("batch_tracked", false)
                    put("expiry_tracked", false)
                    put("has_printed_mrp", false)
                    putJsonArray("barcodes") { add(buildJsonObject { put("barcode", "4790000000037") }) }
                },
            ),
        )

        // Prices
        rows.add(
            SnapshotRow(
                "price", "p1", null,
                buildJsonObject {
                    put("sku_id", "0190f0de-0000-7000-8000-0000000a0001")
                    put("unit_price", "1250.00")
                },
            ),
        )
        rows.add(
            SnapshotRow(
                "price", "p2", null,
                buildJsonObject {
                    put("sku_id", "0190f0de-0000-7000-8000-0000000a0002")
                    put("unit_price", "385.50")
                },
            ),
        )
        rows.add(
            SnapshotRow(
                "price", "p3", null,
                buildJsonObject {
                    put("sku_id", "0190f0de-0000-7000-8000-0000000a0003")
                    put("unit_price", "250.00")
                },
            ),
        )

        // Operators:
        // 1) Kamal Perera (Supervisor / Manager) — PIN 5678 — Holds SHOP_MGMT_PERMISSIONS
        rows.add(
            SnapshotRow(
                "operator", "0190f0de-0000-7000-8000-000000000236", null,
                buildJsonObject {
                    put("display_name", "Kamal Perera (Supervisor)")
                    put("language", "si")
                    put("pin_hash", "\$argon2id\$v=19\$m=65536,t=3,p=2\$908LNOIyKO6h79VZQmL3TA\$qZ7GKCe9DXMDVBK8w4p2u9fjfohvVFs/M2vH1syzfcQ")
                    putJsonArray("permissions") {
                        (TillPolicy.SHOP_MGMT_PERMISSIONS + setOf(
                            TillPolicy.RECEIPT_ISSUE_PERMISSION,
                            TillPolicy.SUPERVISOR_PERMISSION,
                            "pos.session.manage",
                        )).forEach { add(JsonPrimitive(it)) }
                    }
                },
            ),
        )
        // 2) Nimali Jayawardena (Cashier) — PIN 1234 — Holds pos.receipt.issue only
        rows.add(
            SnapshotRow(
                "operator", "0190f0de-0000-7000-8000-000000000235", null,
                buildJsonObject {
                    put("display_name", "Nimali Jayawardena (Cashier)")
                    put("language", "si")
                    put("pin_hash", "\$argon2id\$v=19\$m=65536,t=3,p=2\$YKJZ+HhfOVd56BBEjJSQog\$rSa2t8Zor0Ml+6eOsWnoXzGZd2dXY40RamtRuM3Nk5o")
                    putJsonArray("permissions") {
                        listOf(TillPolicy.RECEIPT_ISSUE_PERMISSION, "pos.session.manage").forEach { add(JsonPrimitive(it)) }
                    }
                },
            ),
        )

        // Demo Khata Customer Accounts (TILL-SELL-08; non-PII subset matching CustomerSnapshotContributor)
        rows.add(
            SnapshotRow(
                "customer", "0190f0de-0000-7000-8000-000000010001", null,
                buildJsonObject {
                    put("display_name", "Sita Kumari")
                    put("display_name_si", "සීතා කුමාරි")
                    put("display_name_ta", "சீதா குமாரி")
                    put("language", "si")
                    put("phone", "0771234567")
                    put("account_id", "0190f0de-0000-7000-8000-000000020001")
                    put("account_no", "A00001")
                    put("credit_limit", "15000.00")
                    put("balance", "1000.00")
                    put("offline_cap", "5000.00")
                    put("hard_block", true)
                    put("status", "OPEN")
                    putJsonArray("tags") { add(JsonPrimitive("regular")) }
                },
            ),
        )
        rows.add(
            SnapshotRow(
                "customer", "0190f0de-0000-7000-8000-000000010002", null,
                buildJsonObject {
                    put("display_name", "Nimal Perera")
                    put("display_name_si", "නිමල් පෙරේරා")
                    put("language", "si")
                    put("phone", "0719876543")
                    put("account_id", "0190f0de-0000-7000-8000-000000020002")
                    put("account_no", "A00002")
                    put("credit_limit", "5000.00")
                    put("balance", "4500.00")
                    put("offline_cap", "3000.00")
                    put("hard_block", true)
                    put("status", "OPEN")
                    putJsonArray("tags") { add(JsonPrimitive("hard-block")) }
                },
            ),
        )
        rows.add(
            SnapshotRow(
                "customer", "0190f0de-0000-7000-8000-000000010003", null,
                buildJsonObject {
                    put("display_name", "Kamala Wijeratne")
                    put("display_name_si", "කමලා විජේරත්න")
                    put("language", "si")
                    put("phone", "0765551122")
                    put("account_id", "0190f0de-0000-7000-8000-000000020003")
                    put("account_no", "A00003")
                    put("credit_limit", "5000.00")
                    put("balance", "4800.00")
                    put("offline_cap", "3000.00")
                    put("hard_block", false)
                    put("status", "OPEN")
                    putJsonArray("tags") { add(JsonPrimitive("soft-limit")) }
                },
            ),
        )
        rows.add(
            SnapshotRow(
                "customer", "0190f0de-0000-7000-8000-000000010004", null,
                buildJsonObject {
                    put("display_name", "Sunil Bandara")
                    put("display_name_si", "සුනිල් බණ්ඩාර")
                    put("language", "si")
                    put("phone", "0724449988")
                    put("account_id", "0190f0de-0000-7000-8000-000000020004")
                    put("account_no", "A00004")
                    put("credit_limit", "10000.00")
                    put("balance", "2200.00")
                    put("offline_cap", "3000.00")
                    put("hard_block", true)
                    put("status", "SUSPENDED")
                    putJsonArray("tags") {}
                },
            ),
        )

        val tables = rows.groupBy { it.table }.mapValues { (_, r) -> r.associateBy { it.rowId } }
        val snapshotState = SnapshotState(1L, tables, emptyList())
        store.saveSnapshot(snapshotState)
    }

    println("Seeding completed successfully.")
    println("Demo Operators available:")
    println("  - Kamal Perera (Supervisor): PIN 5678 [Shop Management Authorized]")
    println("  - Nimali Jayawardena (Cashier): PIN 1234 [Sales & Khata Authorized / Shop Management Restricted]")
    println("  - Trial Cashier: One-click sign-in button [Shop Management Authorized]")
    println("Demo Khata Customer Accounts:")
    println("  - A00001 Sita Kumari (0771234567): OPEN, balance LKR 1,000.00, limit LKR 15,000.00, offline cap LKR 5,000.00, hard block ON")
    println("  - A00002 Nimal Perera (0719876543): OPEN, balance LKR 4,500.00, limit LKR 5,000.00, offline cap LKR 3,000.00, hard block ON")
    println("  - A00003 Kamala Wijeratne (0765551122): OPEN, balance LKR 4,800.00, limit LKR 5,000.00, offline cap LKR 3,000.00, soft limit")
    println("  - A00004 Sunil Bandara (0724449988): SUSPENDED, balance LKR 2,200.00, limit LKR 10,000.00 (repayments allowed, charges blocked)")
    println("Demo SKUs in catalogue:")
    println("  - 4790000000013 (RICE): Samba Rice 5kg (LKR 1,250.00) [Batch + Expiry + Printed MRP required on GRN]")
    println("  - 4790000000020 (DHAL): Mysore Dhal 1kg (LKR 385.50) [Batch required on GRN; Expiry/MRP optional]")
    println("  - 4790000000037 (SUGR): White Sugar 1kg (LKR 250.00) [Batch/Expiry/MRP optional on GRN]")
}
