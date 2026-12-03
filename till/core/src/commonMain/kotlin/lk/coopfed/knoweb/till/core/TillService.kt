package lk.coopfed.knoweb.till.core

import kotlin.math.abs
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import lk.coopfed.knoweb.till.core.id.IdGenerator
import lk.coopfed.knoweb.till.core.model.Anomaly
import lk.coopfed.knoweb.till.core.model.CashMovementKind
import lk.coopfed.knoweb.till.core.model.CashMovementRecord
import lk.coopfed.knoweb.till.core.model.ClockReading
import lk.coopfed.knoweb.till.core.model.CustomerPaymentRecord
import lk.coopfed.knoweb.till.core.model.DeviceIdentity
import lk.coopfed.knoweb.till.core.model.IssuedReceipt
import lk.coopfed.knoweb.till.core.model.OutboxEntry
import lk.coopfed.knoweb.till.core.model.ParkedSaleLine
import lk.coopfed.knoweb.till.core.model.ParkedSaleRecord
import lk.coopfed.knoweb.till.core.model.ReceiptLine
import lk.coopfed.knoweb.till.core.model.SessionRecord
import lk.coopfed.knoweb.till.core.model.TenderRecord
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.money.Qty
import lk.coopfed.knoweb.till.core.port.Central
import lk.coopfed.knoweb.till.core.shop.GrnOperationInput
import lk.coopfed.knoweb.till.core.shop.RepackOperationInput
import lk.coopfed.knoweb.till.core.shop.ShopBundleBuilder
import lk.coopfed.knoweb.till.core.shop.ShopOperationBundle
import lk.coopfed.knoweb.till.core.shop.StockCountOperationInput
import lk.coopfed.knoweb.till.core.shop.StockTransferOperationInput
import lk.coopfed.knoweb.till.core.shop.WriteOffOperationInput
import lk.coopfed.knoweb.till.core.port.CentralRefused
import lk.coopfed.knoweb.till.core.port.CentralUnreachable
import lk.coopfed.knoweb.till.core.port.EventOutcome
import lk.coopfed.knoweb.till.core.port.Instruction
import lk.coopfed.knoweb.till.core.port.PinVerifier
import lk.coopfed.knoweb.till.core.port.Settings
import lk.coopfed.knoweb.till.core.port.TillClock
import lk.coopfed.knoweb.till.core.port.TillStore
import lk.coopfed.knoweb.till.core.port.UnreadablePinHash
import lk.coopfed.knoweb.till.core.port.UploadAnswer
import lk.coopfed.knoweb.till.core.sale.Basket
import lk.coopfed.knoweb.till.core.sale.ContentHash
import lk.coopfed.knoweb.till.core.sale.Facts
import lk.coopfed.knoweb.till.core.sale.TenderTooSmall
import lk.coopfed.knoweb.till.core.session.SessionRules
import lk.coopfed.knoweb.till.core.session.ZReport
import lk.coopfed.knoweb.till.core.snapshot.Catalogue
import lk.coopfed.knoweb.till.core.snapshot.CustomerAccount
import lk.coopfed.knoweb.till.core.snapshot.CustomerAccountView
import lk.coopfed.knoweb.till.core.snapshot.Language
import lk.coopfed.knoweb.till.core.snapshot.Item
import lk.coopfed.knoweb.till.core.snapshot.Operator
import lk.coopfed.knoweb.till.core.snapshot.SnapshotDelta
import lk.coopfed.knoweb.till.core.snapshot.SnapshotNotContinuous
import lk.coopfed.knoweb.till.core.snapshot.SnapshotState
import lk.coopfed.knoweb.till.core.snapshot.SnapshotVerifier
import lk.coopfed.knoweb.till.core.time.Times

/** The till cannot do this now; [message] says why in words for the cashier. */
open class TillRefusal(message: String) : Exception(message)

/** Location-series documents issue only on the primary till (doc 26 §3.7, doc 26A §8). */
class NotPrimaryTill(message: String = "Location-series operations can only be issued on the primary till") : TillRefusal(message)

/** A tender specified by the operator at checkout (doc 26 section 3.3). */
data class TenderInput(
    val kind: String,
    val amount: Money,
    val reference: String? = null,
    val tendered: Money = amount,
    val customerAccountId: String? = null,
)

/** What the status bar shows: online or not, what waits for central, the snapshot in use, what the office must know. */
data class TillStatus(
    val online: Boolean? = null,
    val pendingFacts: Long = 0,
    val snapshotVersion: Long = 0,
    val lastSyncAt: Instant? = null,
    val message: String? = null,
    /** Problems the office has not looked at yet (the local anomaly table). */
    val problems: Long = 0,
    /** What a supervisor must see: a revoke, the version floor, a stale snapshot, uploading stopped. */
    val banners: List<String> = emptyList(),
    /** Central revoked this till: it is locked, its facts are kept (doc 32 section 9). */
    val revoked: Boolean = false,
    /** The till is locked due to inactivity or lock command; operator PIN required to resume (T-09, FR-SEC-070). */
    val locked: Boolean = false,
)

/**
 * The till's use cases (doc 26, 26A; doc 32): enrol, take the snapshot, sign in, open a session,
 * sell for cash, close the session with its Z-report, and upload the facts when central can be
 * reached. It writes every fact locally first, in one transaction with the counters that number
 * it, so the till sells the same with or without a network.
 *
 * What it trusts from central (wave 2, decision 2026-10-06-wave2-till-trust-and-durability): only
 * an https server (or this PC), a snapshot signed with the enrolled key that follows the version
 * it holds, and a revoke signed with that key for this device. What it keeps: every fact until it
 * is acknowledged and then for the retention window, every refusal central reports, the PIN
 * lock-out across restarts.
 *
 * Shared by every platform; the platform hands it its ports.
 */
class TillService(
    private val store: TillStore,
    private val central: Central,
    private val verifier: SnapshotVerifier,
    private val pins: PinVerifier,
    private val clock: TillClock,
    private val ids: IdGenerator,
    private val appVersion: String,
    private val localPrices: Map<String, Money> = emptyMap(),
    private val basePolicy: TillPolicy = TillPolicy(),
    /** COOP_TILL_TRIAL_CASHIER=true: the trial's stand-in cashier may be offered (TWK-04). Off by default. */
    private val trialCashierAllowed: Boolean = false,
    /** The operator set the identity provider's address on this PC (COOP_TILL_TOKEN_ENDPOINT). */
    private val tokenEndpointSetLocally: Boolean = false,
) {
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    private val _status = MutableStateFlow(TillStatus())
    val status: StateFlow<TillStatus> = _status.asStateFlow()

    companion object {
        const val MODE_SALES = "SALES"
        const val MODE_SHOP_MGMT = "SHOP_MGMT"
        /** Resends (RESEND_FROM, 409) in one round, so a central that keeps asking cannot loop the till. */
        const val MAX_RESENDS = 3
    }

    var device: DeviceIdentity? = null
        private set
    var catalogue: Catalogue = Catalogue(SnapshotState.EMPTY, localPrices)
        private set
    var operator: Operator? = null
        private set
    @Volatile
    var isLocked: Boolean = false
        private set
    var currentMode: String = MODE_SALES
        private set

    fun trialOperatorId(): String? = store.setting(Settings.TRIAL_OPERATOR_ID)

    private var lastActivityElapsed: Long = 0L
    val idleLockDuration: Duration get() = if (currentMode == MODE_SHOP_MGMT) policy.shopMgmtIdleLock else policy.idleLock
    private var snapshotVersion = 0L
    private var operatorsSeen = false
    private var revoked = false
    /** Why the stored identity was not loaded at start (enrolled over plain http before the rule). */
    private var identityProblem: String? = null
    /** The monotonic clock when the offset, and central's server_time, were last taken (this process only). */
    private var offsetElapsedAt: Long? = null
    private var serverTimeElapsedAt: Long? = null
    private var clockRefusalNoted = false
    /** The monotonic clock and the lock-out time left then (this process only; TILLM6-07). */
    private var lockAnchor: Pair<Long, Long>? = null

    private val policy: TillPolicy get() = basePolicy.withConfig(catalogue.config)

    /** Reads what the till already knows from its database. Call once at start. */
    suspend fun start() = lock.withLock {
        val stored = store.setting(Settings.DEVICE)?.let { json.decodeFromString(DeviceIdentity.serializer(), it) }
        identityProblem = null
        if (stored != null) {
            try {
                // An identity enrolled before the https rule is refused, not used (TWK-02): re-enrol.
                ServerAddress.requireTrusted(stored.serverUrl, "The server address this till enrolled with")
                requireTokenEndpoint(stored.serverUrl, stored.tokenEndpoint)
                device = stored
                central.identify(stored)
            } catch (e: TillRefusal) {
                identityProblem = "${e.message}. The office must issue a new enrolment code; enrol this till again over https."
            }
        }
        val snapshot = store.loadSnapshot()
        snapshotVersion = snapshot.version
        catalogue = Catalogue(snapshot, localPrices, businessDate())
        operatorsSeen = store.setting(Settings.OPERATORS_SEEN) == "true" || catalogue.operators.isNotEmpty()
        revoked = store.setting(Settings.REVOKED) != null
        repairCounters()
        purgeAcknowledged()
        lastActivityElapsed = currentUptimeMs()
        publishStatus()
    }

    val isEnrolled: Boolean get() = device != null
    val isRevoked: Boolean get() = revoked
    val shopLanguage: Language get() = catalogue.shop?.language ?: Language.EN

    /** Whether the sign-in screen may offer the trial's stand-in cashier (TWK-04). */
    val trialCashierOffered: Boolean
        get() = trialCashierAllowed && !operatorsSeen && catalogue.operators.isEmpty() && !revoked

    // ================================================================= enrolment (doc 32 section 2)

    /**
     * Enrols with the one-time code from the back office. The answer gives the till its identity,
     * its credential, central's signing key, its next device sequence and its receipt series; the
     * till goes on from the higher of its own counters and central's, so re-enrolling never reuses
     * a number. Central's key is trusted on first use, over https only (decision D-1).
     *
     * Enrolling again (a new code for the same device id) also ends a revoke: the kept outbox is
     * uploaded from the last acknowledged sequence on (decision D-3).
     */
    suspend fun enrol(serverUrl: String, deviceId: String, code: String, hardwareSerial: String): DeviceIdentity {
        val server = serverUrl.trim().trimEnd('/')
        ServerAddress.requireTrusted(server, "The server address")
        val answer = central.enrol(server, deviceId.trim(), code.trim(), hardwareSerial.trim(), appVersion)
        val seriesList = answer["series"]?.jsonArray?.map { it.jsonObject }.orEmpty()
        val rct = seriesList.firstOrNull { it.str("doc_type_code") == "RCT" }
            ?: throw TillRefusal("The enrolment answer carries no receipt (RCT) series for this till position")
        val cpr = seriesList.firstOrNull { it.str("doc_type_code") == "CPR" }
        val credential = answer.getValue("credential").jsonObject
        val key = answer.getValue("signing_key").jsonObject
        val identity = DeviceIdentity(
            serverUrl = server,
            deviceId = answer.str("device_id") ?: deviceId,
            hardwareSerial = hardwareSerial,
            ownerEntityId = answer.str("owner_entity_id")!!,
            locationId = answer.str("location_id")!!,
            tillPositionId = answer.str("till_position_id")!!,
            positionNo = answer["position_no"]?.jsonPrimitive?.intOrNull,
            primaryTill = answer["primary_till"]?.jsonPrimitive?.contentOrNull == "true",
            clientId = credential.str("client_id")!!,
            clientSecret = credential.str("client_secret")!!,
            tokenEndpoint = credential.str("token_endpoint")!!,
            signingKeyId = key.str("key_id")!!,
            signingPublicKey = key.str("public_key")!!,
            receiptSeriesId = rct.str("series_id")!!,
            receiptPrefix = rct.str("prefix")!!,
            cprSeriesId = cpr?.str("series_id"),
            cprPrefix = cpr?.str("prefix"),
        )
        // The answer must not send the device's secret to another host than the one it enrolled with.
        requireTokenEndpoint(identity.serverUrl, identity.tokenEndpoint)
        lock.withLock {
            store.transaction {
                store.putSetting(Settings.DEVICE, json.encodeToString(DeviceIdentity.serializer(), identity))
                val seq = answer.getValue("next_device_seq").jsonPrimitive.long
                store.putSetting(Settings.NEXT_DEVICE_SEQ, maxOf(seq, counter(Settings.NEXT_DEVICE_SEQ)).toString())
                val number = rct.getValue("next_number").jsonPrimitive.long
                store.putSetting(Settings.NEXT_RECEIPT_NUMBER, maxOf(number, counter(Settings.NEXT_RECEIPT_NUMBER)).toString())
                if (cpr != null) {
                    val cprNumber = cpr.getValue("next_number").jsonPrimitive.long
                    val cprKey = Settings.docNumberKey("CPR")
                    store.putSetting(cprKey, maxOf(cprNumber, counter(cprKey)).toString())
                }
                store.putSetting(Settings.ENROLLED_AT, now().toEpochMilliseconds().toString())
                store.removeSetting(Settings.REVOKED)
                store.removeSetting(Settings.SYNC_STOPPED)
                store.removeSetting(Settings.BATCH_IN_FLIGHT)
            }
            device = identity
            revoked = false
            identityProblem = null
            central.identify(identity)
            publishStatus()
        }
        return identity
    }

    private fun requireTokenEndpoint(serverUrl: String, tokenEndpoint: String) {
        if (tokenEndpointSetLocally) return
        ServerAddress.requireTrusted(tokenEndpoint, "The identity provider's address in the enrolment answer")
        if (ServerAddress.host(tokenEndpoint) != ServerAddress.host(serverUrl)) {
            throw TillRefusal(
                "The enrolment answer names an identity provider on another host ($tokenEndpoint) than central ($serverUrl); " +
                    "set COOP_TILL_TOKEN_ENDPOINT on this PC if that is intended",
            )
        }
    }

    // ================================================================= the snapshot (doc 32 section 5)

    /**
     * Downloads the snapshot since the version the till holds, verifies it (the enrolled key,
     * signature, manifest, table hashes, and that it follows the version the till holds) and applies
     * it whole. A delta from another version is answered by asking for a full snapshot (since=0); a
     * snapshot that fails is refused and the till keeps selling with the one it has.
     *
     * @return the version in use afterwards
     */
    suspend fun refreshSnapshot(): Long {
        val identity = requireDevice()
        val held = lock.withLock { snapshotVersion }
        var delta = try {
            SnapshotDelta.fromJson(central.snapshot(held))
        } catch (e: CentralUnreachable) {
            lock.withLock { publishStatus(online = false, message = "Offline: selling continues; ${e.message}") }
            throw e
        }
        var manifest = verifier.verify(delta, identity.locationId, identity.signingPublicKey, identity.signingKeyId)
        try {
            verifier.continuity(manifest, held)
        } catch (e: SnapshotNotContinuous) {
            delta = SnapshotDelta.fromJson(central.snapshot(0))
            manifest = verifier.verify(delta, identity.locationId, identity.signingPublicKey, identity.signingKeyId)
            verifier.continuity(manifest, held)
        }
        lock.withLock {
            val current = store.loadSnapshot()
            // Another refresh may have applied a version meanwhile: check against what is stored now.
            verifier.continuity(manifest, current.version)
            val confirmedAt = clock.now().toEpochMilliseconds().toString()
            if (delta.version == current.version && !delta.fullSnapshotRequired) {
                store.transaction { store.putSetting(Settings.LAST_SNAPSHOT_AT, confirmedAt) }
                publishStatus(online = true, message = null)
                return current.version
            }
            val next = current.apply(delta, businessDate())
            store.transaction {
                store.saveSnapshot(next)
                store.putSetting(Settings.LAST_SNAPSHOT_AT, confirmedAt)
                if (next.table("operator").isNotEmpty()) store.putSetting(Settings.OPERATORS_SEEN, "true")
            }
            snapshotVersion = next.version
            catalogue = Catalogue(next, localPrices, businessDate())
            if (catalogue.operators.isNotEmpty()) operatorsSeen = true
            publishStatus(online = true, message = null)
            return next.version
        }
    }

    // ================================================================= signing in (26A section 8)

    /**
     * Signs [candidate] in with their PIN, checked against the Argon2id hash of the signed snapshot.
     * Wrong PINs in a row for one operator lock the whole till for the policy's time (26A section 8:
     * five, fifteen minutes). The wrong PINs are counted per operator tried, and a correct PIN
     * clears only the count of the operator who signed in, so a cashier who knows her own PIN
     * cannot reset the count against another operator by signing in between guesses (TILLM6-02).
     * The counts and the lock-out are kept in the database in the failure's transaction, so a
     * restart does not reset them, and the lock-out is an audit fact for central (TWK-03).
     */
    suspend fun signIn(candidate: Operator, pin: String) {
        val previous = lock.withLock {
            requireNotRevoked()
            requireNotLockedOut()
            operator
        }
        if (!checkPin(candidate, pin)) throw TillRefusal(lock.withLock { lockedOutMessage() } ?: "Wrong PIN")
        lock.withLock {
            val reading = clockReading()
            val identity = device
            store.transaction {
                store.removeSetting(Settings.pinFailures(candidate.userId))
                if (previous != null && previous.userId != candidate.userId && identity != null) {
                    record(
                        Facts.OPERATOR_SWITCH_EVENT,
                        reading,
                        candidate.userId,
                        Facts.operatorSwitched(identity, previous.userId, candidate.userId),
                    )
                }
            }
            operator = candidate
            isLocked = false
            lastActivityElapsed = currentUptimeMs()
            publishStatus()
        }
    }

    /**
     * Switches the active operator to [candidate] with their PIN, auditing the switch as an
     * offline fact (TILL_OPERATOR_SWITCH, audit.till_operator_switch.v1).
     */
    suspend fun switchOperator(candidate: Operator, pin: String, reason: String? = null): Operator {
        val previous = lock.withLock {
            requireDevice()
            requireNotRevoked()
            requireNotLockedOut()
            val current = operator ?: throw TillRefusal("Sign in first")
            if (current.userId == candidate.userId) {
                throw TillRefusal("${candidate.displayName} is already signed in")
            }
            current
        }
        if (!checkPin(candidate, pin)) throw TillRefusal(lock.withLock { lockedOutMessage() } ?: "Wrong PIN")
        return lock.withLock {
            val identity = requireDevice()
            val reading = clockReading()
            store.transaction {
                store.removeSetting(Settings.pinFailures(candidate.userId))
                record(
                    Facts.OPERATOR_SWITCH_EVENT,
                    reading,
                    candidate.userId,
                    Facts.operatorSwitched(identity, previous.userId, candidate.userId, reason),
                )
            }
            operator = candidate
            isLocked = false
            lastActivityElapsed = currentUptimeMs()
            publishStatus()
            candidate
        }
    }

    /**
     * Checks [pin] for [candidate] outside the lock (Argon2id takes a moment); a wrong PIN counts
     * toward the lock-out, a PIN record the till cannot read does not (TWK-10).
     */
    private suspend fun checkPin(candidate: Operator, pin: String): Boolean {
        val hash = candidate.pinHash ?: throw TillRefusal("${candidate.displayName} has no PIN set")
        val ok = try {
            pins.verify(pin, hash)
        } catch (e: UnreadablePinHash) {
            throw TillRefusal("${candidate.displayName}'s PIN record cannot be read; ask the office")
        }
        if (!ok) lock.withLock { countWrongPin(candidate) }
        return ok
    }

    private fun countWrongPin(candidate: Operator) {
        val reading = clockReading()
        val at = reading.occurredAt
        val limit = policy.pinFailuresBeforeLock
        val key = Settings.pinFailures(candidate.userId)
        var lockedNow = false
        store.transaction {
            val failures = counterOr(key, 0).toInt() + 1
            if (failures >= limit) {
                val until = at + policy.pinLockFor
                store.putSetting(Settings.PIN_LOCKED_UNTIL, until.toEpochMilliseconds().toString())
                store.putSetting(Settings.PIN_LOCK_REMAINING_MS, policy.pinLockFor.inWholeMilliseconds.toString())
                store.removeSetting(key)
                lockedNow = true
                device?.let { record(Facts.PIN_LOCKOUT_EVENT, reading, null, Facts.pinLockout(it, failures, until)) }
            } else {
                store.putSetting(key, failures.toString())
            }
        }
        if (lockedNow) {
            lockAnchor = clock.elapsedMillis()?.let { it to policy.pinLockFor.inWholeMilliseconds }
        }
        publishStatus()
    }

    private fun requireNotLockedOut() {
        lockedOutMessage()?.let { throw TillRefusal(it) }
    }

    private fun lockedOutMessage(): String? {
        val left = lockOutLeftMs()
        if (left <= 0) return null
        return "Too many wrong PINs; try again after ${Times.printed(now() + left.milliseconds, clock.zone)}"
    }

    /**
     * How long the lock-out has still to run (ms; 0 when none). It is counted down on the monotonic
     * clock, never on the PC's clock, so moving the PC's clock forward does not shorten it
     * (TILLM6-07). What is left is written back on every check; after a restart it runs again in
     * full from the first check. Only a platform with no monotonic clock falls back to the till's
     * corrected clock.
     */
    private fun lockOutLeftMs(): Long {
        val remaining = store.setting(Settings.PIN_LOCK_REMAINING_MS)?.toLongOrNull()
        val until = store.setting(Settings.PIN_LOCKED_UNTIL)?.toLongOrNull()
        if (remaining == null && until == null) {
            lockAnchor = null
            return 0
        }
        val lockFor = policy.pinLockFor.inWholeMilliseconds
        val elapsed = clock.elapsedMillis()
        val left = if (elapsed == null) {
            (until ?: 0L) - now().toEpochMilliseconds()
        } else {
            // A lock-out written before TILLM6-07 has only its end: what is left of it, at most the full time.
            val anchor = lockAnchor
                ?: (elapsed to (remaining ?: ((until ?: 0L) - now().toEpochMilliseconds()).coerceIn(0L, lockFor)))
                    .also { lockAnchor = it }
            anchor.second - (elapsed - anchor.first)
        }
        store.transaction {
            if (left <= 0) {
                store.removeSetting(Settings.PIN_LOCK_REMAINING_MS)
                store.removeSetting(Settings.PIN_LOCKED_UNTIL)
            } else if (elapsed != null) {
                store.putSetting(Settings.PIN_LOCK_REMAINING_MS, left.toString())
            }
        }
        if (left <= 0) lockAnchor = null
        return left
    }

    /**
     * The trial's stand-in when the snapshot carries no operator with a PIN (the demo stack has no
     * till users yet): a cashier with a fixed id per till, as the backend's till simulator does. Only
     * when the PC opted in (COOP_TILL_TRIAL_CASHIER=true) and never once a snapshot has carried an
     * operator (TWK-04).
     */
    suspend fun signInTrialCashier(): Operator = lock.withLock {
        requireNotRevoked()
        if (!trialCashierAllowed) {
            throw TillRefusal("This till has no operator for this shop; the office must assign one with a PIN")
        }
        if (operatorsSeen || catalogue.operators.isNotEmpty()) {
            throw TillRefusal("This shop's snapshot has carried operators: sign in with an operator's PIN")
        }
        val id = store.setting(Settings.TRIAL_OPERATOR_ID) ?: ids.next().also { id ->
            store.transaction { store.putSetting(Settings.TRIAL_OPERATOR_ID, id) }
        }
        Operator(id, "Trial cashier", shopLanguage, null, emptyList()).also {
            operator = it
            isLocked = false
            lastActivityElapsed = currentUptimeMs()
        }
    }

    fun signOut() {
        isLocked = false
        operator = null
        currentMode = MODE_SALES
        publishStatus()
    }

    /** Switches operating mode between Sales and Shop Management (doc 26 §3.7). */
    suspend fun switchMode(toMode: String): Unit = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        val op = operator ?: throw TillRefusal("Sign in first")
        if (toMode == currentMode) return
        if (toMode == MODE_SHOP_MGMT) {
            val isTrial = op.userId == store.setting(Settings.TRIAL_OPERATOR_ID)
            val hasPerm = isTrial || op.permissions.any { it in TillPolicy.SHOP_MGMT_PERMISSIONS }
            if (!hasPerm) {
                throw TillRefusal("${op.displayName} may not enter Shop Management Mode (missing shop management permission)")
            }
        }
        val reading = clockReading()
        val fromMode = currentMode
        store.transaction {
            record(
                Facts.MODE_SWITCH_SHOP_MGMT_EVENT,
                reading,
                op.userId,
                Facts.modeSwitch(identity, fromMode = fromMode, toMode = toMode, operatorUserId = op.userId),
                aggregateType = "till_position",
                aggregateId = identity.tillPositionId,
            )
            currentMode = toMode
        }
        publishStatus()
    }

    /** Records user activity on the till, resetting the inactivity/idle timer. */
    fun recordActivity() {
        if (!isLocked) {
            lastActivityElapsed = currentUptimeMs()
        }
    }

    /** Locks the till session; the operator or a colleague must enter their PIN to unlock. */
    fun lock() {
        if (operator != null && !isLocked) {
            isLocked = true
            publishStatus()
        }
    }

    /**
     * Checks if the till has been idle longer than the configured [idleLockDuration].
     * If so, locks the till and returns true; otherwise returns false.
     */
    fun checkIdleLock(): Boolean {
        val effectiveLock = if (currentMode == MODE_SHOP_MGMT) policy.shopMgmtIdleLock else policy.idleLock
        if (operator != null && !isLocked && effectiveLock.isPositive()) {
            val elapsed = currentUptimeMs() - lastActivityElapsed
            if (elapsed >= effectiveLock.inWholeMilliseconds) {
                lock()
                return true
            }
        }
        return false
    }

    /**
     * Unlocks the currently signed-in operator with their PIN.
     */
    suspend fun unlock(pin: String): Operator {
        val current = lock.withLock {
            requireDevice()
            requireNotRevoked()
            requireNotLockedOut()
            operator ?: throw TillRefusal("No operator signed in")
        }
        if (current.pinHash != null && !checkPin(current, pin)) {
            throw TillRefusal(lock.withLock { lockedOutMessage() } ?: "Wrong PIN")
        }
        return lock.withLock {
            store.transaction {
                store.removeSetting(Settings.pinFailures(current.userId))
            }
            isLocked = false
            lastActivityElapsed = currentUptimeMs()
            publishStatus()
            current
        }
    }

    /**
     * Unlocks the till with [candidate] operator and their PIN.
     * If [candidate] is the current operator, unlocks with PIN.
     * If [candidate] is a colleague, switches operators and audits the switch fact.
     */
    suspend fun unlock(candidate: Operator, pin: String, reason: String? = null): Operator {
        val current = operator
        return if (current == null || current.userId == candidate.userId) {
            unlock(pin)
        } else {
            val switched = switchOperator(candidate, pin, reason ?: "Unlocked by colleague")
            lock.withLock {
                isLocked = false
                lastActivityElapsed = currentUptimeMs()
                publishStatus()
            }
            switched
        }
    }

    private fun requireNotLocked() {
        if (isLocked) {
            throw TillRefusal("The till is locked: enter PIN to unlock")
        }
        recordActivity()
    }

    // ================================================================= the session (doc 26 section 3.5)

    suspend fun openSession(floatAmount: Money): SessionRecord = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        val cashier = operator ?: throw TillRefusal("Sign in first")
        if (cashier.userId != store.setting(Settings.TRIAL_OPERATOR_ID) &&
            TillPolicy.RECEIPT_ISSUE_PERMISSION !in cashier.permissions) {
            throw TillRefusal("${cashier.displayName} may not open a session (${TillPolicy.RECEIPT_ISSUE_PERMISSION})")
        }
        if (store.openSession() != null) throw TillRefusal("A session is already open at this till")
        if (floatAmount.cents < 0) throw TillRefusal("The float cannot be negative")
        val reading = clockReading()
        val now = reading.occurredAt
        val session = SessionRecord(
            sessionId = ids.next(),
            operatorUserId = cashier.userId,
            operatorName = cashier.displayName,
            businessDate = openBusinessDay(now),
            openedAt = Times.wholeSecond(now).epochSeconds,
            floatAmount = floatAmount,
        )
        val opened = store.transaction {
            val fact = record("till_session.opened.v1", reading, cashier.userId, Facts.sessionOpened(identity, session))
            session.copy(openedSeq = fact.deviceSeq).also { store.saveSession(it) }
        }
        publishStatus()
        opened
    }

    suspend fun currentSession(): SessionRecord? = lock.withLock { store.openSession() }

    /**
     * Saves the unfinished basket locally without allocating a receipt or device sequence. A
     * basket resumed earlier replaces its old parked copy atomically, so restart recovery always
     * has exactly one copy.
     */
    suspend fun parkSale(basket: Basket, resumedParkedSaleId: String? = null): ParkedSaleRecord = lock.withLock {
        requireDevice()
        requireNotRevoked()
        requireNotLocked()
        val cashier = requireSalesOperator()
        val session = store.openSession() ?: throw TillRefusal("Open a session first")
        if (basket.isEmpty) throw TillRefusal("The basket is empty")
        if (resumedParkedSaleId != null) {
            val previous = store.parkedSale(resumedParkedSaleId)
                ?: throw TillRefusal("The parked sale no longer exists")
            if (previous.sessionId != session.sessionId) throw TillRefusal("A parked sale belongs to its original session")
        }
        val parked = ParkedSaleRecord(
            id = ids.next(),
            sessionId = session.sessionId,
            lines = basket.lines.map { line ->
                ParkedSaleLine(
                    skuId = line.item.skuId,
                    skuCode = line.item.skuCode,
                    nameEn = line.item.name.en,
                    nameSi = line.item.name.si,
                    nameTa = line.item.name.ta,
                    baseUom = line.item.baseUom,
                    soldByWeight = line.item.soldByWeight,
                    barcodes = line.item.barcodes,
                    qty = line.qty,
                    unitPrice = line.unitPrice,
                )
            },
            parkedAt = Times.wholeSecond(now()).epochSeconds,
            operatorUserId = cashier.userId,
            customerClass = basket.customerClass,
            beneficiaryIdentifier = basket.beneficiaryIdentifier,
        )
        store.transaction {
            if (resumedParkedSaleId != null) store.deleteParkedSale(resumedParkedSaleId)
            store.saveParkedSale(parked)
        }
        basket.clear()
        parked
    }

    /** Active parked baskets for the open session, oldest first. Expired baskets become REVIEW facts. */
    suspend fun parkedSales(): List<ParkedSaleRecord> = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        requireSalesOperator()
        val session = store.openSession() ?: throw TillRefusal("Open a session first")
        val reading = clockReading()
        val all = store.parkedSalesOfSession(session.sessionId)
        val expired = all.filter { isParkedSaleExpired(it, reading.occurredAt.epochSeconds) }
        if (expired.isNotEmpty()) {
            store.transaction {
                expired.forEach { abandonParkedSale(identity, it, reading, "MAX_AGE") }
            }
            publishStatus()
        }
        all - expired.toSet()
    }

    /**
     * Loads a basket from this till's current session. The row remains until that resumed basket is
     * completed or parked again, so a power loss immediately after Resume does not lose the sale.
     */
    suspend fun resumeParkedSale(id: String): Pair<ParkedSaleRecord, Basket> = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        requireSalesOperator()
        val session = store.openSession() ?: throw TillRefusal("Open a session first")
        val parked = store.parkedSale(id) ?: throw TillRefusal("The parked sale no longer exists")
        if (parked.sessionId != session.sessionId) throw TillRefusal("A parked sale belongs to its original session")
        val reading = clockReading()
        if (isParkedSaleExpired(parked, reading.occurredAt.epochSeconds)) {
            store.transaction { abandonParkedSale(identity, parked, reading, "MAX_AGE") }
            publishStatus()
            throw TillRefusal("This parked sale is older than ${policy.parkedSaleMaxAge.inWholeMinutes} minutes and was abandoned")
        }
        val basket = Basket()
        parked.lines.forEach { line ->
            basket.add(
                Item(
                    skuId = line.skuId,
                    skuCode = line.skuCode,
                    name = lk.coopfed.knoweb.till.core.snapshot.Trilingual(line.nameEn, line.nameSi, line.nameTa),
                    baseUom = line.baseUom,
                    soldByWeight = line.soldByWeight,
                    barcodes = line.barcodes,
                    price = line.unitPrice,
                ),
                line.unitPrice,
                line.qty,
            )
        }
        basket.setBeneficiary(parked.customerClass, parked.beneficiaryIdentifier)
        parked to basket
    }

    private fun isParkedSaleExpired(sale: ParkedSaleRecord, nowEpochSeconds: Long): Boolean =
        nowEpochSeconds - sale.parkedAt >= policy.parkedSaleMaxAge.inWholeSeconds

    private fun requireSalesOperator(): Operator {
        val cashier = operator ?: throw TillRefusal("Sign in first")
        if (cashier.userId != store.setting(Settings.TRIAL_OPERATOR_ID) &&
            TillPolicy.RECEIPT_ISSUE_PERMISSION !in cashier.permissions) {
            throw TillRefusal("${cashier.displayName} may not sell (${TillPolicy.RECEIPT_ISSUE_PERMISSION})")
        }
        return cashier
    }

    private fun abandonParkedSale(
        identity: DeviceIdentity,
        sale: ParkedSaleRecord,
        reading: ClockReading,
        reason: String,
    ) {
        record(
            Facts.PARKED_SALE_ABANDONED_EVENT,
            reading,
            operator?.userId ?: sale.operatorUserId,
            Facts.parkedSaleAbandoned(identity, sale.id, sale.sessionId, sale.parkedAt, sale.lines.size, reason),
            aggregateType = "parked_sale",
            aggregateId = sale.id,
        )
        store.deleteParkedSale(sale.id)
    }

    /** The business date a session opens on now, for the screen (null before the first session). */
    suspend fun currentBusinessDate(): LocalDate? = lock.withLock { storedBusinessDate() }

    private fun storedBusinessDate(): LocalDate? = store.setting(Settings.BUSINESS_DATE)?.let { LocalDate.parse(it) }

    /** Today's date at the shop by the till's corrected clock. */
    suspend fun clockDate(): LocalDate = lock.withLock { Times.date(now(), clock.zone) }

    /**
     * A supervisor moves the till's business date back (decision D-4; CR-32-1 item 4): the till's
     * date is its cache of central's forward-only date, so a date opened from a wrong PC clock can be
     * corrected while no session is open. Receipts and sessions already issued keep the date they
     * carry. The supervisor is an operator with [TillPolicy.SUPERVISOR_PERMISSION] and their PIN (a
     * wrong one counts toward the lock-out); on a trial till with no operators, the trial cashier.
     * The move is an audit fact for central in the same transaction (TILLM6-05,
     * `TILL_BUSINESS_DATE_CORRECTED`): the till position, the date before and after, the
     * supervisor as the actor.
     */
    suspend fun correctBusinessDate(date: LocalDate, supervisor: Operator? = null, pin: String? = null) {
        val actingSupervisor = lock.withLock {
            requireDevice()
            requireNotRevoked()
            requireNotLocked()
            if (store.openSession() != null) throw TillRefusal("Close the session first: the business date changes only between sessions")
            val current = store.setting(Settings.BUSINESS_DATE)?.let { LocalDate.parse(it) }
            if (current == null || date >= current) {
                throw TillRefusal("Only a move back needs a supervisor; the business date moves forward by itself when a session opens")
            }
            val acting = supervisor ?: operator
            if (acting == null) {
                if (!trialCashierOffered) throw TillRefusal("A supervisor must sign the correction with their PIN")
                null
            } else {
                if (TillPolicy.SUPERVISOR_PERMISSION !in acting.permissions) {
                    throw TillRefusal("${acting.displayName} may not correct the business date (${TillPolicy.SUPERVISOR_PERMISSION})")
                }
                requireNotLockedOut()
                acting
            }
        }
        if (actingSupervisor != null && !checkPin(actingSupervisor, pin.orEmpty())) {
            throw TillRefusal(lock.withLock { lockedOutMessage() } ?: "Wrong PIN")
        }
        lock.withLock {
            val identity = requireDevice()
            if (store.openSession() != null) throw TillRefusal("Close the session first: the business date changes only between sessions")
            val from = store.setting(Settings.BUSINESS_DATE)?.let { LocalDate.parse(it) }
            if (from == null || date >= from) {
                throw TillRefusal("Only a move back needs a supervisor; the business date moves forward by itself when a session opens")
            }
            val reading = clockReading()
            store.transaction {
                if (actingSupervisor != null) store.removeSetting(Settings.pinFailures(actingSupervisor.userId))
                store.putSetting(Settings.BUSINESS_DATE, date.toString())
                // Central learns who moved the date, from what to what (TILLM6-05).
                record(Facts.BUSINESS_DATE_CORRECTED_EVENT, reading, actingSupervisor?.userId, Facts.businessDateCorrected(identity, from, date))
            }
            publishStatus()
        }
    }

    /**
     * Completes a sale with one or more tenders: numbers the receipt from the till position's
     * series, writes it, its tender rows and its bundle to the outbox in one atomic transaction,
     * and returns it for printing. The basket is emptied only when the receipt is safely written.
     *
     * Refuses digital tenders (CARD, WALLET, QR) when offline (FR-POS-040) or when the approval
     * reference is missing.
     */
    suspend fun sell(
        basket: Basket,
        tenders: List<TenderInput>,
        resumedParkedSaleId: String? = null,
    ): IssuedReceipt = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        val cashier = operator ?: throw TillRefusal("Sign in first")
        if (cashier.userId != store.setting(Settings.TRIAL_OPERATOR_ID) &&
            TillPolicy.RECEIPT_ISSUE_PERMISSION !in cashier.permissions) {
            throw TillRefusal("${cashier.displayName} may not issue receipts (${TillPolicy.RECEIPT_ISSUE_PERMISSION})")
        }
        val session = store.openSession() ?: throw TillRefusal("Open a session first")
        if (basket.isEmpty) throw TillRefusal("The basket is empty")
        if (tenders.isEmpty()) throw TillRefusal("At least one tender is required")
        if (resumedParkedSaleId != null) {
            val parked = store.parkedSale(resumedParkedSaleId)
                ?: throw TillRefusal("The parked sale no longer exists")
            if (parked.sessionId != session.sessionId) throw TillRefusal("A parked sale belongs to its original session")
        }

        val gross = basket.total
        val isOnline = _status.value.online == true
        val accountCharges = linkedMapOf<String, Money>()
        val accountWarnings = mutableListOf<String>()

        for (tender in tenders) {
            val upperKind = tender.kind.uppercase()
            val isDigital = upperKind in setOf("CARD", "CARD_REF", "WALLET", "QR")
            if (isDigital) {
                val label = when (upperKind) {
                    "CARD", "CARD_REF" -> "Card"
                    "WALLET" -> "Wallet"
                    "QR" -> "QR"
                    else -> tender.kind
                }
                if (!isOnline) {
                    throw TillRefusal("$label payment is refused while offline")
                }
                if (tender.reference.isNullOrBlank()) {
                    throw TillRefusal("Payment reference is required for $label")
                }
            }
            if (tender.amount <= Money.ZERO) {
                throw TillRefusal("Tender amount must be positive")
            }
            if (upperKind == "ACCOUNT") {
                if (tender.tendered != tender.amount) {
                    throw TillRefusal("Account tender cannot exceed its applied amount")
                }
                val accountId = tender.customerAccountId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: throw TillRefusal("Select a customer credit account for ACCOUNT tender")
                catalogue.customerByAccountId(accountId)
                    ?: throw TillRefusal("Customer credit account not found in snapshot")
                accountCharges[accountId] = (accountCharges[accountId] ?: Money.ZERO) + tender.amount
            }
        }

        if (accountCharges.isNotEmpty()) {
            val pendingByAccount = pendingAccountMovements()
            for ((accountId, chargeAmount) in accountCharges) {
                val acct = catalogue.customerByAccountId(accountId)
                    ?: throw TillRefusal("Customer credit account not found in snapshot")
                if (acct.status != "OPEN") {
                    throw TillRefusal("Customer account ${acct.accountNo} is ${acct.status}; credit charges require an OPEN account")
                }
                if (!isOnline && acct.offlineCap != null && chargeAmount > acct.offlineCap) {
                    throw TillRefusal(
                        "Offline cap exceeded for ${acct.accountNo}: amount LKR ${chargeAmount.display()} > cap LKR ${acct.offlineCap.display()}",
                    )
                }
                val view = toAccountView(acct, pendingByAccount)
                val projectedBalance = view.provisionalBalance + chargeAmount
                if (projectedBalance > acct.creditLimit) {
                    if (acct.hardBlock) {
                        throw TillRefusal(
                            "Credit limit exceeded for ${acct.accountNo} (hard block): projected balance LKR ${projectedBalance.display()} > limit LKR ${acct.creditLimit.display()}",
                        )
                    } else {
                        accountWarnings +=
                            "Soft credit limit warning for ${acct.accountNo}: balance LKR ${projectedBalance.display()} exceeds limit LKR ${acct.creditLimit.display()}"
                    }
                }
            }
        }

        val appliedTotal = tenders.fold(Money.ZERO) { acc, t -> acc + t.amount }
        if (appliedTotal != gross) {
            if (appliedTotal < gross) {
                throw TillRefusal("Total tenders LKR ${appliedTotal.display()} is less than total LKR ${gross.display()}")
            } else {
                throw TillRefusal("Total tenders LKR ${appliedTotal.display()} exceeds total LKR ${gross.display()}")
            }
        }

        val totalTendered = tenders.fold(Money.ZERO) { acc, t -> acc + t.tendered }
        if (totalTendered < gross) {
            throw TenderTooSmall(gross, totalTendered)
        }

        val reading = clockReading()
        val now = reading.occurredAt
        val language = shopLanguage

        val tenderRecords = tenders.mapIndexed { index, t ->
            val changeGiven = if (t.kind.uppercase() == "CASH" && t.tendered > t.amount) {
                t.tendered - t.amount
            } else {
                Money.ZERO
            }
            TenderRecord(
                seq = index + 1,
                kind = t.kind.uppercase(),
                amount = t.amount,
                reference = t.reference?.trim(),
                customerAccountId = t.customerAccountId,
                changeGiven = changeGiven,
                offline = !isOnline,
            )
        }

        val receipt = store.transaction {
            val number = next(Settings.NEXT_RECEIPT_NUMBER)
            val seq = next(Settings.NEXT_DEVICE_SEQ)
            val display = "${identity.receiptPrefix}-$number"
            val documentId = ids.next()
            val lines = basket.lines.mapIndexed { i, l ->
                ReceiptLine(
                    lineNo = i + 1,
                    skuId = l.item.skuId,
                    nameEn = l.item.name.en,
                    nameLocal = l.item.name.get(language),
                    uom = l.item.baseUom,
                    qty = l.qty,
                    unitPrice = l.unitPrice,
                    lineTotal = l.total,
                )
            }
            val document = Facts.receiptDocument(
                identity, documentId, number, display, now, session.businessDate, cashier.userId, gross, seq,
            )
            val lineJson = Facts.receiptLines(lines)
            val hash = ContentHash.of(document, lineJson)
            val receipt = IssuedReceipt(
                documentId = documentId,
                sessionId = session.sessionId,
                number = number,
                numberDisplay = display,
                issuedAt = Times.wholeSecond(now).epochSeconds,
                businessDate = session.businessDate,
                operatorUserId = cashier.userId,
                operatorName = cashier.displayName,
                lines = lines,
                gross = gross,
                tendered = totalTendered,
                change = totalTendered - gross,
                contentHash = hash,
                deviceSeq = seq,
                tenders = tenderRecords,
                accountWarnings = accountWarnings,
            )
            store.saveReceipt(receipt)
            store.appendOutbox(
                Facts.event(
                    eventId = ids.next(),
                    eventType = "receipt.issued.v1",
                    deviceSeq = seq,
                    occurredAt = reading.occurredAt,
                    zone = clock.zone,
                    actorUserId = cashier.userId,
                    payload = Facts.receiptPayload(document, lineJson, receipt),
                    aggregateType = "receipt",
                    aggregateId = documentId,
                    contentHash = hash,
                    rawInstant = reading.rawInstant,
                    offlineTimed = reading.offlineTimed,
                    clockOffsetMs = reading.clockOffsetMs,
                ),
            )
            if (resumedParkedSaleId != null) store.deleteParkedSale(resumedParkedSaleId)
            receipt
        }
        basket.clear()
        publishStatus()
        receipt
    }

    /**
     * Sells the basket for cash: numbers the receipt from the till position's series, writes it and
     * its bundle to the outbox in one transaction, and returns it for printing. The basket is
     * emptied only when the receipt is safely written.
     */
    suspend fun sellForCash(basket: Basket, tendered: Money, resumedParkedSaleId: String? = null): IssuedReceipt {
        val gross = basket.total
        if (tendered < gross) throw TenderTooSmall(gross, tendered)
        return sell(
            basket,
            listOf(TenderInput(kind = "CASH", amount = gross, reference = null, tendered = tendered)),
            resumedParkedSaleId,
        )
    }

    /** Sells the basket using an external standalone card terminal, recording its approval reference. */
    suspend fun sellForCard(basket: Basket, reference: String, resumedParkedSaleId: String? = null): IssuedReceipt {
        val gross = basket.total
        return sell(
            basket,
            listOf(TenderInput(kind = "CARD", amount = gross, reference = reference)),
            resumedParkedSaleId,
        )
    }

    /** Sells the basket using an external mobile wallet, recording its approval reference. */
    suspend fun sellForWallet(basket: Basket, reference: String, resumedParkedSaleId: String? = null): IssuedReceipt {
        val gross = basket.total
        return sell(
            basket,
            listOf(TenderInput(kind = "WALLET", amount = gross, reference = reference)),
            resumedParkedSaleId,
        )
    }

    /** Sells the basket using a dynamic/merchant QR payment, recording its transaction reference. */
    suspend fun sellForQr(basket: Basket, reference: String, resumedParkedSaleId: String? = null): IssuedReceipt {
        val gross = basket.total
        return sell(
            basket,
            listOf(TenderInput(kind = "QR", amount = gross, reference = reference)),
            resumedParkedSaleId,
        )
    }

    /** Sells the basket against a customer's khata credit account (FR-PAY-010, doc 27A §7.3). */
    suspend fun sellForAccount(basket: Basket, customerAccountId: String, resumedParkedSaleId: String? = null): IssuedReceipt {
        val gross = basket.total
        return sell(
            basket,
            listOf(TenderInput(kind = "ACCOUNT", amount = gross, customerAccountId = customerAccountId)),
            resumedParkedSaleId,
        )
    }

    /**
     * Searches active/suspended customer credit accounts in the snapshot decorated with local
     * unacknowledged charges and CPR repayments (provisional balance per doc 27A §7.3).
     */
    suspend fun customerAccounts(query: String = "", limit: Int = 20): List<CustomerAccountView> = lock.withLock {
        requireNotLocked()
        val op = operator ?: throw TillRefusal("Sign in first")
        requireCustomerAccessPermission(op)
        val pending = pendingAccountMovements()
        catalogue.searchCustomers(query, limit).map { toAccountView(it, pending) }
    }

    /**
     * Returns the current provisional view for a single customer credit account, or null if absent.
     */
    suspend fun customerAccountView(accountId: String): CustomerAccountView? = lock.withLock {
        requireNotLocked()
        val op = operator ?: throw TillRefusal("Sign in first")
        requireCustomerAccessPermission(op)
        val acct = catalogue.customerByAccountId(accountId) ?: return@withLock null
        toAccountView(acct, pendingAccountMovements())
    }

    /**
     * Records an offline/online customer khata repayment (CPR bundle -> customer_payment.issued.v1).
     * Allocates a document number from the till position's CPR series and updates provisional balances.
     */
    suspend fun recordCustomerRepayment(
        accountId: String,
        amount: Money,
        method: String = "CASH",
        reference: String? = null,
        operationId: String? = null,
    ): CustomerPaymentRecord = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        val cprSeriesId = identity.cprSeriesId?.takeIf { it.isNotBlank() }
            ?: throw TillRefusal("No khata repayment (CPR) series is configured for this till position")
        val cashier = operator ?: throw TillRefusal("Sign in first")
        requireCustomerAccessPermission(cashier)
        val session = store.openSession() ?: throw TillRefusal("Open a session first")
        if (operationId != null && store.customerPayment(operationId) != null) {
            throw TillRefusal("Customer repayment $operationId was already recorded")
        }
        if (amount <= Money.ZERO) {
            throw TillRefusal("Repayment amount must be positive")
        }
        val upperMethod = method.trim().uppercase()
        if (upperMethod != "CASH") {
            throw TillRefusal("Till khata repayments accept CASH only")
        }
        val trimmedAccountId = accountId.trim()
        if (trimmedAccountId.isEmpty()) {
            throw TillRefusal("Select a customer credit account")
        }
        val acct = catalogue.customerByAccountId(trimmedAccountId)
            ?: throw TillRefusal("Customer credit account not found in snapshot")
        if (acct.status != "OPEN" && acct.status != "SUSPENDED") {
            throw TillRefusal("Customer account ${acct.accountNo} is ${acct.status} and cannot accept repayments at the till")
        }
        val viewBefore = toAccountView(acct, pendingAccountMovements())
        val balanceBefore = viewBefore.provisionalBalance
        val balanceAfter = balanceBefore - amount
        val reading = clockReading()
        val occurredAtSec = Times.wholeSecond(reading.occurredAt).epochSeconds
        val cprKey = Settings.docNumberKey("CPR")
        val prefix = identity.cprPrefix?.takeIf { it.isNotBlank() }
            ?: identity.receiptPrefix.replace("-RCT", "-CPR").ifEmpty { "CPR" }
        val customerDisplay = acct.name.get(shopLanguage)
        val cleanedRef = reference?.trim()?.takeIf { it.isNotEmpty() }

        val recorded = store.transaction {
            val docNumber = next(cprKey)
            val seq = next(Settings.NEXT_DEVICE_SEQ)
            val docId = operationId ?: ids.next()
            val payment = CustomerPaymentRecord(
                documentId = docId,
                sessionId = session.sessionId,
                accountId = acct.accountId,
                customerId = acct.customerId,
                accountNo = acct.accountNo,
                customerName = customerDisplay,
                seriesId = cprSeriesId,
                docNumber = docNumber,
                docNumberDisplay = "$prefix-$docNumber",
                method = upperMethod,
                amount = amount,
                reference = cleanedRef,
                businessDate = session.businessDate,
                occurredAt = occurredAtSec,
                operatorUserId = cashier.userId,
                operatorName = cashier.displayName,
                deviceSeq = seq,
                balanceBefore = balanceBefore,
                balanceAfter = balanceAfter,
            )
            val payload = Facts.customerPaymentPayload(identity, payment, cprSeriesId)
            store.saveCustomerPayment(payment)
            store.appendOutbox(
                Facts.event(
                    eventId = ids.next(),
                    eventType = "customer_payment.issued.v1",
                    deviceSeq = seq,
                    occurredAt = reading.occurredAt,
                    zone = clock.zone,
                    actorUserId = cashier.userId,
                    payload = payload,
                    aggregateType = "customer_payment",
                    aggregateId = docId,
                    rawInstant = reading.rawInstant,
                    offlineTimed = reading.offlineTimed,
                    clockOffsetMs = reading.clockOffsetMs,
                ),
            )
            payment
        }
        publishStatus()
        recorded
    }

    private fun requireCustomerAccessPermission(op: Operator) {
        val isTrial = op.userId == store.setting(Settings.TRIAL_OPERATOR_ID)
        val allowed = isTrial ||
            TillPolicy.RECEIPT_ISSUE_PERMISSION in op.permissions ||
            TillPolicy.CUSTOMER_PAYMENT_RECORD_PERMISSION in op.permissions
        if (!allowed) {
            throw TillRefusal("${op.displayName} may not process customer credit or khata repayments")
        }
    }

    private fun toAccountView(
        account: CustomerAccount,
        pendingByAccount: Map<String, Pair<Money, Money>>,
    ): CustomerAccountView {
        val (charges, repayments) = pendingByAccount[account.accountId] ?: (Money.ZERO to Money.ZERO)
        return CustomerAccountView(
            account = account,
            pendingCharges = charges,
            pendingRepayments = repayments,
        )
    }

    /** Computes net unacknowledged (pendingCharges, pendingRepayments) per customer account_id from outbox. */
    private fun pendingAccountMovements(): Map<String, Pair<Money, Money>> {
        val entries = store.pendingOutboxOfTypes(setOf("receipt.issued.v1", "customer_payment.issued.v1"))
        if (entries.isEmpty()) return emptyMap()
        val totals = mutableMapOf<String, Pair<Money, Money>>()
        for (entry in entries) {
            val root = runCatching { json.parseToJsonElement(entry.json).jsonObject }.getOrNull() ?: continue
            val payload = root["payload"] as? JsonObject ?: continue
            when (entry.eventType) {
                "receipt.issued.v1" -> {
                    val tenders = (payload["tenders"] as? JsonArray).orEmpty()
                    for (t in tenders) {
                        val obj = t as? JsonObject ?: continue
                        if (!"ACCOUNT".equals(obj.str("kind"), ignoreCase = true)) continue
                        val acctId = obj.str("customer_account_id")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        val amt = obj.str("amount")?.let { runCatching { Money.parse(it) }.getOrNull() } ?: continue
                        val cur = totals[acctId] ?: (Money.ZERO to Money.ZERO)
                        totals[acctId] = (cur.first + amt) to cur.second
                    }
                }
                "customer_payment.issued.v1" -> {
                    val payment = payload["payment"] as? JsonObject ?: continue
                    val acctId = payment.str("customer_account_id")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    val amt = payment.str("amount")?.let { runCatching { Money.parse(it) }.getOrNull() } ?: continue
                    val cur = totals[acctId] ?: (Money.ZERO to Money.ZERO)
                    totals[acctId] = cur.first to (cur.second + amt)
                }
            }
        }
        return totals
    }

    /**
     * Records a cash movement (drop or pay-out) at the drawer (doc 26 section 3.5).
     * Validates that a session is open, amount is positive, reason is non-blank,
     * and atomically writes the movement and the outbox event in the device sequence.
     */
    suspend fun recordCashMovement(
        kind: String,
        amount: Money,
        reason: String,
    ): CashMovementRecord = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        val cashier = operator ?: throw TillRefusal("Sign in first")
        val session = store.openSession() ?: throw TillRefusal("No session is open")
        if (amount <= Money.ZERO) {
            throw TillRefusal("Cash movement amount must be positive")
        }
        val trimmedReason = reason.trim()
        if (trimmedReason.isEmpty()) {
            throw TillRefusal("Reason is mandatory for cash movement")
        }
        val upperKind = kind.uppercase()
        if (upperKind != CashMovementKind.DROP && upperKind != CashMovementKind.PAYOUT) {
            throw TillRefusal("Unknown cash movement kind: $kind")
        }

        val reading = clockReading()
        val now = reading.occurredAt
        val movementId = ids.next()
        val occurredAtSec = Times.wholeSecond(now).epochSeconds

        val movement = CashMovementRecord(
            movementId = movementId,
            sessionId = session.sessionId,
            kind = upperKind,
            amount = amount,
            occurredAt = occurredAtSec,
            operatorUserId = cashier.userId,
            reason = trimmedReason,
        )

        val recorded = store.transaction {
            val fact = record(
                "cash_movement.recorded.v1",
                reading,
                cashier.userId,
                Facts.cashMovement(identity, movement, now),
                aggregateType = "cash_movement",
                aggregateId = movementId,
            )
            val withSeq = movement.copy(deviceSeq = fact.deviceSeq)
            store.saveCashMovement(withSeq)
            withSeq
        }
        recorded
    }

    suspend fun recordCashDrop(amount: Money, reason: String): CashMovementRecord =
        recordCashMovement(CashMovementKind.DROP, amount, reason)

    suspend fun recordPayout(amount: Money, reason: String): CashMovementRecord =
        recordCashMovement(CashMovementKind.PAYOUT, amount, reason)

    // =========================================================================
    // Shop Operations (doc 32 §3.1, doc 24A §7.4, doc 25A §7.4, TILL-SHOP-04)
    // =========================================================================

    fun newOperationId(): String = ids.next()

    private fun requireShopPermission(op: Operator, permission: String) {
        val isTrial = op.userId == store.setting(Settings.TRIAL_OPERATOR_ID)
        if (!isTrial && permission !in op.permissions && TillPolicy.SUPERVISOR_PERMISSION !in op.permissions) {
            throw TillRefusal("${op.displayName} may not perform this operation ($permission)")
        }
    }

    suspend fun recordGrn(input: GrnOperationInput, operationId: String? = null): ShopOperationBundle = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        if (!identity.primaryTill) {
            throw NotPrimaryTill("Location-series operations can only be issued on the primary till")
        }
        val op = operator ?: throw TillRefusal("Sign in first")
        requireShopPermission(op, TillPolicy.GRN_CONFIRM_PERMISSION)
        if (input.lines.isEmpty()) {
            throw TillRefusal("GRN must have at least one line")
        }
        if (operationId != null && store.documentLines(operationId).isNotEmpty()) {
            throw TillRefusal("Operation $operationId was already recorded")
        }
        val catalogueItemsById = catalogue.items.associateBy { it.skuId }
        for (line in input.lines) {
            if (line.receivedQty < Qty.ZERO || line.damagedQty < Qty.ZERO) {
                throw TillRefusal("Received and damaged quantities cannot be negative")
            }
            if (line.damagedQty > line.receivedQty) {
                throw TillRefusal("Damaged quantity cannot exceed received quantity")
            }
            if (line.unitCost < Money.ZERO) {
                throw TillRefusal("Unit cost cannot be negative")
            }
            if (line.printedMrp != null && line.printedMrp <= Money.ZERO) {
                throw TillRefusal("Printed MRP must be positive")
            }
            val item = catalogueItemsById[line.skuId]
            if (item != null && line.receivedQty > Qty.ZERO) {
                if (item.batchTracked && line.batchNo.isNullOrBlank()) {
                    throw TillRefusal("Batch number is required for ${item.name.en}")
                }
                if (item.expiryTracked && line.expiryDate == null) {
                    throw TillRefusal("Expiry date is required for ${item.name.en}")
                }
                if (item.hasPrintedMrp && (line.printedMrp == null || line.printedMrp <= Money.ZERO)) {
                    throw TillRefusal("Printed MRP is required for ${item.name.en}")
                }
            }
        }
        val date = storedBusinessDate() ?: openBusinessDay(clock.now())
        val reading = clockReading()
        store.transaction {
            val docNumber = next(Settings.docNumberKey("GRN"))
            val seq = next(Settings.NEXT_DEVICE_SEQ)
            val bundle = try {
                ShopBundleBuilder.buildGrnBundle(
                    device = identity,
                    operatorUserId = op.userId,
                    businessDate = date,
                    clockReading = reading,
                    zone = clock.zone,
                    input = input,
                    docNumber = docNumber,
                    deviceSeq = seq,
                    documentId = operationId ?: ids.next(),
                    ids = ids,
                )
            } catch (e: IllegalArgumentException) {
                throw TillRefusal(e.message ?: "Invalid GRN details")
            }
            store.saveShopOperation(bundle)
            bundle
        }
    }

    suspend fun recordStockCount(input: StockCountOperationInput, operationId: String? = null): ShopOperationBundle = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        if (!identity.primaryTill) {
            throw NotPrimaryTill("Location-series operations can only be issued on the primary till")
        }
        val op = operator ?: throw TillRefusal("Sign in first")
        requireShopPermission(op, TillPolicy.COUNT_RECORD_PERMISSION)
        if (operationId != null && store.documentLines(operationId).isNotEmpty()) {
            throw TillRefusal("Operation $operationId was already recorded")
        }
        val date = storedBusinessDate() ?: openBusinessDay(clock.now())
        val reading = clockReading()
        store.transaction {
            val docNumber = next(Settings.docNumberKey("CNT"))
            val seq = next(Settings.NEXT_DEVICE_SEQ)
            val bundle = ShopBundleBuilder.buildStockCountBundle(
                device = identity,
                operatorUserId = op.userId,
                businessDate = date,
                clockReading = reading,
                zone = clock.zone,
                input = input,
                docNumber = docNumber,
                deviceSeq = seq,
                documentId = operationId ?: ids.next(),
                ids = ids,
            )
            store.saveShopOperation(bundle)
            bundle
        }
    }

    suspend fun recordWriteOff(input: WriteOffOperationInput, operationId: String? = null): ShopOperationBundle = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        if (!identity.primaryTill) {
            throw NotPrimaryTill("Location-series operations can only be issued on the primary till")
        }
        val op = operator ?: throw TillRefusal("Sign in first")
        requireShopPermission(op, TillPolicy.WRITEOFF_REQUEST_PERMISSION)
        if (operationId != null && store.documentLines(operationId).isNotEmpty()) {
            throw TillRefusal("Operation $operationId was already recorded")
        }
        val date = storedBusinessDate() ?: openBusinessDay(clock.now())
        val reading = clockReading()
        store.transaction {
            val docNumber = next(Settings.docNumberKey("WOF"))
            val seq = next(Settings.NEXT_DEVICE_SEQ)
            val bundle = ShopBundleBuilder.buildWriteOffBundle(
                device = identity,
                operatorUserId = op.userId,
                businessDate = date,
                clockReading = reading,
                zone = clock.zone,
                input = input,
                docNumber = docNumber,
                deviceSeq = seq,
                documentId = operationId ?: ids.next(),
                ids = ids,
            )
            store.saveShopOperation(bundle)
            bundle
        }
    }

    suspend fun recordRepack(input: RepackOperationInput, operationId: String? = null): ShopOperationBundle = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        if (!identity.primaryTill) {
            throw NotPrimaryTill("Location-series operations can only be issued on the primary till")
        }
        val op = operator ?: throw TillRefusal("Sign in first")
        requireShopPermission(op, TillPolicy.REPACK_EXECUTE_PERMISSION)
        if (operationId != null && store.documentLines(operationId).isNotEmpty()) {
            throw TillRefusal("Operation $operationId was already recorded")
        }
        val date = storedBusinessDate() ?: openBusinessDay(clock.now())
        val reading = clockReading()
        store.transaction {
            val docNumber = next(Settings.docNumberKey("RPK"))
            val seq = next(Settings.NEXT_DEVICE_SEQ)
            val bundle = ShopBundleBuilder.buildRepackBundle(
                device = identity,
                operatorUserId = op.userId,
                businessDate = date,
                clockReading = reading,
                zone = clock.zone,
                input = input,
                docNumber = docNumber,
                deviceSeq = seq,
                documentId = operationId ?: ids.next(),
                ids = ids,
            )
            store.saveShopOperation(bundle)
            bundle
        }
    }

    suspend fun recordStockTransfer(input: StockTransferOperationInput, operationId: String? = null): ShopOperationBundle = lock.withLock {
        val identity = requireDevice()
        requireNotRevoked()
        requireNotLocked()
        if (!identity.primaryTill) {
            throw NotPrimaryTill("Location-series operations can only be issued on the primary till")
        }
        val op = operator ?: throw TillRefusal("Sign in first")
        requireShopPermission(op, TillPolicy.TRANSFER_ISSUE_PERMISSION)
        if (operationId != null && store.documentLines(operationId).isNotEmpty()) {
            throw TillRefusal("Operation $operationId was already recorded")
        }
        val date = storedBusinessDate() ?: openBusinessDay(clock.now())
        val reading = clockReading()
        store.transaction {
            val docNumber = next(Settings.docNumberKey("XFR"))
            val seq = next(Settings.NEXT_DEVICE_SEQ)
            val bundle = ShopBundleBuilder.buildTransferBundle(
                device = identity,
                operatorUserId = op.userId,
                businessDate = date,
                clockReading = reading,
                zone = clock.zone,
                input = input,
                docNumber = docNumber,
                deviceSeq = seq,
                documentId = operationId ?: ids.next(),
                ids = ids,
            )
            store.saveShopOperation(bundle)
            bundle
        }
    }

    /** The cashier's blind count closes the session; the till works out expected cash and the variance. */
    suspend fun closeSession(counted: Money): ZReport = lock.withLock {
        val identity = requireDevice()
        requireNotLocked()
        val session = store.openSession() ?: throw TillRefusal("No session is open")
        if (counted.cents < 0) throw TillRefusal("The count cannot be negative")
        val receipts = store.receiptsOfSession(session.sessionId)
        val movements = store.cashMovementsOfSession(session.sessionId)
        val customerPayments = store.customerPaymentsOfSession(session.sessionId)
        val open = ZReport.of(session, receipts, cashMovements = movements, customerPayments = customerPayments)
        val reading = clockReading()
        val now = reading.occurredAt
        val closing = session.copy(
            closedAt = Times.wholeSecond(now).epochSeconds,
            countedCash = counted,
            expectedCash = SessionRules.expectedCash(session, open.cashSales, open.drops, open.payouts, open.cashRepayments),
        )
        val closed = store.transaction {
            store.parkedSalesOfSession(session.sessionId).forEach {
                abandonParkedSale(identity, it, reading, "SESSION_CLOSED")
            }
            val fact = record(
                "till_session.closed.v1",
                reading,
                operator?.userId ?: session.operatorUserId,
                Facts.sessionClosed(identity, closing, openSessionsRemaining = 0),
            )
            closing.copy(closedSeq = fact.deviceSeq).also { store.saveSession(it) }
        }
        publishStatus()
        zReportOf(closed, receipts, movements, customerPayments)
    }

    suspend fun zReport(sessionId: String): ZReport? = lock.withLock {
        store.session(sessionId)?.let {
            zReportOf(
                it,
                store.receiptsOfSession(it.sessionId),
                store.cashMovementsOfSession(it.sessionId),
                store.customerPaymentsOfSession(it.sessionId),
            )
        }
    }

    private fun zReportOf(
        session: SessionRecord,
        receipts: List<IssuedReceipt>,
        cashMovements: List<CashMovementRecord> = emptyList(),
        customerPayments: List<CustomerPaymentRecord> = emptyList(),
    ): ZReport =
        ZReport.of(
            session,
            receipts,
            store.quarantinedAmong(ZReport.factsOf(session, receipts, cashMovements, customerPayments)),
            cashMovements,
            customerPayments,
        )

    // ================================================================= problems for the office

    /** The till's recorded problems, newest first. */
    suspend fun problems(limit: Int = 100): List<Anomaly> = lock.withLock { store.anomalies(limit) }

    /** The supervisor has seen the problems: the status bar count goes back to zero; the rows stay. */
    suspend fun markProblemsSeen() = lock.withLock {
        store.transaction { store.markAnomaliesSeen() }
        publishStatus()
    }

    // ================================================================= upload (doc 32 section 3)

    /**
     * Uploads what waits in the outbox, batch after batch, until it is empty, central says to
     * wait, or central cannot be reached. Then checks for a newer snapshot. Never throws for a
     * network failure: the till is simply offline.
     *
     * Central's answers are kept (TWK-05): each QUARANTINED outcome becomes a local problem, a
     * RESEND_FROM or a 409 sync.sequence_gap sends the retained facts again, FLOOR_NOTICE becomes a
     * banner, and a revoke signed with the enrolled key locks the till and keeps its outbox.
     *
     * @return how many facts central acknowledged
     */
    suspend fun syncOnce(batchSize: Int = 50): Int {
        val identity = device ?: return 0
        var acknowledged = 0
        var resends = 0
        try {
            if (lock.withLock { revoked }) {
                // A revoked till only asks whether the office has reinstated it (decision D-3).
                heartbeat(identity)
                lock.withLock {
                    store.transaction { store.removeSetting(Settings.REVOKED) }
                    revoked = false
                    publishStatus()
                }
            }
            while (true) {
                val batch = lock.withLock { nextBatch(batchSize) } ?: break
                val answer = try {
                    central.upload(batch.json)
                } catch (e: CentralRefused) {
                    val expected = e.params["expected_seq"]?.jsonPrimitive?.longOrNull
                    if (e.status == 409 && e.code == "sync.sequence_gap" && expected != null) {
                        val again = resends < MAX_RESENDS &&
                            lock.withLock { resendFrom(expected, "central's cursor expects device sequence $expected (409 sync.sequence_gap)") }
                        if (again) {
                            resends++
                            continue
                        }
                        lock.withLock { publishStatus(online = true, message = "Central expects facts from $expected; see the problems") }
                        return acknowledged
                    }
                    throw e
                }
                if (answer is UploadAnswer.RateLimited) {
                    lock.withLock { publishStatus(online = true, message = "Central is busy; the till tries again in ${answer.retryAfterSeconds} s") }
                    return acknowledged
                }
                answer as UploadAnswer.Acknowledged
                val resend = lock.withLock {
                    store.transaction {
                        store.acknowledgeUpTo(answer.lastAppliedSeq, rawMillis())
                        store.putSetting(Settings.LAST_ACKNOWLEDGED, answer.lastAppliedSeq.toString())
                        store.putSetting(Settings.LAST_SYNC_AT, clock.now().epochSeconds.toString())
                        store.removeSetting(Settings.SYNC_STOPPED)
                        noteOutcomes(answer.outcomes)
                        // Central applied only part of the batch; the rest goes again in a new one.
                        if (answer.lastAppliedSeq < batch.last) store.removeSetting(Settings.BATCH_IN_FLIGHT)
                    }
                    noteClock(answer.clockOffsetMs, answer.serverTime)
                    handleInstructions(answer.instructions, fromAck = true)
                }
                acknowledged += (answer.lastAppliedSeq - batch.first + 1).coerceIn(0, batch.count.toLong()).toInt()
                if (resend && resends < MAX_RESENDS) {
                    resends++
                    continue
                }
                if (answer.lastAppliedSeq < batch.first) {
                    // Central took none of it (it waits for an earlier fact): try again on the next round.
                    lock.withLock { publishStatus(online = true, message = "Central has not applied the batch from ${batch.first} yet") }
                    return acknowledged
                }
            }
            val latest = heartbeat(identity)
            if (latest != null && latest > lock.withLock { snapshotVersion }) refreshSnapshot()
            lock.withLock {
                purgeAcknowledged()
                publishStatus(online = true, message = null)
            }
        } catch (e: CentralUnreachable) {
            lock.withLock { publishStatus(online = false, message = "Offline: selling continues; ${e.message}") }
        } catch (e: CentralRefused) {
            lock.withLock { onRefused(e) }
        }
        return acknowledged
    }

    private fun onRefused(e: CentralRefused) {
        when {
            e.status == 403 && e.params["revoke"] != null -> {
                val message = if (honourRevoke(e.params["revoke"] as? JsonObject)) {
                    "Central revoked this till; selling is locked and its unsent facts are kept"
                } else {
                    // The design signs the revoke so that a forged one cannot take a shop off the air.
                    "Central refused (403) with a revoke this till could not verify; it is ignored"
                }
                publishStatus(online = true, message = message)
            }
            e.status == 426 -> {
                store.transaction { store.putSetting(Settings.FLOOR_NOTICE, e.code ?: "sync.app_below_floor") }
                publishStatus(online = true, message = "Central sends no new snapshot to this version of the till; selling and uploading go on")
            }
            else -> publishStatus(online = true, message = "Central refused: ${e.problem.take(160)}")
        }
    }

    /**
     * Honours a revoke only when it is signed with the enrolled key, names this device and was
     * issued after the enrolment (doc 32 section 9; decision 2026-10-06 (3)). The till then locks,
     * deletes its snapshot rows and keeps its settings, receipts, sessions and outbox.
     */
    private fun honourRevoke(revoke: JsonObject?): Boolean {
        val identity = device ?: return false
        if (revoke == null) return false
        val type = revoke.str("type")
        val deviceId = revoke.str("device_id")
        val status = revoke.str("status")
        val issuedAt = revoke.str("issued_at")
        val signature = revoke.str("signature") ?: return false
        if (type != "REVOKE" || deviceId == null || status == null || issuedAt == null) return false
        if (!deviceId.equals(identity.deviceId, ignoreCase = true)) return false
        revoke.str("key_id")?.let { if (it != identity.signingKeyId) return false }
        // DeviceAuth.canonical: one field per line, each line ending in a newline.
        val text = "type=$type\ndevice_id=$deviceId\nstatus=$status\nissued_at=$issuedAt\n"
        if (!verifier.signedByCentral(text, signature, identity.signingPublicKey)) return false
        val issued = runCatching { Instant.parse(issuedAt) }.getOrNull() ?: return false
        val enrolledAt = store.setting(Settings.ENROLLED_AT)?.toLongOrNull()
        if (enrolledAt != null && issued.toEpochMilliseconds() <= enrolledAt) return false
        store.transaction {
            store.saveSnapshot(SnapshotState.EMPTY)
            store.putSetting(Settings.REVOKED, revoke.toString())
        }
        snapshotVersion = 0
        catalogue = Catalogue(SnapshotState.EMPTY, localPrices)
        operator = null
        revoked = true
        return true
    }

    private fun requireNotRevoked() {
        if (revoked) {
            throw TillRefusal("Central revoked this till. Its facts are kept; the office must reinstate it or issue a new enrolment code")
        }
    }

    /** Each QUARANTINED outcome is a problem the office must repair at central; the receipt stands as issued. */
    private fun noteOutcomes(outcomes: List<EventOutcome>) {
        val at = rawMillis()
        for (o in outcomes) {
            if (o.outcome != EventOutcome.QUARANTINED) continue
            store.addAnomaly(
                Anomaly(
                    kind = Anomaly.QUARANTINED, deviceSeq = o.deviceSeq, eventId = o.eventId, reason = o.reason,
                    detail = "Central refused fact ${o.deviceSeq} (${o.reason ?: "no reason"}); it stands as issued at the till, the office must repair it at central",
                    notedAt = at,
                ),
            )
        }
    }

    /**
     * RESEND_FROM and FLOOR_NOTICE (doc 32 section 3.4). FLAGGED outcomes have no channel to the
     * till (the back office sees flags; till/README.md, deviations).
     *
     * @return whether facts were made pending again to be sent at once
     */
    private fun handleInstructions(instructions: List<Instruction>, fromAck: Boolean): Boolean {
        var resend = false
        var floor: String? = null
        for (i in instructions) {
            when (i.type) {
                Instruction.RESEND_FROM -> i.fromSeq?.let { if (resendFrom(it, "central asked to resend from device sequence $it")) resend = true }
                Instruction.FLOOR_NOTICE -> floor = i.detail ?: "below the minimum version"
            }
        }
        store.transaction {
            if (floor != null) {
                store.putSetting(Settings.FLOOR_NOTICE, floor)
            } else if (fromAck) {
                store.removeSetting(Settings.FLOOR_NOTICE)
            }
        }
        return resend
    }

    /**
     * Makes the retained facts from [seq] pending again. When the oldest needed one has been purged
     * the till records the gap as a problem and stops sending until central's cursor moves (the
     * office's sequence reset, doc 32 section 8).
     *
     * @return whether there is something to send again
     */
    private fun resendFrom(seq: Long, why: String): Boolean {
        val newest = store.maxOutboxSeq() ?: return false
        if (seq > newest) return false
        if (store.outboxHolds(seq)) {
            store.transaction {
                store.unacknowledgeFrom(seq)
                store.removeSetting(Settings.BATCH_IN_FLIGHT)
            }
            return true
        }
        val days = policy.outboxRetention.inWholeDays
        val detail = "$why, but the till keeps acknowledged facts for $days days and no longer holds $seq; the office must record the gap (doc 32 section 8)"
        store.transaction {
            store.addAnomaly(Anomaly(Anomaly.RESEND_IMPOSSIBLE, seq, null, "PURGED", detail, rawMillis()))
            store.putSetting(Settings.SYNC_STOPPED, detail)
        }
        return false
    }

    private class Batch(val count: Int, val json: JsonObject, val first: Long, val last: Long)

    /** The oldest pending facts as one batch, or null when nothing waits. */
    private fun nextBatch(batchSize: Int): Batch? {
        val pending = store.pendingOutbox(batchSize)
        if (pending.isEmpty()) return null
        val first = pending.first().deviceSeq
        val last = pending.last().deviceSeq
        val inFlight = store.setting(Settings.BATCH_IN_FLIGHT)?.split('|')
        val batchId = if (inFlight != null && inFlight.size == 3 && inFlight[1] == "$first" && inFlight[2] == "$last") {
            inFlight[0]
        } else {
            ids.next().also { store.transaction { store.putSetting(Settings.BATCH_IN_FLIGHT, "$it|$first|$last") } }
        }
        val batch = buildJsonObject {
            put("batch_id", batchId)
            put("first_seq", first)
            put("last_seq", last)
            put("app_version", appVersion)
            put("snapshot_version_in_use", snapshotVersion)
            // The raw clock: central's clock_offset_ms is measured against it.
            put("device_clock", Times.iso(clock.now()))
            put("events", JsonArray(pending.map { json.parseToJsonElement(it.json) }))
        }
        return Batch(pending.size, batch, first, last)
    }

    /**
     * The heartbeat (doc 32 section 6): reports the till's state, takes central's clock offset and
     * instructions, and returns central's snapshot version. A refusal other than a revoke, or no
     * answer, is not an error here: the facts are already uploaded.
     */
    private suspend fun heartbeat(identity: DeviceIdentity): Long? {
        val report = lock.withLock {
            buildJsonObject {
                put("app_version", appVersion)
                put("snapshot_version", snapshotVersion)
                put("pending_event_count", store.pendingCount())
                put("last_acknowledged_seq", counterOr(Settings.LAST_ACKNOWLEDGED, 0))
                put("device_clock", Times.iso(clock.now()))
                put("open_session", store.openSession() != null)
            }
        }
        val answer = try {
            central.heartbeat(report)
        } catch (e: CentralRefused) {
            if (e.status == 403 && e.params["revoke"] != null) throw e
            if (lock.withLock { revoked }) throw e
            return null
        } catch (e: CentralUnreachable) {
            if (lock.withLock { revoked }) throw e
            return null
        }
        lock.withLock {
            val serverTime = answer.str("server_time")?.let { runCatching { Instant.parse(it) }.getOrNull() }
            noteClock(answer["clock_offset_ms"]?.jsonPrimitive?.longOrNull, serverTime)
            val instructions = (answer["instructions"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map {
                Instruction(it.str("type") ?: "", it["from_seq"]?.jsonPrimitive?.longOrNull, it.str("detail"))
            }
            handleInstructions(instructions, fromAck = false)
            publishStatus()
        }
        return answer["snapshot_version"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
    }

    // ================================================================= the clock (TWK-07, decision D-4)

    /**
     * Takes central's measure of the PC's clock from an ack or a heartbeat. An offset beyond the
     * policy's bound is refused: the PC's clock is kept, and the office is told to set it.
     */
    private fun noteClock(offsetMs: Long?, serverTime: Instant?) {
        store.transaction {
            if (serverTime != null) {
                store.putSetting(Settings.LAST_SERVER_TIME, serverTime.toEpochMilliseconds().toString())
                serverTimeElapsedAt = clock.elapsedMillis()
            }
            if (offsetMs == null) return@transaction
            if (abs(offsetMs) > policy.maxClockOffset.inWholeMilliseconds) {
                store.removeSetting(Settings.CLOCK_OFFSET_MS)
                store.removeSetting(Settings.CLOCK_OFFSET_AT)
                if (!clockRefusalNoted) {
                    clockRefusalNoted = true
                    store.addAnomaly(
                        Anomaly(
                            Anomaly.CLOCK, null, null, "OFFSET_TOO_LARGE",
                            "Central says this PC's clock is ${offsetMs.milliseconds} off, more than ${policy.maxClockOffset}; " +
                                "the till does not correct it: set the PC's date and time",
                            rawMillis(),
                        ),
                    )
                }
                return@transaction
            }
            clockRefusalNoted = false
            store.putSetting(Settings.CLOCK_OFFSET_MS, offsetMs.toString())
            store.putSetting(Settings.CLOCK_OFFSET_AT, rawMillis().toString())
            offsetElapsedAt = clock.elapsedMillis()
        }
    }

    /**
     * Captures a consistent snapshot of the device wall clock and active offset metadata.
     * The offset is dropped, with a problem recorded, when the PC's clock was moved since it was measured:
     * it reads earlier than at the measurement, or it moved more than the policy's tolerance beside
     * the monotonic clock. The next heartbeat measures again.
     */
    private fun clockReading(): ClockReading {
        val raw = clock.now()
        val offset = store.setting(Settings.CLOCK_OFFSET_MS)?.toLongOrNull()
            ?: return ClockReading(occurredAt = raw, rawInstant = raw, clockOffsetMs = null, offlineTimed = true)
        val at = store.setting(Settings.CLOCK_OFFSET_AT)?.toLongOrNull()
            ?: return ClockReading(occurredAt = raw + offset.milliseconds, rawInstant = raw, clockOffsetMs = offset, offlineTimed = false)
        val rawMs = raw.toEpochMilliseconds()
        val elapsed = clock.elapsedMillis()
        val elapsedAt = offsetElapsedAt
        val backwards = rawMs < at
        val jumped = elapsed != null && elapsedAt != null &&
            abs((rawMs - at) - (elapsed - elapsedAt)) > policy.clockJumpTolerance.inWholeMilliseconds
        if (backwards || jumped) {
            store.transaction {
                store.removeSetting(Settings.CLOCK_OFFSET_MS)
                store.removeSetting(Settings.CLOCK_OFFSET_AT)
                store.addAnomaly(
                    Anomaly(
                        Anomaly.CLOCK, null, null, if (backwards) "CLOCK_BACKWARDS" else "CLOCK_JUMP",
                        "The PC's clock was moved (it read ${Times.iso(Instant.fromEpochMilliseconds(at))} when central measured it, " +
                            "now ${Times.iso(raw)}); central's correction is dropped until the next heartbeat",
                        rawMs,
                    ),
                )
            }
            offsetElapsedAt = null
            return ClockReading(occurredAt = raw, rawInstant = raw, clockOffsetMs = null, offlineTimed = true)
        }
        return ClockReading(occurredAt = raw + offset.milliseconds, rawInstant = raw, clockOffsetMs = offset, offlineTimed = false)
    }

    /**
     * The till's clock corrected by the offset central last measured (TillEvent.occurred_at).
     */
    private fun now(): Instant = clockReading().occurredAt

    private fun rawMillis(): Long = clock.now().toEpochMilliseconds()

    private fun currentUptimeMs(): Long = clock.elapsedMillis() ?: rawMillis()

    /**
     * The business date a new session opens on: today's date at the shop, never earlier than the
     * date the till already opened (a supervisor moves it back, [correctBusinessDate]). When it moves
     * on, rows held for the new day go live (doc 32 section 5.2). A date more than the policy's lead
     * after central's last server_time is refused when the till synced recently (decision D-4).
     */
    private fun openBusinessDay(now: Instant): LocalDate {
        val today = Times.date(now, clock.zone)
        val current = store.setting(Settings.BUSINESS_DATE)?.let { LocalDate.parse(it) }
        val date = if (current == null || today > current) today else current
        requireNotAheadOfCentral(date)
        if (date != current) {
            store.transaction {
                store.putSetting(Settings.BUSINESS_DATE, date.toString())
                val snapshot = store.loadSnapshot()
                if (snapshot.held.isNotEmpty()) {
                    val next = snapshot.dayOpen(date)
                    store.saveSnapshot(next)
                    catalogue = Catalogue(next, localPrices, date)
                }
            }
        }
        return date
    }

    private fun requireNotAheadOfCentral(date: LocalDate) {
        val server = store.setting(Settings.LAST_SERVER_TIME)?.toLongOrNull()?.let { Instant.fromEpochMilliseconds(it) } ?: return
        // How long ago central answered: by the monotonic clock in this process (a hand-set PC clock
        // cannot hide it), else by the PC's clock.
        val elapsed = clock.elapsedMillis()
        val elapsedAt = serverTimeElapsedAt
        val sinceSync = if (elapsed != null && elapsedAt != null) {
            elapsed - elapsedAt
        } else {
            val lastSync = store.setting(Settings.LAST_SYNC_AT)?.toLongOrNull() ?: return
            rawMillis() - lastSync * 1000
        }
        if (sinceSync > policy.recentSync.inWholeMilliseconds) return
        val latest = Times.date(server + policy.businessDateLead, clock.zone)
        if (date > latest) {
            throw TillRefusal(
                "The business date $date is more than a day after central's date (${Times.date(server, clock.zone)}). " +
                    "Check the PC's date and time; a supervisor can move the till's business date back",
            )
        }
    }

    // ================================================================= durability (TWK-06)

    /**
     * After a power cut the counters must be above every number already used: a receipt number or
     * device sequence issued twice is a sale lost at central. Moves a counter that is not, and
     * records it as a problem.
     */
    private fun repairCounters() {
        if (store.setting(Settings.DEVICE) == null) return
        val at = rawMillis()
        store.transaction {
            val maxNumber = store.maxReceiptNumber()
            val nextNumber = counter(Settings.NEXT_RECEIPT_NUMBER)
            if (maxNumber != null && nextNumber <= maxNumber) {
                store.putSetting(Settings.NEXT_RECEIPT_NUMBER, (maxNumber + 1).toString())
                store.addAnomaly(
                    Anomaly(Anomaly.COUNTER_REPAIRED, null, null, "RECEIPT_NUMBER", "The next receipt number was $nextNumber but $maxNumber is already issued; moved to ${maxNumber + 1}", at),
                )
            }
            val cprKey = Settings.docNumberKey("CPR")
            val maxCprNumber = store.maxCustomerPaymentNumber()
            val nextCprNumber = counter(cprKey)
            if (maxCprNumber != null && nextCprNumber <= maxCprNumber) {
                store.putSetting(cprKey, (maxCprNumber + 1).toString())
                store.addAnomaly(
                    Anomaly(Anomaly.COUNTER_REPAIRED, null, null, "CPR_NUMBER", "The next CPR number was $nextCprNumber but $maxCprNumber is already issued; moved to ${maxCprNumber + 1}", at),
                )
            }
            val maxSeq = maxOf(store.maxOutboxSeq() ?: 0, counterOr(Settings.LAST_ACKNOWLEDGED, 0))
            val nextSeq = counter(Settings.NEXT_DEVICE_SEQ)
            if (maxSeq > 0 && nextSeq <= maxSeq) {
                store.putSetting(Settings.NEXT_DEVICE_SEQ, (maxSeq + 1).toString())
                store.addAnomaly(
                    Anomaly(Anomaly.COUNTER_REPAIRED, null, null, "DEVICE_SEQ", "The next device sequence was $nextSeq but $maxSeq is already used; moved to ${maxSeq + 1}", at),
                )
            }
        }
    }

    /** Acknowledged facts older than the retention window go (doc 32 section 3.4; S8, DR-3). */
    private fun purgeAcknowledged() {
        store.transaction { store.purgeAcknowledged(rawMillis() - policy.outboxRetention.inWholeMilliseconds) }
    }

    // ================================================================= helpers

    private fun requireDevice(): DeviceIdentity = device ?: throw TillRefusal(identityProblem ?: "Enrol this till first")

    private fun businessDate(): LocalDate =
        store.setting(Settings.BUSINESS_DATE)?.let { LocalDate.parse(it) } ?: Times.date(clock.now(), clock.zone)

    /** Appends a fact with the next device sequence number. Call inside a transaction. */
    private fun record(
        eventType: String,
        reading: ClockReading,
        actor: String?,
        payload: JsonObject,
        aggregateType: String? = null,
        aggregateId: String? = null,
    ): OutboxEntry {
        val entry = Facts.event(
            eventId = ids.next(),
            eventType = eventType,
            deviceSeq = next(Settings.NEXT_DEVICE_SEQ),
            occurredAt = reading.occurredAt,
            zone = clock.zone,
            actorUserId = actor,
            payload = payload,
            aggregateType = aggregateType,
            aggregateId = aggregateId,
            rawInstant = reading.rawInstant,
            offlineTimed = reading.offlineTimed,
            clockOffsetMs = reading.clockOffsetMs,
        )
        store.appendOutbox(entry)
        return entry
    }

    /** Takes the counter's value and moves it on by one. Call inside a transaction. */
    private fun next(key: String): Long {
        val value = counter(key)
        store.putSetting(key, (value + 1).toString())
        return value
    }

    private fun counter(key: String): Long = counterOr(key, 1)

    private fun counterOr(key: String, default: Long): Long = store.setting(key)?.toLongOrNull() ?: default

    private fun publishStatus(online: Boolean? = _status.value.online, message: String? = _status.value.message) {
        _status.value = TillStatus(
            online = online,
            pendingFacts = store.pendingCount(),
            snapshotVersion = snapshotVersion,
            lastSyncAt = store.setting(Settings.LAST_SYNC_AT)?.toLongOrNull()?.let { Instant.fromEpochSeconds(it) },
            message = message,
            problems = store.unseenAnomalyCount(),
            banners = banners(),
            revoked = revoked,
            locked = isLocked,
        )
    }

    /** What a supervisor must see on every screen. */
    private fun banners(): List<String> = buildList {
        identityProblem?.let { add(it) }
        if (revoked) {
            add("Central revoked this till. Selling is locked; its unsent facts are kept. The office must reinstate it or issue a new enrolment code.")
        }
        store.setting(Settings.FLOOR_NOTICE)?.let {
            add("This till's version ($appVersion) is below central's minimum: central keeps taking its sales but sends no new prices. The office must update it.")
        }
        store.setting(Settings.SYNC_STOPPED)?.let { add("Uploading is stopped: $it") }
        val confirmed = store.setting(Settings.LAST_SNAPSHOT_AT)?.toLongOrNull()
        if (confirmed != null && snapshotVersion > 0) {
            val age = rawMillis() - confirmed
            if (age > policy.snapshotStaleness.inWholeMilliseconds) {
                val on = Times.printed(Instant.fromEpochMilliseconds(confirmed), clock.zone)
                add("The snapshot was last confirmed by central on $on: prices and ceilings may be out of date.")
            }
        }
    }

    private fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull
}
