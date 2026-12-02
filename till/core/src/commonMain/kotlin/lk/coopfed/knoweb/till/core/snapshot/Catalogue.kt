package lk.coopfed.knoweb.till.core.snapshot

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import lk.coopfed.knoweb.till.core.money.Money
import lk.coopfed.knoweb.till.core.money.Qty

/** The till's three languages; a shop has one of them for its receipts. */
enum class Language(val code: String) {
    EN("en"), SI("si"), TA("ta");

    companion object {
        fun of(code: String?): Language = entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: EN
    }
}

/** A name in the three languages, with English as the fallback (doc 26 section 3.4). */
data class Trilingual(val en: String, val si: String?, val ta: String?) {
    fun get(language: Language): String = when (language) {
        Language.EN -> en
        Language.SI -> si?.takeIf { it.isNotBlank() } ?: en
        Language.TA -> ta?.takeIf { it.isNotBlank() } ?: en
    }

    /** True when [language] has no text of its own and falls back to English (the receipt tags it "EN"). */
    fun fallsBack(language: Language): Boolean = language != Language.EN && get(language) == en && en.isNotEmpty() &&
        (if (language == Language.SI) si.isNullOrBlank() else ta.isNullOrBlank())
}

/** An item the till can sell (the snapshot's sku table, M2). */
data class Item(
    val skuId: String,
    val skuCode: String,
    val name: Trilingual,
    val baseUom: String,
    val soldByWeight: Boolean,
    val barcodes: List<String>,
    /** The shelf price, when the snapshot carries one (see [Catalogue]); null asks the cashier. */
    val price: Money?,
    val batchTracked: Boolean = false,
    val expiryTracked: Boolean = false,
    val hasPrintedMrp: Boolean = false,
)

/** Expected line of a scheduled delivery drop in the snapshot (doc 24A §7.3). */
data class ExpectedDropLine(
    val skuId: String,
    val uomCode: String,
    val dispatchedQty: Qty,
    val batchId: String? = null,
    val batchNo: String? = null,
    val expiryDate: LocalDate? = null,
    val printedMrp: Money? = null,
)

/** Expected delivery drop row in the snapshot when M4 DropSnapshotContributor is active (doc 24A §7.3). */
data class ExpectedDrop(
    val dropId: String,
    val dnNumber: String,
    val sellerEntityId: String?,
    val sellerName: String?,
    val deliveryDocumentId: String? = null,
    val dispatchedAt: String? = null,
    val eta: String? = null,
    val lines: List<ExpectedDropLine>,
)

/** An operator who may sign in at this shop (the snapshot's operator table, M1). */
data class Operator(
    val userId: String,
    val displayName: String,
    val language: Language,
    val pinHash: String?,
    val permissions: List<String>,
)

/** The shop itself (the snapshot's location table, M1). */
data class Shop(
    val locationId: String,
    val code: String,
    val name: Trilingual,
    val language: Language,
)

/**
 * A credit customer account from the central `customer` snapshot table (doc 27A §7.3).
 * Never carries NIC hashes/last4, attributes, or consents.
 */
data class CustomerAccount(
    val customerId: String,
    val name: Trilingual,
    val language: Language,
    val phone: String?,
    val accountId: String,
    val accountNo: String,
    val creditLimit: Money,
    val balance: Money,
    val offlineCap: Money?,
    val hardBlock: Boolean,
    val status: String,
    val tags: List<String> = emptyList(),
)

/** Customer account decorated with live local unacknowledged charges/repayments for the till UI. */
data class CustomerAccountView(
    val account: CustomerAccount,
    val pendingCharges: Money = Money.ZERO,
    val pendingRepayments: Money = Money.ZERO,
) {
    val provisionalBalance: Money get() = account.balance + pendingCharges - pendingRepayments
    val availableCredit: Money get() = account.creditLimit - provisionalBalance
    val isOverLimit: Boolean get() = provisionalBalance > account.creditLimit
}

/**
 * The typed view of the live snapshot the sell screen works with: items by barcode and by name,
 * operators, the shop.
 *
 * Prices: central's snapshot has no price table yet (the M3 contributor is not built; doc 32 section
 * 5.1 lists prices). The till reads a table named `price` (row: sku_id, unit_price) when central
 * sends one, then a local price book (a file the shop can be given for the trial), and otherwise
 * asks the cashier to key the price. See the till README, "Deviations".
 */
class Catalogue(
    snapshot: SnapshotState,
    localPrices: Map<String, Money> = emptyMap(),
    val businessDate: LocalDate? = null,
) {

    val items: List<Item>
    val operators: List<Operator>
    val shop: Shop?
    val expectedDrops: List<ExpectedDrop>
    val customers: List<CustomerAccount>
    /**
     * The location's configuration items (doc 32 section 5.1, "configuration items for the
     * location"), key to value, from a table `config` (row: key, value) when central sends one;
     * the kernel's contributor for it is not built yet, so the till keeps its defaults until then.
     */
    val config: Map<String, String>
    private val byBarcode: Map<String, Item>
    private val customersByAccountId: Map<String, CustomerAccount>
    private val customersById: Map<String, CustomerAccount>
    private val memberEligibility: Map<String, Boolean>
    private val employeeEligibility: Map<String, Boolean>

    init {
        config = snapshot.table("config").mapNotNull { row ->
            val d = row.data ?: return@mapNotNull null
            val key = d.str("key") ?: return@mapNotNull null
            val value = d.str("value") ?: return@mapNotNull null
            key to value
        }.toMap()

        val hasAuthoritativePriceList = snapshot.table("price_list_line").isNotEmpty()

        val retailPriceLines = snapshot.table("price_list_line").mapNotNull { row ->
            val d = row.data ?: return@mapNotNull null
            if (row.applyFrom != null && businessDate != null && row.applyFrom > businessDate) return@mapNotNull null
            val effFromStr = d.str("effective_from")
            val effFromDate = effFromStr?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (businessDate != null && effFromDate != null && effFromDate > businessDate) return@mapNotNull null
            val effToStr = d.str("effective_to")
            val effToDate = effToStr?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (businessDate != null && effToDate != null && effToDate < businessDate) return@mapNotNull null

            val tierStr = d.str("tier_from_qty")
            if (tierStr != null && (tierStr.toDoubleOrNull() ?: 0.0) > 0.0) return@mapNotNull null

            val sku = d.str("sku_id") ?: return@mapNotNull null
            val uom = d.str("uom_code") ?: return@mapNotNull null
            val priceStr = d.str("price") ?: d.str("unit_price") ?: return@mapNotNull null
            (sku to uom) to ((effFromStr ?: "") to Money.parse(priceStr))
        }.groupBy({ it.first }, { it.second })
            .mapValues { (_, entries) -> entries.maxByOrNull { it.first }?.second }

        val legacyTestPrices = if (hasAuthoritativePriceList) {
            emptyMap()
        } else {
            snapshot.table("price").mapNotNull { row ->
                val data = row.data ?: return@mapNotNull null
                val sku = data.str("sku_id") ?: return@mapNotNull null
                val priceStr = data.str("unit_price") ?: data.str("price") ?: return@mapNotNull null
                sku to Money.parse(priceStr)
            }.toMap()
        }

        items = snapshot.table("sku").mapNotNull { row ->
            val d = row.data ?: return@mapNotNull null
            if (d.str("status") == "RETIRED") return@mapNotNull null
            val barcodes = (d["barcodes"] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonObject)?.str("barcode")
            }
            val baseUom = d.str("base_uom_code") ?: "EA"
            val authoritativePrice = retailPriceLines[row.rowId to baseUom]
            val resolvedPrice = authoritativePrice
                ?: legacyTestPrices[row.rowId]
                ?: barcodes.firstNotNullOfOrNull { localPrices[it] }
                ?: localPrices[row.rowId]
                ?: localPrices[d.str("sku_code") ?: ""]
            Item(
                skuId = row.rowId,
                skuCode = d.str("sku_code") ?: "",
                name = Trilingual(d.str("short_name_en") ?: d.str("sku_code") ?: "?", d.str("short_name_si"), d.str("short_name_ta")),
                baseUom = baseUom,
                soldByWeight = d["sold_by_weight"]?.jsonPrimitive?.booleanOrNull ?: false,
                barcodes = barcodes,
                price = resolvedPrice,
                batchTracked = d["batch_tracked"]?.jsonPrimitive?.booleanOrNull ?: false,
                expiryTracked = d["expiry_tracked"]?.jsonPrimitive?.booleanOrNull ?: false,
                hasPrintedMrp = d["has_printed_mrp"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }.sortedBy { it.name.en }
        byBarcode = buildMap {
            items.forEach { item ->
                item.barcodes.forEach { bc ->
                    val trimmed = bc.trim()
                    put(trimmed, item)
                    val stripped = trimmed.trimStart('0')
                    if (stripped.isNotEmpty() && !containsKey(stripped)) {
                        put(stripped, item)
                    }
                }
            }
        }
        operators = snapshot.table("operator").mapNotNull { row ->
            val d = row.data ?: return@mapNotNull null
            Operator(
                userId = row.rowId,
                displayName = d.str("display_name") ?: row.rowId,
                language = Language.of(d.str("language")),
                pinHash = d.str("pin_hash"),
                permissions = (d["permissions"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull },
            )
        }.sortedBy { it.displayName }
        shop = snapshot.table("location").firstOrNull()?.let { row ->
            val d = row.data!!
            Shop(
                locationId = row.rowId,
                code = d.str("location_code") ?: "",
                name = Trilingual(d.str("name_en") ?: "", d.str("name_si"), d.str("name_ta")),
                language = Language.of(d.str("language")),
            )
        }

        memberEligibility = snapshot.table("member_discount_eligibility").mapNotNull { row ->
            val d = row.data ?: return@mapNotNull null
            val no = d.str("member_no")?.trim() ?: return@mapNotNull null
            val active = d["active"]?.jsonPrimitive?.booleanOrNull ?: (d.str("active") == "true")
            no.lowercase() to active
        }.toMap()

        employeeEligibility = snapshot.table("employee_discount_eligibility").mapNotNull { row ->
            val d = row.data ?: return@mapNotNull null
            val no = d.str("employee_no")?.trim() ?: return@mapNotNull null
            val active = d["active"]?.jsonPrimitive?.booleanOrNull ?: (d.str("active") == "true")
            no.lowercase() to active
        }.toMap()

        expectedDrops = snapshot.table("expected_drop").mapNotNull { row ->
            val d = row.data ?: return@mapNotNull null
            val dropLines = (d["lines"] as? JsonArray).orEmpty().mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val skuId = obj.str("sku_id") ?: obj.str("skuId") ?: return@mapNotNull null
                val uom = obj.str("uom") ?: obj.str("uom_code") ?: "EA"
                val qtyStr = obj.str("dispatched_qty") ?: obj.str("dispatchedQty") ?: return@mapNotNull null
                val dispatchedQty = runCatching { Qty.parse(qtyStr) }.getOrNull() ?: return@mapNotNull null
                val expiry = (obj.str("expiry_date") ?: obj.str("expiryDate"))?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                val mrp = (obj.str("printed_mrp") ?: obj.str("printedMrp"))?.let { runCatching { Money.parse(it) }.getOrNull() }
                ExpectedDropLine(
                    skuId = skuId,
                    uomCode = uom,
                    dispatchedQty = dispatchedQty,
                    batchId = obj.str("batch_id") ?: obj.str("batchId"),
                    batchNo = obj.str("batch_no") ?: obj.str("batchNo"),
                    expiryDate = expiry,
                    printedMrp = mrp,
                )
            }
            ExpectedDrop(
                dropId = d.str("drop_id") ?: d.str("dropId") ?: row.rowId,
                dnNumber = d.str("dn_number") ?: d.str("dnNumber") ?: row.rowId,
                sellerEntityId = d.str("seller_entity_id") ?: d.str("sellerEntityId"),
                sellerName = d.str("seller_name") ?: d.str("sellerName"),
                deliveryDocumentId = d.str("delivery_document_id") ?: d.str("deliveryDocumentId"),
                dispatchedAt = d.str("dispatched_at") ?: d.str("dispatchedAt"),
                eta = d.str("eta"),
                lines = dropLines,
            )
        }.sortedBy { it.dnNumber }

        customers = snapshot.table("customer").mapNotNull { row ->
            val d = row.data ?: return@mapNotNull null
            val accountId = d.str("account_id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val accountNo = d.str("account_no")?.takeIf { it.isNotBlank() } ?: ""
            val nameEn = (d.str("display_name") ?: d.str("display_name_en"))?.takeIf { it.isNotBlank() } ?: accountNo
            val creditLimit = d.str("credit_limit")?.let { runCatching { Money.parse(it) }.getOrNull() } ?: Money.ZERO
            val balance = d.str("balance")?.let { runCatching { Money.parse(it) }.getOrNull() } ?: Money.ZERO
            val offlineCap = d.str("offline_cap")?.takeIf { it.isNotBlank() }?.let { runCatching { Money.parse(it) }.getOrNull() }
            val hardBlock = d["hard_block"]?.jsonPrimitive?.booleanOrNull ?: (d.str("hard_block") == "true")
            val status = (d.str("status") ?: "OPEN").uppercase()
            val tags = (d["tags"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull }
            CustomerAccount(
                customerId = row.rowId,
                name = Trilingual(nameEn, d.str("display_name_si"), d.str("display_name_ta")),
                language = Language.of(d.str("language")),
                phone = d.str("phone")?.takeIf { it.isNotBlank() },
                accountId = accountId,
                accountNo = accountNo,
                creditLimit = creditLimit,
                balance = balance,
                offlineCap = offlineCap,
                hardBlock = hardBlock,
                status = status,
                tags = tags,
            )
        }.sortedWith(compareBy({ it.accountNo }, { it.name.en }))
        customersByAccountId = customers.associateBy { it.accountId }
        customersById = customers.associateBy { it.customerId }
    }

    fun byBarcode(code: String): Item? = byBarcode[code.trim()]

    /** Looks up an item by its SKU code, matching exact code or stripped leading zeros. */
    fun bySkuCode(code: String): Item? {
        val trimmed = code.trim()
        val stripped = trimmed.trimStart('0')
        return items.firstOrNull { it.skuCode == trimmed || (stripped.isNotEmpty() && it.skuCode == stripped) }
    }

    /** Looks up an item by GTIN (14-digit or stripped leading zeros). */
    fun byGtin(gtin: String): Item? {
        val trimmed = gtin.trim()
        val stripped = trimmed.trimStart('0')
        return byBarcode[trimmed] ?: (if (stripped.isNotEmpty()) byBarcode[stripped] else null)
    }

    /** Resolves member discount eligibility offline: trimmed and case-insensitive (PGL-M1-06). */
    fun isMemberEligible(memberNo: String): Boolean =
        memberEligibility[memberNo.trim().lowercase()] == true

    /** Resolves employee discount eligibility offline: trimmed and case-insensitive (PGL-M1-06). */
    fun isEmployeeEligible(employeeNo: String): Boolean =
        employeeEligibility[employeeNo.trim().lowercase()] == true

    /** Items whose name (any language), code or barcode contains [query]. */
    fun search(query: String, limit: Int = 20): List<Item> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return items.asSequence().filter { item ->
            item.name.en.lowercase().contains(q) || item.name.si?.contains(q) == true ||
                item.name.ta?.contains(q) == true || item.skuCode.lowercase().contains(q) ||
                item.barcodes.any { it.contains(q) }
        }.take(limit).toList()
    }

    fun customerByAccountId(accountId: String): CustomerAccount? = customersByAccountId[accountId]

    fun customerById(customerId: String): CustomerAccount? = customersById[customerId]

    /** Searches active/suspended customer accounts by phone number, account number, or display name. */
    fun searchCustomers(query: String, limit: Int = 20): List<CustomerAccount> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return customers.take(limit)
        val q = trimmed.lowercase()
        val digits = trimmed.filter { it.isDigit() }
        val prefixed = digits.startsWith("0") || digits.startsWith("94")
        val localDigits = stripSriLankaPrefix(digits)
        return customers.asSequence().filter { customer ->
            val phoneMatch = customer.phone?.let { p ->
                val phoneDigits = p.filter { it.isDigit() }
                val phoneLocal = stripSriLankaPrefix(phoneDigits)
                p.lowercase().contains(q) ||
                    (digits.isNotEmpty() && phoneDigits.contains(digits)) ||
                    (localDigits.isNotEmpty() && if (prefixed) phoneLocal.startsWith(localDigits) else phoneLocal.contains(localDigits))
            } == true
            phoneMatch ||
                customer.accountNo.lowercase().contains(q) ||
                customer.name.en.lowercase().contains(q) ||
                customer.name.si?.lowercase()?.contains(q) == true ||
                customer.name.ta?.lowercase()?.contains(q) == true
        }.take(limit).toList()
    }

    private fun stripSriLankaPrefix(digits: String): String = when {
        digits.startsWith("94") && digits.length >= 3 -> digits.drop(2)
        digits.startsWith("0") && digits.length >= 2 -> digits.drop(1)
        else -> digits
    }

    private fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull
}
