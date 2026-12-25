package com.kharcha.app.sms

/**
 * The UPI address (VPA) an alert names, and what to call whoever it belongs to. "c.verma.sbi.blr@ybl" is "C Verma";
 * a shop's QR code such as "q123456789@ybl" names nobody, so the address itself is shown.
 */
object UpiAddress {
    // Not an email address: those have a domain after the @.
    private val rx = Regex("""(?i)\b(?:to|from|towards|at|by|vpa)\s+(?:vpa\s+)?([a-z0-9._\-]+)[@¡]([a-z][a-z0-9]*+)(?!\.(?:com|in|co|net|org|bank)\b)""")

    /** Made by a payment company for one QR code or machine; the rest is a serial number. */
    private val codeRx = Regex("""(?:paytmqr|paytm[.-]?[a-z]?\d|bharatpe[.-]?\d|gpay-\d|vyapar\.\d|q\d|eazypay|ezetap|pinelabs|mab\.\d).*""")

    /** Banks and payment companies people and shops put behind their name. What follows is a branch or serial number. */
    private val services = setOf(
        "sbi", "hdfc", "hdfcbank", "icici", "icicibank", "axis", "axisbank", "kotak", "hsbc", "pnb", "boi", "bob", "idfc", "idbi", "yes", "yesbank", "canara", "indus", "indusind",
        "ybl", "ibl", "axl", "upi", "vpa", "qr", "bd", "rzp", "razorpay", "payu", "cf", "cashfree", "pg", "billdesk", "easebuzz", "juspay", "ccavenue", "paytm", "phonepe", "gpay", "bharatpe",
    )

    fun find(text: String): String? = rx.find(text)?.let { it.groupValues[1].trim('.', '-', '_').lowercase() + "@" + it.groupValues[2].lowercase() }?.takeIf { it[0] != '@' }

    private val anyRx = Regex("""(?i)[a-z0-9._\-]+[@¡][a-z][a-z0-9]*""")

    /** [text] with the addresses taken out. */
    fun without(text: String) = anyRx.replace(text, " ")

    /** Whether [name] is an address, because nothing in it was a name. */
    fun isAddress(name: String) = '@' in name

    fun nameOf(address: String): String {
        val handle = address.substringBefore('@')
        if (codeRx.matches(handle)) return address
        val words = handle.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        val end = words.withIndex().firstOrNull { it.index > 0 && it.value in services && words.take(it.index).any(::isName) }?.index ?: words.size
        val name = words.take(end)
        if (name.none(::isName)) return if (name.any { it.length >= 3 }) name.first { it.length >= 3 }.replaceFirstChar(Char::uppercase) else address
        return name.joinToString(" ") { it.replaceFirstChar(Char::uppercase) }.take(40).trim()
    }

    private fun isName(word: String) = word.length >= 3 && word !in services

    /** What versions before 1.5.4 called [address]: only what is before its first dot. */
    fun oldNameOf(address: String): String {
        val handle = address.substringBefore('@')
        return SmsParser.tidyWords(handle.substringBefore('.').replace(Regex("[0-9]{6,}"), "")).ifBlank { SmsParser.tidyWords(handle) }
    }
}
