package com.kharcha.app.data

import com.kharcha.app.data.OwnTransfers.Match
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When a debit and a credit are one transfer, when to ask, and when not. Made-up data. */
class OwnTransfersTest {
    private val min = 60_000L
    private val accounts = listOf(Account(id = 1, uid = "a", name = "Alpha"), Account(id = 2, uid = "b", name = "Beta"),
        Account(id = 3, uid = "p", name = "Alpha - Holiday", parentUid = "a"), Account(id = 4, uid = "c", name = "Card", type = AccountType.CREDIT_CARD))
    private val rules = OwnTransfers(accounts, listOf("asha", "verma")) { _, _ -> false }
    private var n = 0L

    private fun side(type: TxnType, at: Long, who: String = "", body: String = "", acc: Long = if (type == TxnType.EXPENSE) 1 else 2, last4: String = "", known: Boolean = true): OwnTransfers.Side {
        val id = ++n
        return OwnTransfers.Side(
            Txn(id = id, type = type, amount = 500.0, accountId = acc, timestamp = at * min, merchant = who, source = "SMS", smsRef = "s$id"),
            PendingSms(id, "s$id", "AX-BANK", body, at * min, 500.0, type, who, last4, if (known) acc else null, null, null))
    }
    private fun out(at: Long = 0, who: String = "", body: String = "", acc: Long = 1, last4: String = "", known: Boolean = true) = side(TxnType.EXPENSE, at, who, body, acc, last4, known)
    private fun into(at: Long = 0, who: String = "Credit", body: String = "", acc: Long = 2, last4: String = "", known: Boolean = true) = side(TxnType.INCOME, at, who, body, acc, last4, known)

    @Test fun time() {
        assertEquals(Match.SURE, rules.match(out(), into(60))); assertEquals(Match.MAYBE, rules.match(out(), into(61)))
        assertEquals(Match.MAYBE, rules.match(into(), out(360))); assertEquals(Match.NO, rules.match(out(), into(361)))
        assertEquals("own name", Match.SURE, rules.match(out(who = "VERMA A ASHA"), into(110)))
    }
    @Test fun references() {
        val a = "UPI Ref 111122223333"; val b = "UPI Ref 444455556666"
        assertEquals(Match.PROVEN, rules.match(out(body = a, who = "Some Shop"), into(3000, body = a)))
        assertEquals(Match.NO, rules.match(out(body = a), into(1, body = b)))
        assertEquals("one side has none", Match.SURE, rules.match(out(body = a), into(1)))
        assertEquals("different sorts can't be compared", Match.SURE, rules.match(out(body = a), into(1, body = "NEFT/ABCDH00000012345/x")))
    }
    @Test fun whoIsNamed() {
        assertEquals(Match.MAYBE, rules.match(out(who = "Dinner Place"), into(5))); assertEquals(Match.MAYBE, rules.match(out(), into(5, who = "Ravi Kumar")))
        assertEquals(Match.MAYBE, rules.match(out(who = "Asha Verma"), into(5, who = "Ravi Kumar")))
        assertEquals(Match.SURE, rules.match(out(who = "IMPS 1234"), into(5)))
        assertEquals(Match.SURE, rules.match(out(who = "Transfer ••2222"), into(5, last4 = "2222"))); assertEquals(Match.MAYBE, rules.match(out(who = "Transfer ••9999"), into(5, last4 = "2222")))
        assertEquals("its own number", Match.SURE, rules.match(out(last4 = "1111"), into(5, who = "Transfer ••2222", last4 = "2222")))
        assertEquals("Credit", com.kharcha.app.sms.SmsParser.parse("INR 1500.00 credited to A/c no. XX2222 on 25-12-26")!!.merchant)
        assertEquals("the account is only a guess", Match.MAYBE, rules.match(out(), into(5, known = false)))
    }
    @Test fun neverThese() {
        assertEquals(Match.NO, rules.match(out(), into(1, body = "Refund of Rs 500 credited")))
        assertEquals("a pot of the same account", Match.NO, rules.match(out(), into(1, acc = 3)))
        assertEquals(Match.NO, OwnTransfers(accounts, emptyList()) { _, _ -> true }.match(out(), into(1)))
        assertEquals(false, rules.eligible(out(acc = 4).txn))
    }
    @Test fun severalThatFitAreAskedAbout() {
        val o = out(); val a = into(5); val b = into(20)
        assertNull(rules.half(o, listOf(o, a, b))); assertEquals(a, rules.half(o, listOf(o, a)))
        val o2 = out(3)
        assertNull("two debits for one credit", rules.half(a, listOf(o, o2, a))); assertNull(rules.half(o, listOf(o, o2, a)))
        assertEquals(1, rules.questions(listOf(o, o2, a)).size); assertEquals(2, rules.questions(listOf(o, o2, a, b)).size)
    }
}
