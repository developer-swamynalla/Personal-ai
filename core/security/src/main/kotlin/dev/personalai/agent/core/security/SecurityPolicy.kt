package dev.personalai.agent.core.security

/**
 * Static, auditable security policy. Everything the gate blocks is listed here so it can be
 * reviewed in one place and shown to the user on the Security screen.
 *
 * The lists are conservative by design: adding a package here can only make the agent do less.
 */
object SecurityPolicy {

    /**
     * Payment, banking and wallet apps. The agent may open them (with confirmation) and then
     * stops: it never reads or interacts with their screens.
     */
    val financialPackages: Set<String> = setOf(
        // UPI / wallets
        "com.phonepe.app",
        "com.google.android.apps.nbu.paisa.user", // Google Pay (India)
        "com.google.android.apps.walletnfcrel", // Google Wallet
        "net.one97.paytm",
        "in.org.npci.upiapp", // BHIM
        "in.amazon.mShop.android.shopping.pay",
        "com.mobikwik_new",
        "com.freecharge.android",
        "com.dreamplug.androidapp", // CRED
        "com.paypal.android.p2pmobile",
        "com.samsung.android.spay",
        // Banks (India)
        "com.sbi.lotusintouch", // YONO SBI
        "com.sbi.SBIFreedomPlus",
        "com.snapwork.hdfc",
        "com.csam.icici.bank.imobile",
        "com.axis.mobile",
        "com.msf.kbank.mobile", // Kotak
        "com.bankofbaroda.mconnect",
        "com.infrasoft.uboi", // Union Bank
        "com.canarabank.mobility",
        "com.pnb.pnbone",
        "com.idbibank.abhay_card",
        "com.fss.indus", // IndusInd
        "com.yesbank",
        "com.kvb.mobilebanking",
        "com.federalbank.fedmobile",
    )

    /**
     * Apps that host credentials, device security or permission grants. Treated like financial
     * apps: no screen reading, no interaction.
     */
    val sensitiveSystemPackages: Set<String> = setOf(
        "com.android.systemui", // lock screen, biometric prompt
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.google.android.gms", // account sign-in, payment sheets, biometric flows
        "com.android.vending.billing",
        "com.android.keychain",
        "com.android.credentialmanager",
        // Password managers
        "com.x8bit.bitwarden",
        "com.agilebits.onepassword",
        "com.lastpass.lpandroid",
        "com.dashlane",
        "keepass2android.keepass2android",
    )

    /** Package-name fragments that mark an app as financial even if it is not listed above. */
    val financialPackageHints: List<String> = listOf(
        "bank", "upi", "wallet", "pay", "finance", "loan", "trading", "broker",
    )

    /**
     * Phrases that identify protected authentication or payment workflows on any screen.
     * Matched case-insensitively against visible text, content descriptions and hints.
     */
    val protectedScreenPhrases: List<String> = listOf(
        "upi pin", "enter pin", "enter your pin", "mpin", "m-pin", "set pin", "change pin",
        "otp", "one time password", "one-time password", "verification code",
        "cvv", "cvc", "card number", "expiry date", "net banking", "netbanking",
        "debit card", "credit card", "account number", "ifsc",
        "password", "passcode", "passphrase",
        "fingerprint", "face unlock", "biometric", "use screen lock",
        "authorize payment", "authorise payment", "confirm payment", "proceed to pay",
        "pay securely", "npci", "bhim",
        "screen lock", "unlock",
        "enter amount", "send money", "transfer money", "add money", "bank account", "beneficiary",
    )

    /** Settings sections whose modification the agent must not automate. */
    val securitySettingsPhrases: List<String> = listOf(
        "screen lock", "fingerprint", "face unlock", "device admin", "device administrators",
        "encryption", "trusted credentials", "install unknown apps", "developer options",
        "smart lock", "find my device", "security", "privacy", "passwords",
    )

    /** App display names (lower case) that identify payment and banking apps before resolution. */
    val financialAppNameHints: List<String> = listOf(
        "phonepe", "phone pe", "google pay", "gpay", "g pay", "paytm", "bhim", "upi", "bank",
        "wallet", "cred", "mobikwik", "freecharge", "paypal", "yono", "imobile", "pay",
    )

    /** URL schemes the agent may open. Everything else (upi:, intent:, file:, javascript:...) is denied. */
    val allowedUrlSchemes: Set<String> = setOf("http", "https")

    /**
     * Snapshots older than this are considered stale: the screen may have changed, so protection
     * status is unknown.
     */
    const val MAX_SNAPSHOT_AGE_MILLIS: Long = 3_000

    fun isFinancialPackage(packageName: String): Boolean {
        val lower = packageName.lowercase()
        if (packageName in financialPackages) return true
        return financialPackageHints.any { hint ->
            lower.split('.', '_').any { segment -> segment.contains(hint) }
        }
    }

    fun isFinancialAppName(appName: String): Boolean {
        val lower = TextNormalizer.normalize(appName)
        return financialAppNameHints.any { hint ->
            Regex("(?<![\\p{L}])" + Regex.escape(hint) + "(?![\\p{L}])").containsMatchIn(lower)
        }
    }

    fun isSensitiveSystemPackage(packageName: String): Boolean =
        packageName in sensitiveSystemPackages

    fun isProtectedPackage(packageName: String): Boolean =
        isFinancialPackage(packageName) || isSensitiveSystemPackage(packageName)
}
