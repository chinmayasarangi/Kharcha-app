package com.kharcha.app.alerts

import com.kharcha.app.data.Duplicates
import com.kharcha.app.data.TxnType
import com.kharcha.app.sms.ParsedSms
import com.kharcha.app.sms.SmsKind
import com.kharcha.app.sms.SmsParser

/** Finds the completed payment, if any, that a notification announces. Offers, requests, reminders and failures give null. */
object AlertText {
    /** [text] is the part worth keeping; [sender] is who it says it is from, when that isn't simply the app. */
    class Alert(val text: String, val parsed: ParsedSms, val sender: String? = null)

    private const val MAX = 2_000
    private const val AMOUNT = """(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    private const val NAME = """([\p{L}0-9][\p{L}0-9 &._'’*@+\-]{1,60}?)"""
    private const val END = """(?=\s+(?:on|using|via|with|from|in|is|was|has|successfully|successful|completed|towards|for|at|upi|ref)\b|\.(?:\s|$)|[,;:!(|]|\s*$)"""

    private val notPaid = Regex(
        """(?i)\b(request(?:s|ed|ing)?|cash\s?back|rewards?|scratch|won|win|offers?|coupon|voucher|discount|fail(?:ed|ure)?|pending|processing|declined|unsuccessful|""" +
            """could\s?n[o']t|not completed|due|overdue|remind(?:er)?|upcoming|will be|scheduled|autopay|mandate|otp|get|earn|save|upto|up to|pay now|expir\w+|cancel\w*|loan|limit)\b"""
    )
    private val sent = listOf(
        Regex("""(?i)\b(?:paid|sent|transferred)\s+$AMOUNT\s+to\s+$NAME$END"""),
        Regex("""(?i)$AMOUNT\s+(?:(?:has been|was|is)\s+)?(?:successfully\s+)?(?:paid|sent|transferred)\s+(?:successfully\s+)?to\s+$NAME$END"""),
        Regex("""(?i)\bpayment\s+of\s+$AMOUNT\s+(?:to|at)\s+$NAME\s+(?:is |was |has been )?(?:successful|completed|done)\b"""),
        Regex("""(?i)\bpayment\s+(?:successful|completed|done)\W+$AMOUNT\s+(?:paid\s+)?to\s+$NAME$END"""),
    )
    private val received = listOf(
        Regex("""(?i)\breceived\s+(?:a payment of\s+)?$AMOUNT\s+from\s+$NAME$END"""),
        Regex("""(?i)$AMOUNT\s+(?:(?:has been|was)\s+)?received\s+from\s+$NAME$END"""),
    )
    /** "Asha Rao paid you ₹300": here the name comes first. */
    private val paidYou = Regex("""(?i)(?:^|[.;:!]\s*)$NAME\s+(?:has\s+)?(?:paid|sent)\s+you\s+$AMOUNT""")

    fun read(kind: AppKind, title: String, text: String): Alert? {
        val t = flatten(title.take(200)); val b = flatten(text.take(MAX))
        return when (kind) {
            AppKind.UPI -> upi(t, b) ?: passage("$t; $b")
            AppKind.BANK -> passage("$t; $b")
            AppKind.MAIL -> if (!bankName.containsMatchIn(t) || skipSubject.containsMatchIn(b.substringBefore(';'))) null else passage(b, t)
        }
    }

    private fun upi(title: String, text: String): Alert? {
        val whole = listOf(title, text).filter { it.isNotEmpty() }.joinToString("; ")
        if (notPaid.containsMatchIn(whole)) return null
        val card = SmsParser.parse(whole)?.takeIf { it.kind == SmsKind.CARD_PAYMENT }
        if (card != null) return Alert(whole, card)
        val number = SmsParser.parse(whole)?.last4.orEmpty()
        // The title can be the start of the sentence ("Asha Rao" / "paid you ₹300"), so it is also tried joined up.
        for (s in listOf(title, text, "$title $text")) {
            paidYou.find(s)?.let { return alert(whole, it.groupValues[2], it.groupValues[1], TxnType.INCOME, number) }
            sent.firstNotNullOfOrNull { it.find(s) }?.let { return alert(whole, it.groupValues[1], it.groupValues[2], TxnType.EXPENSE, number) }
            received.firstNotNullOfOrNull { it.find(s) }?.let { return alert(whole, it.groupValues[1], it.groupValues[2], TxnType.INCOME, number) }
        }
        return null
    }

    private fun alert(whole: String, amount: String, name: String, type: TxnType, last4: String): Alert? {
        val rs = amount.replace(",", "").toDoubleOrNull()?.takeIf { it > 0 } ?: return null
        val who = name.substringBefore('@').trim()
        val merchant = if (Regex("(?i)^(you|your|bank|account|a/?c)\\b.*").matches(who)) "" else SmsParser.tidy(who)
        return Alert(whole, ParsedSms(rs, type, merchant.ifEmpty { if (type == TxnType.INCOME) "Credit" else "" }, last4))
    }

    // ---- Longer texts from banks: cut down to the sentence about the transaction, which the SMS parser can read ----

    private val bankName = Regex(
        """(?i)\b(hdfc|icici|axis|sbi|state bank|kotak|hsbc|indusind|idfc|yes bank|au (?:small|bank)|bob|baroda|amex|american express|onecard|jupiter|federal|pnb|punjab national|canara|union bank|citi)"""
    )
    private val skipSubject = Regex("""(?i)\b(e-?statement|statement|otp|one.?time|offers?|rewards?|log(?:ged)?.?in|password|newsletter)\b""")
    private val amountRx = Regex("(?i)$AMOUNT")
    private val moved = Regex("""(?i)\b(debited|credited|spent|paid|sent|received|withdrawn|used|charged|deposited|transaction of|refund(?:ed)?)\b""")
    private val greeting = Regex("""(?i)\b(?:dear|hi|hello)\b[^,;!]{0,60}[,;!]""")
    /** Advice and legal text after the transaction. It mentions OTPs, fraud and so on, which would mislead the parser. */
    private val footer = Regex(
        """(?i)(\bif (?:you|this|not|the)\b|\bin case\b|\bnot you\b|\bplease\b|\bfor (?:any|more|further|assistance)\b|\b(?:never|do not|don't) (?:share|disclose|reply)\b|""" +
            """\b(?:warm |kind |best )?regards\b|\bsincerely\b|\balways open\b|\bto (?:report|block|dispute|know more)\b|\bthank(?:s| you) for\b|\bdisclaimer\b|\bterms (?:and|&)\b|©|https?://)"""
    )
    /** HDFC: "to VPA q12345678@ybl RAVI STORES on 10-12-26" names the payee after the UPI id. */
    private val payee = Regex("""(?i)\bvpa\s+[a-z0-9._\-]+@[a-z]+\s+(?!on\b)([a-z][a-z .&'\-]{2,50}?)\s+on\b""")

    private fun passage(text: String, sender: String? = null): Alert? {
        for (m in amountRx.findAll(text).take(6)) {
            var from = maxOf(0, m.range.first - 220)
            greeting.findAll(text.substring(from, m.range.first)).lastOrNull()?.let { from += it.range.last + 1 }
            var piece = text.substring(from, minOf(text.length, m.range.last + 321))
            val at = m.range.first - from
            footer.find(piece, minOf(piece.length, at + m.value.length))?.let { piece = piece.substring(0, it.range.first) }
            piece = piece.trim(' ', ';', ',', '|')
            if (!moved.containsMatchIn(piece)) continue
            val p = SmsParser.parse(piece) ?: continue
            // Every real alert names the account or card, or carries a UPI reference. An advert has neither.
            if (p.last4.isEmpty() && p.cardLast4.isEmpty() && Duplicates.refs(piece).isEmpty()) continue
            val name = payee.find(piece)?.groupValues?.get(1)?.trim()
            return Alert(piece, if (name != null) p.copy(merchant = SmsParser.tidy(name)) else p, sender)
        }
        return null
    }

    /** One line, with the original line ends kept as ";" so names don't run into the next line. */
    fun flatten(text: String): String {
        val lines = text.replace(Regex("[\\u00a0\\u200b-\\u200f\\u2066-\\u2069\\ufeff\\t ]+"), " ").lines().map { it.trim() }.filter { it.isNotEmpty() }
        val sb = StringBuilder()
        for (l in lines) {
            if (sb.isNotEmpty()) sb.append(if (sb.endsWith(":")) " " else "; ")
            sb.append(l)
        }
        return sb.toString()
    }
}
