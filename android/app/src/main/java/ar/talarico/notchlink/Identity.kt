// The phone's own TLS certificate, kept in the AndroidKeyStore (the private key never leaves the secure hardware).
// Used by Server (HTTPS) and Client (client certificate, which LocalSend 1.19 requires). Its SHA-256 is the fingerprint
// the Mac uses to recognise the phone and verify it is talking to it.
package ar.talarico.notchlink

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Calendar
import java.util.Date
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.security.auth.x500.X500Principal

object Identity {
    private const val ALIAS = "notchlink-tls"
    private val keyStore: KeyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    /** Creates the key and certificate on first run. Call before using anything else. */
    fun ensure() {
        if (keyStore.containsAlias(ALIAS)) return
        // EC P-256: the keystore self-signs it and every TLS client accepts it.
        val until = Calendar.getInstance().apply { add(Calendar.YEAR, 100) }.time
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(
                KeyProperties.DIGEST_NONE,
                KeyProperties.DIGEST_SHA256,
                KeyProperties.DIGEST_SHA384,
                KeyProperties.DIGEST_SHA512,
            )
            .setCertificateSubject(X500Principal("CN=LocalSend User"))
            .setCertificateSerialNumber(BigInteger.ONE)
            .setCertificateNotBefore(Date(System.currentTimeMillis() - 86_400_000))
            .setCertificateNotAfter(until)
            .build()
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        generator.initialize(spec)
        generator.generateKeyPair()
    }

    val certificate: X509Certificate get() = keyStore.getCertificate(ALIAS) as X509Certificate
    private val privateKey: PrivateKey get() = keyStore.getKey(ALIAS, null) as PrivateKey

    val fingerprint: String by lazy { sha256Hex(certificate.encoded) }

    /** KeyManager that always presents this certificate, both as server and as client. */
    val keyManager = object : X509ExtendedKeyManager() {
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
        override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
        override fun getCertificateChain(alias: String?) = arrayOf(certificate)
        override fun getPrivateKey(alias: String?) = privateKey
    }
}
