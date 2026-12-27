package com.example.takwafortress.services.security

import android.accounts.AccountManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.provider.Settings
import android.util.Log
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Security
import java.security.cert.Certificate
import java.util.Date


class TakwaAdbManager private constructor() : AbsAdbConnectionManager() {
    companion object {
        private const val TAG = "TakwaAdbManager"

        @Volatile
        private var INSTANCE: TakwaAdbManager? = null

        fun getInstance(): TakwaAdbManager {
            try {
                Log.d(TAG, "getInstance() called")

                ensureBouncyCastleRegistered()

                if (INSTANCE == null) {
                    synchronized(this) {
                        if (INSTANCE == null) {
                            Log.d(TAG, "Creating new instance...")
                            INSTANCE = TakwaAdbManager()
                            Log.d(TAG, "Instance created successfully")
                        }
                    }
                }

                return INSTANCE!!

            } catch (e: Exception) {
                Log.e(TAG, "❌ FATAL: getInstance() failed", e)
                throw RuntimeException("Failed to get TakwaAdbManager instance: ${e.message}", e)
            }
        }

        private fun ensureBouncyCastleRegistered() {
            try {
                val existingProvider = Security.getProvider("BC")

                if (existingProvider == null) {
                    Log.d(TAG, "Registering BouncyCastle provider...")
                    Security.insertProviderAt(BouncyCastleProvider(), 1)
                    Log.d(TAG, "✅ BouncyCastle registered at position 1")
                } else {
                    Log.d(TAG, "✅ BouncyCastle already registered: ${existingProvider.name} v${existingProvider.version}")
                }

                val bcProvider = Security.getProvider("BC")
                if (bcProvider == null) {
                    throw RuntimeException("BouncyCastle registration failed!")
                }

                Log.d(TAG, "═══════════════════════════════════════")

            } catch (e: Exception) {
                Log.e(TAG, "❌ Failed to register BouncyCastle", e)
                throw RuntimeException("BouncyCastle registration failed: ${e.message}", e)
            }
        }
    }

    private val mPrivateKey: PrivateKey
    private val mCertificate: Certificate

    init {
        try {
            Log.d(TAG, "🔧 Initializing TakwaAdbManager...")
            Log.d(TAG, "   Android version: ${android.os.Build.VERSION.SDK_INT}")
            Log.d(TAG, "   Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")

            val bcProvider = Security.getProvider("BC")
            if (bcProvider == null) {
                throw RuntimeException("BouncyCastle provider not available!")
            }
            Log.d(TAG, "✅ BC provider confirmed")

            setApi(android.os.Build.VERSION.SDK_INT)
            Log.d(TAG, "✅ API level set")

            Log.d(TAG, "Generating RSA key pair...")
            val keyGen = KeyPairGenerator.getInstance("RSA")
            keyGen.initialize(2048)
            val keyPair = keyGen.generateKeyPair()
            Log.d(TAG, "✅ Key pair generated (2048-bit RSA)")

            mPrivateKey = keyPair.private
            Log.d(TAG, "✅ Private key stored")

            Log.d(TAG, "Generating self-signed certificate...")
            mCertificate = generateCert(keyPair)
            Log.d(TAG, "✅ Certificate generated")

            Log.d(TAG, "🎉 TakwaAdbManager initialization complete!")

        } catch (e: Exception) {
            Log.e(TAG, "❌ FATAL: Initialization failed", e)
            Log.e(TAG, "   Exception type: ${e.javaClass.name}")
            Log.e(TAG, "   Message: ${e.message}")
            Log.e(TAG, "   Stack trace:", e)
            throw RuntimeException("TakwaAdbManager init failed: ${e.message}", e)
        }
    }

    override fun getPrivateKey(): PrivateKey = mPrivateKey
    override fun getCertificate(): Certificate = mCertificate
    override fun getDeviceName(): String = "TakwaFortress"

    /**
     * ✅ FINAL FIX: Use Android's native crypto for EVERYTHING
     * BouncyCastle jdk18on is incomplete on Android
     */
    private fun generateCert(keyPair: java.security.KeyPair): Certificate {
        try {
            Log.d(TAG, "🔐 Starting certificate generation...")

            val subject = X500Name("CN=TakwaFortress,O=TakwaFortress,C=US")
            val serial = BigInteger.valueOf(System.currentTimeMillis())
            val notBefore = Date()
            val notAfter = Date(System.currentTimeMillis() + 365L * 24 * 60 * 60 * 1000)

            Log.d(TAG, "   Subject: $subject")
            Log.d(TAG, "   Serial: $serial")

            // ✅ STEP 1: Create signer using Android's default provider
            Log.d(TAG, "   Creating content signer...")
            val signer = JcaContentSignerBuilder("SHA256withRSA")
                .build(keyPair.private)  // No setProvider() - uses Android's default
            Log.d(TAG, "   ✅ Content signer created")

            // ✅ STEP 2: Build certificate holder
            Log.d(TAG, "   Building certificate holder...")
            val certHolder = JcaX509v3CertificateBuilder(
                subject,
                serial,
                notBefore,
                notAfter,
                subject,
                keyPair.public
            ).build(signer)
            Log.d(TAG, "   ✅ Certificate holder created")

            // ✅ STEP 3: Convert to X509 using Android's default provider (NOT BC)
            Log.d(TAG, "   Converting to X509 certificate...")
            val cert = JcaX509CertificateConverter()
                // DON'T call setProvider() - let it use Android's default X.509 support
                .getCertificate(certHolder)
            Log.d(TAG, "   ✅ X509 conversion successful")

            Log.d(TAG, "✅ Certificate generated successfully!")
            Log.d(TAG, "   Type: ${cert.type}")
            Log.d(TAG, "   Issuer: ${cert.issuerX500Principal.name}")
            Log.d(TAG, "   Valid from: ${cert.notBefore}")
            Log.d(TAG, "   Valid until: ${cert.notAfter}")

            return cert

        } catch (e: Exception) {
            Log.e(TAG, "❌ Certificate generation failed", e)
            Log.e(TAG, "   Exception: ${e.javaClass.simpleName}")
            Log.e(TAG, "   Message: ${e.message}")
            throw RuntimeException("Cert generation failed: ${e.message}", e)
        }
    }
}
// WirelessAdbService remains exactly the same as before
class WirelessAdbService(private val context: Context) {

    companion object {
        private const val TAG = "WirelessAdbService"
    }

    suspend fun pairDevice(pairingCode: String, pairingPort: Int): WirelessAdbResult =
        withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "═══════════════════════════════════════")
                Log.d(TAG, "🔗 PAIRING PROCESS STARTED")
                Log.d(TAG, "═══════════════════════════════════════")
                Log.d(TAG, "Host: 127.0.0.1")
                Log.d(TAG, "Port: $pairingPort")
                Log.d(TAG, "Code: ${pairingCode.take(2)}****")

                Log.d(TAG, "Getting TakwaAdbManager instance...")
                val manager = TakwaAdbManager.getInstance()
                Log.d(TAG, "✅ Manager instance obtained")

                Log.d(TAG, "Calling manager.pair()...")
                val paired = manager.pair("127.0.0.1", pairingPort, pairingCode)
                Log.d(TAG, "Pair result: $paired")

                if (paired) {
                    Log.d(TAG, "✅ PAIRING SUCCESSFUL!")
                    Log.d(TAG, "═══════════════════════════════════════")
                    WirelessAdbResult.PairingSuccessNeedConnection
                } else {
                    Log.w(TAG, "❌ PAIRING REJECTED BY DEVICE")
                    Log.d(TAG, "═══════════════════════════════════════")
                    WirelessAdbResult.Failed(
                        "❌ Device rejected pairing\n\n" +
                                "Possible causes:\n" +
                                "• Wrong 6-digit code\n" +
                                "• Wrong port number\n" +
                                "• Code expired\n" +
                                "• Wireless Debugging off\n\n" +
                                "Try generating a new code."
                    )
                }

            } catch (e: Exception) {
                Log.e(TAG, "❌ PAIRING EXCEPTION", e)
                Log.e(TAG, "Exception type: ${e.javaClass.name}")
                Log.e(TAG, "Message: ${e.message}")
                Log.e(TAG, "═══════════════════════════════════════")

                val errorMsg = buildString {
                    append("❌ Pairing failed\n\n")
                    append("Error: ${e.message}\n\n")
                    if (e.message?.contains("algorithm", ignoreCase = true) == true) {
                        append("This is a crypto library issue.\n")
                        append("Try restarting the app.\n\n")
                    } else if (e.message?.contains("timeout", ignoreCase = true) == true) {
                        append("Connection timeout.\n")
                        append("Make sure Wireless Debugging is ON.\n\n")
                    } else if (e.message?.contains("refused", ignoreCase = true) == true) {
                        append("Connection refused.\n")
                        append("Check the port number.\n\n")
                    }
                    append("Technical details:\n")
                    append(e.stackTraceToString().take(500))
                }

                WirelessAdbResult.Failed(errorMsg)
            }
        }


    /**
     * Dynamically resolves which package owns a given account type by querying
     * the PackageManager for all registered AccountAuthenticator services.
     * This works for ANY app — no hardcoded mapping needed.
     */
    suspend fun connectAndSetDeviceOwner(): WirelessAdbResult =
        withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "═══════════════════════════════════════")
                Log.d(TAG, "📡 CONNECTION PROCESS STARTED")
                Log.d(TAG, "═══════════════════════════════════════")

                val manager = TakwaAdbManager.getInstance()

                // ✅ Step 1: Connect, run cleanup, then DISCONNECT cleanly
                manager.autoConnect(context, 30_000L)
                Log.d(TAG, "✅ Connected via ADB (cleanup pass)")

                val leftover = removeAllAccountsViaAdb(manager)
                blockingAccounts = leftover
                if (leftover.isNotEmpty()) {
                    // Don't even try dpm: it would fail. User must remove these in Settings > Accounts.
                    try { manager.disconnect() } catch (_: Exception) {}
                    return@withContext WirelessAdbResult.AccountsExist
                }

                // ✅ Disconnect cleanly before reconnecting for dpm
                try {
                    manager.disconnect()
                    Log.d(TAG, "✅ Disconnected after cleanup")
                } catch (e: Exception) {
                    Log.w(TAG, "disconnect() warning (non-fatal): ${e.message}")
                }
                kotlinx.coroutines.delay(1000)

                // ✅ Step 2: Fresh connection just for dpm
                Log.d(TAG, "🔄 Fresh connect for dpm command...")
                manager.autoConnect(context, 30_000L)
                Log.d(TAG, "✅ Reconnected")

                val command = "dpm set-device-owner com.example.takwafortress/.receivers.DeviceAdminReceiver"
                Log.d(TAG, "Executing: $command")

                val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE)
                        as android.app.admin.DevicePolicyManager

                try {
                    val output = manager.openStream("shell:$command").use { stream: AdbStream ->
                        stream.openInputStream().bufferedReader().readText()
                    }

                    Log.d(TAG, "Command output: $output")
                    Log.d(TAG, "═══════════════════════════════════════")

                    when {
                        output.contains("Success", ignoreCase = true) -> {
                            Log.d(TAG, "✅ DEVICE OWNER ACTIVATED!")
                            WirelessAdbResult.Success
                        }
                        output.contains("account", ignoreCase = true) -> {
                            Log.w(TAG, "❌ ACCOUNTS STILL EXIST AFTER CLEANUP")
                            WirelessAdbResult.AccountsExist
                        }
                        else -> {
                            Log.w(TAG, "❌ UNEXPECTED OUTPUT")
                            WirelessAdbResult.Failed("Activation failed:\n\n$output")
                        }
                    }

                } catch (e: Exception) {
                    // Stream closed = app restarted as Device Owner = likely SUCCESS
                    Log.d(TAG, "Stream closed after dpm command — checking DPM...")
                    kotlinx.coroutines.delay(500)

                    if (dpm.isDeviceOwnerApp(context.packageName)) {
                        Log.d(TAG, "✅ Device Owner confirmed via DPM!")
                        Log.d(TAG, "═══════════════════════════════════════")
                        WirelessAdbResult.Success
                    } else {
                        Log.w(TAG, "❌ Stream closed but NOT Device Owner: ${e.message}")
                        Log.d(TAG, "═══════════════════════════════════════")
                        WirelessAdbResult.Failed("Error: ${e.message}")
                    }
                }

            } catch (e: Exception) {
                Log.e(TAG, "❌ CONNECTION/COMMAND EXCEPTION", e)
                Log.d(TAG, "═══════════════════════════════════════")
                WirelessAdbResult.Failed("Error: ${e.message}")
            }
        }

    /**
     * Tries to clear accounts that would block `dpm set-device-owner`.
     *
     * SAFETY RULES (a previous version bricked a phone by uninstalling
     * com.google.android.ext.services):
     *  - the owner package of an account type is looked up EXACTLY through the
     *    AccountManager authenticator list; there is no keyword / substring matching
     *  - only NON-system apps may be uninstalled, and never boot-critical, default
     *    launcher/keyboard/dialer/SMS, or this app
     *  - system-owned accounts (Google, Samsung, Xiaomi...) are NEVER touched; the user
     *    must remove them in Settings > Accounts
     *  - no sqlite3 / direct database edits
     *
     * @return descriptions of accounts that are STILL on the phone ("name (type)").
     */
    private suspend fun removeAllAccountsViaAdb(manager: TakwaAdbManager): List<String> {
        Log.d(TAG, "🧹 Querying accounts via ADB shell...")

        try { manager.disconnect() } catch (_: Exception) {}
        kotlinx.coroutines.delay(300)
        manager.autoConnect(context, 30_000L)

        val accountRegex = Regex("""Account \{name=(.+?), type=(.+?)\}""")
        fun readAccounts(): List<Pair<String, String>> {
            val out = manager.openStream("shell:dumpsys account").use { stream: AdbStream ->
                stream.openInputStream().bufferedReader().readText()
            }
            return accountRegex.findAll(out)
                .map { it.groupValues[1].trim() to it.groupValues[2].trim() }
                .distinct()
                .toList()
        }

        val accounts = readAccounts()
        if (accounts.isEmpty()) {
            Log.d(TAG, "✅ No accounts found — skipping cleanup")
            return emptyList()
        }
        Log.d(TAG, "🧹 Found ${accounts.size} account(s): $accounts")

        // Exact owner package per account type; each package is uninstalled at most once.
        val toUninstall = linkedSetOf<String>()
        for ((name, type) in accounts) {
            val owner = ownerPackageForAccountType(type)
            when {
                owner == null ->
                    Log.w(TAG, "  ⏭ $type: no owner package found — leaving it (remove in Settings)")
                !isSafeToUninstall(owner) ->
                    Log.w(TAG, "  ⏭ $type owned by $owner (system/critical) — NOT touching it")
                else -> toUninstall.add(owner)
            }
        }

        for (packageName in toUninstall) {
            try {
                try { manager.disconnect() } catch (_: Exception) {}
                kotlinx.coroutines.delay(300)
                manager.autoConnect(context, 30_000L)

                // packageName already validated by isSafeToUninstall (strict name regex)
                val result = manager.openStream("shell:pm uninstall --user 0 $packageName")
                    .use { stream: AdbStream -> stream.openInputStream().bufferedReader().readText().trim() }
                Log.d(TAG, "    uninstall result for $packageName: $result")
            } catch (e: Exception) {
                Log.w(TAG, "  ⚠️ Uninstall of $packageName failed: ${e.message}")
            }
        }

        // Poll until accounts are gone (only worth waiting if we removed something)
        var remaining = accounts
        val maxAttempts = if (toUninstall.isEmpty()) 1 else 10
        for (attempt in 1..maxAttempts) {
            if (toUninstall.isNotEmpty()) kotlinx.coroutines.delay(1500)
            try {
                try { manager.disconnect() } catch (_: Exception) {}
                kotlinx.coroutines.delay(300)
                manager.autoConnect(context, 30_000L)
                remaining = readAccounts()
                Log.d(TAG, "  🔍 Account check attempt $attempt: ${remaining.size} account(s) remaining")
                if (remaining.isEmpty()) break
            } catch (e: Exception) {
                Log.w(TAG, "  Account check attempt $attempt failed: ${e.message}")
            }
        }

        val left = remaining.map { (n, t) -> "$n ($t)" }
        Log.d(TAG, if (left.isEmpty()) "✅ Account cleanup complete" else "⚠️ Accounts remain: $left")
        return left
    }

    /**
     * Returns ALL installed packages whose name contains the keyword.
     * This is critical for suites like Microsoft Office where the account
     * type "com.microsoft.office" may be owned by outlook, teams, word, etc.
     */
    /** Exact package that registered the authenticator for [type] (no guessing). */
    private fun ownerPackageForAccountType(type: String): String? = try {
        AccountManager.get(context).authenticatorTypes.firstOrNull { it.type == type }?.packageName
    } catch (e: Exception) {
        Log.w(TAG, "ownerPackageForAccountType($type) failed: ${e.message}")
        null
    }

    private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    /** True only for ordinary user-installed apps that are safe to remove. */
    private fun isSafeToUninstall(pkg: String): Boolean {
        if (!PACKAGE_NAME_REGEX.matches(pkg)) return false          // also blocks shell injection
        if (pkg == context.packageName) return false
        if (SystemSafetyGuard.isBootCritical(pkg)) return false
        if (SystemSafetyGuard.isDefaultCriticalApp(context, pkg)) return false
        return try {
            val flags = context.packageManager.getApplicationInfo(pkg, 0).flags
            flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
        } catch (e: Exception) { false }                              // unknown → don't touch
    }

    /** Accounts that blocked the last activation attempt, e.g. "me@gmail.com (com.google)". */
    @Volatile var blockingAccounts: List<String> = emptyList()
        private set

    fun getPairingInstructions(): String = """
        🛡️ Wireless ADB Activation:
        
        1. Settings → Developer Options
        2. Turn ON "Wireless Debugging"
        3. Tap "Pair device with pairing code"
        4. Copy BOTH values:
           • 6-digit code
           • Port number (5 digits)
        5. Enter below and tap Activate
    """.trimIndent()

    fun isWirelessDebuggingEnabled(): Boolean {
        return try {
            Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.ADB_ENABLED, 0
            ) == 1
        } catch (_: Exception) { false }
    }

    fun hasConflictingAccounts(): Boolean =
        AccountManager.get(context).accounts.isNotEmpty()
}
sealed class WirelessAdbResult {
    object Success : WirelessAdbResult()
    object AccountsExist : WirelessAdbResult()
    object PairingSuccessNeedConnection : WirelessAdbResult()
    data class Failed(val reason: String) : WirelessAdbResult()
}