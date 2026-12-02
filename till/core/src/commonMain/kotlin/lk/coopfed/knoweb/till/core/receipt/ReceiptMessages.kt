package lk.coopfed.knoweb.till.core.receipt

import lk.coopfed.knoweb.till.core.snapshot.Language

/**
 * The fixed words on the paper in each language (doc 26 section 3.4: "trilingual fixed strings").
 * The Sinhala and Tamil wording is a first draft for the trial and wants a translator's review
 * before a pilot; it moves to the shared message catalogue with the till screens.
 */
data class ReceiptMessages(
    val receipt: String,
    val date: String,
    val cashier: String,
    val counter: String,
    val total: String,
    val cash: String,
    val change: String,
    val thanks: String,
    val reprint: String,
    val zReport: String,
    val businessDate: String,
    val opened: String,
    val closed: String,
    val receipts: String,
    val sales: String,
    val float: String,
    val expected: String,
    val counted: String,
    val variance: String,
    /** "{n}" stands for the count. */
    val refusedFacts: String,
    val card: String = "Card",
    val wallet: String = "Wallet",
    val qr: String = "QR",
    val cashDrop: String = "Cash Drop",
    val payout: String = "Pay-out",
    val amount: String = "Amount",
    val reason: String = "Reason",
    val drops: String = "Cash drops",
    val payouts: String = "Pay-outs",
    val cashierSignature: String = "Cashier signature",
    val supervisorSignature: String = "Supervisor signature",
    val accountTender: String = "Account (Khata)",
    val khataRepayment: String = "Khata Repayment",
    val customerLabel: String = "Customer",
    val accountNoLabel: String = "Account No",
    val previousBalance: String = "Previous balance",
    val newBalance: String = "New balance (provisional)",
    val khataRepayments: String = "Khata repayments",
) {
    companion object {
        private val EN = ReceiptMessages(
            receipt = "Receipt", date = "Date", cashier = "Cashier", counter = "Counter", total = "Total",
            cash = "Cash", change = "Change", thanks = "Thank you", reprint = "REPRINT", zReport = "Z REPORT",
            businessDate = "Business date", opened = "Opened", closed = "Closed", receipts = "Receipts",
            sales = "Sales", float = "Float", expected = "Expected cash", counted = "Counted cash",
            variance = "Variance", refusedFacts = "{n} facts refused by central, see the office",
            card = "Card", wallet = "Wallet", qr = "QR",
            cashDrop = "Cash Drop", payout = "Pay-out", amount = "Amount", reason = "Reason",
            drops = "Cash drops", payouts = "Pay-outs",
            cashierSignature = "Cashier signature", supervisorSignature = "Supervisor signature",
            accountTender = "Account (Khata)", khataRepayment = "Khata Repayment",
            customerLabel = "Customer", accountNoLabel = "Account No",
            previousBalance = "Previous balance", newBalance = "New balance (provisional)",
            khataRepayments = "Khata repayments",
        )
        private val SI = ReceiptMessages(
            receipt = "රිසිට්පත", date = "දිනය", cashier = "මුදල් අයකැමි", counter = "කවුන්ටරය",
            total = "එකතුව", cash = "මුදල්", change = "ඉතිරි මුදල", thanks = "ස්තූතියි",
            reprint = "නැවත මුද්‍රණය", zReport = "Z වාර්තාව", businessDate = "ව්‍යාපාර දිනය",
            opened = "ආරම්භය", closed = "අවසානය", receipts = "රිසිට්පත්", sales = "විකුණුම්",
            float = "ආරම්භක මුදල", expected = "අපේක්ෂිත මුදල", counted = "ගණන් කළ මුදල",
            variance = "වෙනස", refusedFacts = "මධ්‍යස්ථානය ප්‍රතික්ෂේප කළ වාර්තා {n}ක්, කාර්යාලය අමතන්න",
            card = "කාඩ්පත", wallet = "පසුම්බිය", qr = "QR",
            cashDrop = "මුදල් තැන්පතුව", payout = "මුදල් ගෙවීම", amount = "මුදල", reason = "හේතුව",
            drops = "මුදල් තැන්පතු", payouts = "මුදල් ගෙවීම්",
            cashierSignature = "අයකැමි අත්සන", supervisorSignature = "පරීක්ෂක අත්සන",
            accountTender = "ණය ගිණුම", khataRepayment = "ණය ගෙවීම",
            customerLabel = "පාරිභෝගිකයා", accountNoLabel = "ගිණුම් අංකය",
            previousBalance = "පෙර ශේෂය", newBalance = "නව ශේෂය (තාවකාලික)",
            khataRepayments = "ණය ගෙවීම්",
        )
        private val TA = ReceiptMessages(
            receipt = "ரசீது", date = "தேதி", cashier = "காசாளர்", counter = "கவுண்டர்",
            total = "மொத்தம்", cash = "பணம்", change = "மீதி", thanks = "நன்றி",
            reprint = "மறுஅச்சு", zReport = "Z அறிக்கை", businessDate = "வணிக தேதி",
            opened = "தொடக்கம்", closed = "முடிவு", receipts = "ரசீதுகள்", sales = "விற்பனை",
            float = "தொடக்கப் பணம்", expected = "எதிர்பார்க்கும் பணம்", counted = "எண்ணிய பணம்",
            variance = "வேறுபாடு", refusedFacts = "மையம் நிராகரித்த {n} பதிவுகள், அலுவலகத்தை அணுகவும்",
            card = "அட்டை", wallet = "பணப்பை", qr = "QR",
            cashDrop = "பண வைப்பு", payout = "பணம் செலுத்துதல்", amount = "தொகை", reason = "காரணம்",
            drops = "பண வைப்புகள்", payouts = "பணம் செலுத்துதல்கள்",
            cashierSignature = "காசாளர் கையொப்பம்", supervisorSignature = "மேற்பார்வையாளர் கையொப்பம்",
            accountTender = "கடன் கணக்கு", khataRepayment = "கடன் திருப்பிச் செலுத்தல்",
            customerLabel = "வாடிக்கையாளர்", accountNoLabel = "கணக்கு எண்",
            previousBalance = "முந்தைய இருப்பு", newBalance = "புதிய இருப்பு (தற்காலிக)",
            khataRepayments = "கடன் வரவுகள்",
        )

        fun of(language: Language): ReceiptMessages = when (language) {
            Language.EN -> EN
            Language.SI -> SI
            Language.TA -> TA
        }
    }
}
