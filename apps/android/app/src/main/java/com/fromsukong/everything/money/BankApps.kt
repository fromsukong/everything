package com.fromsukong.everything.money

import android.content.Context
import android.content.Intent
import java.util.Locale

/** Generic list of Thai bank and wallet apps; installed ones are watched by default. */
object BankApps {
    val SUGGESTED: List<String> = listOf(
        "com.kasikorn.retail.mbanking.wap",
        "com.kasikornbank.makebykbank",
        "com.kasikornbank.kbiz",
        "com.scb.phone",
        "com.bbl.mobilebanking",
        "ktbcs.netbank",
        "com.ktb.customer.qr",
        "com.krungsri.kma",
        "com.TMBTOUCH.PRODUCTION",
        "com.mobilife.gsb.mymo",
        "com.kkp.kkpmobile",
        "com.dimekkp.dimeapp",
        "th.co.truemoney.wallet",
        "com.beeasy.airpay",
        "com.tapktc.app",
        "com.google.android.apps.walletnfcrel",
        "com.bitkub",
        "com.binance.dev",
    )

    private val suggestedSet = SUGGESTED.toSet()

    fun isSuggested(packageName: String): Boolean = packageName in suggestedSet

    fun loadEntries(context: Context, selection: CaptureSelection): List<BankAppEntry> {
        val pm = context.packageManager
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val activities = runCatching { pm.queryIntentActivities(launchIntent, 0) }.getOrDefault(emptyList())
        val labelsByPackage = LinkedHashMap<String, String>()
        activities.forEach { info ->
            val activityInfo = info.activityInfo ?: return@forEach
            val pkg = activityInfo.packageName ?: return@forEach
            if (pkg == context.packageName || labelsByPackage.containsKey(pkg)) return@forEach
            val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
            labelsByPackage[pkg] = label.ifBlank { pkg }
        }
        val installedSuggested = labelsByPackage.keys.filter { isSuggested(it) }.toSet()
        val effective = selection.effective(installedSuggested)
        return labelsByPackage.map { (pkg, label) ->
            BankAppEntry(
                packageName = pkg,
                label = label,
                suggested = isSuggested(pkg),
                enabled = pkg in effective,
            )
        }.sortedWith(
            compareByDescending<BankAppEntry> { it.suggested }
                .thenBy { it.label.lowercase(Locale.US) }
                .thenBy { it.packageName },
        )
    }
}

data class BankAppEntry(
    val packageName: String,
    val label: String,
    val suggested: Boolean,
    val enabled: Boolean,
)

/** SharedPreferences store of `disabled` and `extra` package sets. */
class CaptureSelection(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun disabled(): Set<String> = prefs.getStringSet(KEY_DISABLED, emptySet()).orEmpty().toSet()

    fun extra(): Set<String> = prefs.getStringSet(KEY_EXTRA, emptySet()).orEmpty().toSet()

    /** Effective = (installed suggested - disabled) union extra. */
    fun effective(installedSuggested: Set<String>): Set<String> =
        (installedSuggested - disabled()) + extra()

    /** Equivalent for an app that is already known to be installed (used on the notification path). */
    fun isWatching(packageName: String): Boolean =
        packageName in extra() ||
            (BankApps.isSuggested(packageName) && packageName !in disabled())

    fun setEnabled(packageName: String, enabled: Boolean) {
        val disabled = disabled()
        val extra = extra()
        val nextDisabled: Set<String>
        val nextExtra: Set<String>
        if (enabled) {
            nextDisabled = disabled - packageName
            nextExtra = if (BankApps.isSuggested(packageName)) extra - packageName else extra + packageName
        } else {
            nextExtra = extra - packageName
            nextDisabled = if (BankApps.isSuggested(packageName)) disabled + packageName else disabled
        }
        prefs.edit()
            .putStringSet(KEY_DISABLED, nextDisabled)
            .putStringSet(KEY_EXTRA, nextExtra)
            .apply()
    }

    companion object {
        internal const val PREFS_NAME = "everything_money_capture"
        private const val KEY_DISABLED = "disabled"
        private const val KEY_EXTRA = "extra"
    }
}
