package com.kharcha.app.sms

import com.kharcha.app.data.TxnType

enum class SmsKind {
    NORMAL,
    /** Paying a credit card bill. Recorded as one transfer from the bank to the card, never as spending or income. */
    CARD_PAYMENT,
    /** Money back for a purchase. Recorded as a negative expense, so it takes the spend off the category. */
    REFUND,
}

data class ParsedSms(
    val amount: Double,
    /** TRANSFER for [SmsKind.CARD_PAYMENT]; EXPENSE (with a positive amount) for [SmsKind.REFUND]. */
    val type: TxnType,
    val merchant: String,
    /** Account (or card, for card spends) the SMS is about. For a card payment: the bank account it was paid from. */
    val last4: String,
    val kind: SmsKind = SmsKind.NORMAL,
    /** For a card payment: the card that was paid, when the SMS names it. */
    val cardLast4: String = "",
    /** For a card payment: true when this is the bank's "debited" SMS, false for the card's "payment received" SMS. */
    val fromBank: Boolean = false,
)

/**
 * Heuristic parser for Indian bank / card / UPI transaction alerts, e.g.
 *  "Rs.450.00 debited from A/c XX1234 on 12-12-26 to VPA swiggy@icici (UPI Ref 1234)."
 *  "INR 2,499.00 spent on your HDFC Bank Credit Card ending 5678 at AMAZON on 2026-12-11"
 *  "Your a/c no. XXXXXX9012 is credited with INR 50,000.00 on 31-12-26 by NEFT SALARY"
 */
object SmsParser {

    private val amountRx = Regex("""(?i)(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")
    private val debitRx = Regex(
        """(?i)\b(debited|spent|paid|withdrawn|withdrawal|purchase|purchased|sent|deducted|charged|used|txn of|transaction of|transaction number \w+ for|dr\.?|for using (?:your )?(?:\w+ ){0,3}card)\b"""
    )
    private val creditRx = Regex("""(?i)\b(credited|received|deposited|refund(?:ed)?|reversed|cr\.?)\b""")
    private val ignoreRx = Regex(
        """(?i)(\botp\b|one.?time.?password|verification code|will be debited|is due|due on|due date|""" +
            """minimum amount|min\.? amt|statement|pre-?approved|loan offer|apply now|eligible|""" +
            """request(?:ed)? money|collect request|has requested|failed|declined|unsuccessful|""" +
            """emi of|bill generated|will be deducted|converted into emi|to receive your|e-?voucher|\\bup to rs)"""
    )
    private val last4Rx = Regex(
        """(?i)(?:a/?c|acct|account|card|ac)\s*(?:no\.?|number)?\s*(?:ending(?:\s*with)?|ending in)?\s*[:\-]?\s*[x*.\s]*(\d{3,6})"""
    )
    /** HDFC net banking: "debited from HDFC Bank XX1234", with no word for the account. Only a masked number counts. */
    private val bankNumberRx = Regex("""(?i)\bbank\s+[x*]+\s*(\d{3,6})\b""")
    /** "NEFT Dr-ABCD0001234-ASHA VERMA-...": who the money went to, after the branch code. */
    private val neftNameRx = Regex("""(?i)\b(?:NEFT|RTGS|IMPS)\s*(?:[DC]R)?\s*-\s*[a-z]{4}0[a-z0-9]{6}\s*-\s*([a-z][a-z0-9 &.']{2,60}?)\s*(?:-|$)""")
    // Card bill payments: "...debited ... towards HDFC Credit Card XX5678", "Payment of Rs 5,000 received on your SBI Card",
    // "paid to CRED". A purchase made with a card ("spent on your credit card at AMAZON") is not a bill payment.
    private val cardMentionRx = Regex("""(?i)(credit\s*card|\bcc\b|\bcard\b)""")
    private val cardPaymentRx = Regex(
        """(?i)(payment\s+(?:of|for|towards|received|has been|is)|thank(?:s| you)\s+for\s+(?:the\s+|your\s+)?payment|""" +
            """towards\s+(?:your\s+)?(?:[a-z]+\s+){0,3}(?:credit\s*)?card|card\s*(?:bill|dues?|payment|outstanding)|""" +
            """\bcc\s*(?:bill|payment|pay)\b|repayment|received\s+(?:a\s+|your\s+)?payment)"""
    )
    private val credAppRx = Regex("""(?i)(cred\.club|credclub|cred\s+club|@cred|\bcred\b|\bccbp\b|creditcard\.?bill|cc\s*bill\s*pay)""")
    private val refundRx = Regex("""(?i)\b(refund(?:ed)?|reversal|reversed)\b""")
    private val cardLast4Rx = Regex(
        """(?i)card\s*(?:no\.?|number)?\s*(?:ending(?:\s*(?:with|in))?)?\s*[:\-]?\s*[x*.\s]*(\d{4})\b"""
    )
    private val acctLast4Rx = Regex(
        """(?i)(?:a/?c|acct|account|\bac)\s*(?:no\.?|number)?\s*(?:ending(?:\s*(?:with|in))?)?\s*[:\-]?\s*[x*.\s]*(\d{3,6})"""
    )
    private val vpaRx = Regex("""(?i)(?:to|from|towards|at)\s+(?:vpa\s+)?([a-z0-9._\-]+)[@¡][a-z]+""")
    /** Axis: "UPI/P2M/123456789012/Merchant or Person Not you?" (credits: ".../NAME /BANK/note"). */
    private val upiRefRx = Regex("""(?i)\bUPI/P2[AM]/\d+/([^/;]+?)\s*(?:[/;]|$)""")
    /** HDFC SmartPay: "Bill Paid: City Power Board Bill 123456789012 of Rs..." */
    private val billPaidRx = Regex("""(?i)\bbill\s+paid[:!]?\s+(.+?)\s+(?:bill\s+)?\d{6,}""")
    /** "Your Swiggy Order #123 of Rs..." */
    private val orderRx = Regex("""(?i)\byour\s+([a-z][a-z0-9]{2,20})\s+order\b""")
    /** Axis debit: "debited from A/c no. XX1234 on BLINKIT 12-12-2026 10:00:00 IST". */
    private val onDateRx = Regex("""(?i)\bon\s+([a-z][a-z0-9 &._'*+\-]{1,40}?)\s+\d{1,2}[-/]\d{1,2}[-/]\d{2,4}\b""")
    /** ICICI: "spent using ICICI Bank Card XX1234 on 12-Dec-26 on AMAZON PAY IN E. Avl Limit". */
    private val onMerchantLimitRx = Regex("""(?i)\bon\s+([a-z][a-z0-9 &._'*+\-]{2,40}?)\.?\s+(?:avl|avbl|available)\b""")
    /** Axis card: "... 12-12-26 10:00:00 IST Flipkart Avl Limit". */
    private val afterTimeRx = Regex("""(?i)(?:\b(?:ist|[ap]m)|\d{2}:\d{2}:\d{2}(?:\s+ist)?)\s+(?:at\s+)?([a-z][a-z0-9 &._'*+\-]{1,40}?)\.?\s+(?:avl|avbl|available)\b""")
    /** Sending to an account number the bank only shows as "X1234". */
    private val toAccountRx = Regex("""(?i)\bto\s+(?:a/?c\s*(?:no\.?)?\s*)?[x*]+(\d{3,4})\b""")
    private val merchantRx = Regex(
        """(?i)(?:\bat\b|@|\bto\b|\btowards\b|\bfor\b|\binfo[:\-]?|\bby\b|\bfrom\b)\s*([A-Za-z0-9._+][A-Za-z0-9 &._'*+/\-]{2,60}?)(?=\s+(?:on|to|ref|upi|avl|avbl|avail|available|via|using|txn|thru|dated|is|has|at|for|with|paid|will|was|successfully|basis)\b|[.,;:(]|\s*$)"""
    )
    private val noiseMerchant = Regex(
        """(?i)^(your|you|a/?c|ac|acct|account|card|bank|the|rs|inr|upi|neft|imps|rtgs|ref|txn|mobile|refund|reversal|xx.*|\d+)$"""
    )

    fun isLikelyBankSender(sender: String): Boolean {
        // Indian commercial senders look like "AX-HDFCBK", "VM-SBIUPI", "JD-ICICIT"; personal numbers are digits.
        val s = sender.uppercase()
        return !s.replace("+", "").all { it.isDigit() } || s.length <= 8
    }

    private val balanceRx = Regex("""(?i)\bbal(?:ance)?\b\.?\s*(?:is|:|-)?\s*(?:rs\.?|inr|₹)?\s*(-?[\d,]+(?:\.\d+)?)""")

    /** The account balance the bank states in an SMS ("Avl bal Rs.12,345.67"), or null when it gives none. */
    fun balance(body: String): Double? =
        balanceRx.find(body.replace('\n', ' '))?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()

    private val debitCardRx = Regex("""(?i)\bdebit\s*(?:/\s*atm\s*)?card""")
    private val cardUsedRx = Regex("""(?i)\b(spent|withdrawn|used|purchase|txn|transaction)\b""")
    private val blockCreditRx = Regex("""(?i)\bblock\s+cc\b""")
    private val blockDebitRx = Regex("""(?i)\bblock\s+dc\b""")

    /** The SMS itself says it is a debit card; [isDebitCard] also works it out from the wording. */
    fun namesDebitCard(body: String): Boolean =
        !blockCreditRx.containsMatchIn(body) && (blockDebitRx.containsMatchIn(body) || debitCardRx.containsMatchIn(body))

    private val limitRx = Regex("""(?i)\b(limit|lmt)\b""")

    /**
     * Whether an SMS is about a debit card, so the money left a bank account. Newer HDFC messages just say "HDFC Bank Card x1234";
     * then the number to block it ("SMS BLOCK DC") tells, or that there is an account balance and no credit limit.
     */
    fun isDebitCard(body: String): Boolean {
        val text = body.replace('\n', ' ')
        return when {
            blockCreditRx.containsMatchIn(text) -> false
            namesDebitCard(text) -> true
            text.contains("credit card", ignoreCase = true) || !cardMentionRx.containsMatchIn(text) -> false
            else -> cardUsedRx.containsMatchIn(text) && balanceRx.containsMatchIn(text) && !limitRx.containsMatchIn(text)
        }
    }

    fun parse(body: String): ParsedSms? {
        val text = body.replace('\n', ' ')
        if (ignoreRx.containsMatchIn(text)) return null
        val amountMatch = amountRx.find(text) ?: return null
        val amount = amountMatch.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        if (amount <= 0.0) return null

        val d = debitRx.find(text)
        val c = creditRx.find(text)
        val type = when {
            d != null && c != null -> if (d.range.first < c.range.first) TxnType.EXPENSE else TxnType.INCOME
            d != null -> TxnType.EXPENSE
            c != null -> TxnType.INCOME
            // "Thank you for your payment of Rs 3,000 on your SBI Card" says neither debited nor credited.
            cardMentionRx.containsMatchIn(text) && cardPaymentRx.containsMatchIn(text) -> TxnType.INCOME
            else -> return null
        }

        val last4 = (last4Rx.find(text) ?: bankNumberRx.find(text))?.groupValues?.get(1)?.takeLast(4) ?: ""

        val mentionsCard = cardMentionRx.containsMatchIn(text) && !isDebitCard(text)
        val viaCred = type == TxnType.EXPENSE && credAppRx.containsMatchIn(text)
        if (viaCred || (mentionsCard && cardPaymentRx.containsMatchIn(text))) {
            val fromBank = type == TxnType.EXPENSE
            return ParsedSms(
                amount, TxnType.TRANSFER, "Credit card bill",
                // Paid with a debit card: the number is that card's, not the credit card's.
                last4 = if (fromBank) acctLast4Rx.find(text)?.groupValues?.get(1)?.takeLast(4) ?: (if (isDebitCard(text)) last4 else "") else "",
                kind = SmsKind.CARD_PAYMENT,
                cardLast4 = if (isDebitCard(text)) "" else cardLast4Rx.find(text)?.groupValues?.get(1) ?: "",
                fromBank = fromBank,
            )
        }
        if (type == TxnType.INCOME && refundRx.containsMatchIn(text)) {
            return ParsedSms(amount, TxnType.EXPENSE, extractMerchant(text, TxnType.INCOME).takeIf { it != "Credit" } ?: "Refund", last4, SmsKind.REFUND)
        }
        val merchant = extractMerchant(text, type)
        return ParsedSms(amount, type, merchant, last4)
    }

    /** Where a bank's boilerplate starts ("To report fraud call…", "If not you…"): nothing after it is a merchant. */
    private val boilerplateRx = Regex(
        """(?i)\b(to\s+report|report\s+(?:fraud|unauthori[sz]ed|dispute)|not\s+you|if\s+not\s+(?:done|you|made)|""" +
            """fraud|dispute|to\s+block|sms\s+block|call\s+(?:us\s+)?(?:on|at)?\s*\d|toll\s*free|download\s|click\s|visit\s)"""
    )

    private fun extractMerchant(fullText: String, type: TxnType): String {
        val text = fullText.substring(0, boilerplateRx.find(fullText)?.range?.first ?: fullText.length)
        for (rx in listOf(upiRefRx, neftNameRx, billPaidRx, orderRx)) {
            rx.find(text)?.groupValues?.get(1)?.let { clean(it) }?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        vpaRx.find(text)?.let { m ->
            val handle = m.groupValues[1]
            return prettify(handle.substringBefore('.').replace(Regex("[0-9]{6,}"), ""))
                .ifBlank { prettify(handle) }
        }
        for (rx in listOf(onDateRx, onMerchantLimitRx, afterTimeRx)) {
            rx.find(text)?.groupValues?.get(1)?.let { clean(it) }?.takeIf { usable(it) }?.let { return it }
        }
        for (m in merchantRx.findAll(text)) {
            val cand = m.groupValues[1].trim().trimEnd('.', '-')
            if (cand.length >= 3 && !noiseMerchant.matches(cand) && cand.count { it.isLetter() } >= 3 &&
                !cand.contains(Regex("(?i)\\b(rs|inr|transaction)\\b")) && !bankNumberRx.containsMatchIn(cand) &&
                !cand.contains(Regex("(?i)\\b(a/?c|acct|account|card)\\b"))
            ) {
                return clean(cand)
            }
        }
        // Money received "to A/c XX1234" is the user's own account, not somebody they paid.
        if (type != TxnType.INCOME) toAccountRx.find(text)?.let { return "Transfer ••${it.groupValues[1]}" }
        return if (type == TxnType.INCOME) "Credit" else ""
    }

    /** Tidies a merchant string cut from an SMS: stray dots, underscores and spaces around it. */
    private fun clean(s: String): String = prettify(s.trim().trim('.', '_', '-', ' ', '*'))

    private fun usable(s: String) = s.length >= 3 && s.count { it.isLetter() } >= 3 && !noiseMerchant.matches(s) &&
        !s.contains(Regex("(?i)\\b(a/?c|acct|account|card|ist)\\b"))

    fun tidy(name: String): String = clean(name)

    private fun prettify(s: String): String =
        s.trim().split(Regex("\\s+")).joinToString(" ") { w ->
            if (w.length <= 3 && w.all { it.isUpperCase() }) w
            else w.lowercase().replaceFirstChar { it.uppercase() }
        }.take(40)
}
