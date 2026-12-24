package com.kharcha.app.alerts

import android.content.Context
import android.content.Intent
import android.provider.Telephony

/** What an app's notifications look like, which decides how strictly they are read. */
enum class AppKind { UPI, BANK, MAIL }

class PaymentApp(val pkg: String, val label: String, val kind: AppKind)

/** Apps known to announce payments. They are read by default once the user gives notification access; the user can untick any. */
object PaymentApps {
    val known = listOf(
        PaymentApp("com.google.android.apps.nbu.paisa.user", "Google Pay", AppKind.UPI),
        PaymentApp("com.phonepe.app", "PhonePe", AppKind.UPI),
        PaymentApp("net.one97.paytm", "Paytm", AppKind.UPI),
        PaymentApp("in.org.npci.upiapp", "BHIM", AppKind.UPI),
        PaymentApp("com.dreamplug.androidapp", "CRED", AppKind.UPI),
        PaymentApp("in.amazon.mShop.android.shopping", "Amazon Pay", AppKind.UPI),
        PaymentApp("com.mobikwik_new", "MobiKwik", AppKind.UPI),
        PaymentApp("com.freecharge.android", "Freecharge", AppKind.UPI),
        PaymentApp("com.mgs.hsbcupi", "HSBC Simply Pay", AppKind.UPI),
        PaymentApp("com.hdfcbank.payzapp", "HDFC PayZapp", AppKind.UPI),
        PaymentApp("com.hdfcbank.android.now", "HDFC Bank", AppKind.BANK),
        PaymentApp("com.snapwork.hdfc", "HDFC Bank", AppKind.BANK),
        PaymentApp("com.axis.mobile", "Axis Bank", AppKind.BANK),
        PaymentApp("com.csam.icici.bank.imobile", "ICICI Bank", AppKind.BANK),
        PaymentApp("com.sbi.lotusintouch", "SBI YONO", AppKind.BANK),
        PaymentApp("com.ge.capital.konysbiapp", "SBI Card", AppKind.BANK),
        PaymentApp("com.kotak.bank.mobile", "Kotak Bank", AppKind.BANK),
        PaymentApp("com.msf.kbank.mobile", "Kotak Bank", AppKind.BANK),
        PaymentApp("com.indusind.indie", "IndusInd Bank", AppKind.BANK),
        PaymentApp("in.hsbc.hsbcindia", "HSBC", AppKind.BANK),
        PaymentApp("com.idfcfirstbank.optimus", "IDFC FIRST Bank", AppKind.BANK),
        PaymentApp("com.ausmallfinancebank.amb", "AUBANK", AppKind.BANK),
        PaymentApp("com.bob.fe", "BOB Card", AppKind.BANK),
        PaymentApp("in.irisbyyes.app", "YES Bank", AppKind.BANK),
        PaymentApp("money.jupiter", "Jupiter", AppKind.BANK),
        PaymentApp("com.creditcard.onecard", "OneCard", AppKind.BANK),
        PaymentApp("com.americanexpress.android.acctsvcs.in", "Amex", AppKind.BANK),
        PaymentApp("com.google.android.gm", "Gmail", AppKind.MAIL),
        PaymentApp("com.microsoft.office.outlook", "Outlook", AppKind.MAIL),
    )
    private val byPkg = known.associateBy { it.pkg }

    fun find(pkg: String): PaymentApp? = byPkg[pkg]

    /** Apps with a home screen icon, known payment apps first. The SMS app is left out: SMS are read directly. */
    fun installed(context: Context): List<PaymentApp> {
        val pm = context.packageManager
        val sms = Telephony.Sms.getDefaultSmsPackage(context)
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName != context.packageName && it.activityInfo.packageName != sms }
            .map { r -> find(r.activityInfo.packageName) ?: PaymentApp(r.activityInfo.packageName, r.loadLabel(pm).toString(), AppKind.BANK) }
            .sortedWith(compareBy({ find(it.pkg) == null }, { it.kind }, { it.label.lowercase() }))
    }
}
