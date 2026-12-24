package app.anotelly.android

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.RequiresApi
import app.anotelly.core.ui.Biometric
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume

/**
 * A second sealed copy of the vault's key, which the phone's secure hardware opens only for a strong fingerprint or face. A new
 * fingerprint added to the phone makes it useless on purpose; the passcode then sets it up again.
 */
@RequiresApi(Build.VERSION_CODES.R)
class AndroidBiometric(private val activity: () -> Activity?, private val file: File) : Biometric {
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun make(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG).setInvalidatedByBiometricEnrollment(true).build())
        generateKey()
    }

    override suspend fun keep(key: ByteArray): Boolean = runCatching {
        forget()
        val c = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, make()) }
        val open = ask(c) ?: return false
        file.writeText(Base64.encodeToString(open.iv, Base64.NO_WRAP) + "|" + Base64.encodeToString(open.doFinal(key), Base64.NO_WRAP))
        true
    }.getOrDefault(false)

    override suspend fun read(): ByteArray? {
        val (iv, data) = runCatching { file.readText().split('|').map { Base64.decode(it, Base64.NO_WRAP) } }.getOrNull()?.takeIf { it.size == 2 } ?: return null
        val c = try {
            Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, store.getKey(NAME, null) as SecretKey, GCMParameterSpec(128, iv)) }
        } catch (_: KeyPermanentlyInvalidatedException) { forget(); return null } catch (_: Exception) { return null }
        return ask(c)?.let { runCatching { it.doFinal(data) }.getOrNull() }
    }

    override fun forget() { file.delete(); runCatching { store.deleteEntry(NAME) } }

    private suspend fun ask(c: Cipher): Cipher? = suspendCancellableCoroutine { go ->
        val a = activity()
        if (a == null) { go.resume(null); return@suspendCancellableCoroutine }
        val stop = CancellationSignal()
        go.invokeOnCancellation { stop.cancel() }
        BiometricPrompt.Builder(a).setTitle(a.getString(R.string.biometric_title)).setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButton(a.getString(R.string.biometric_passcode), a.mainExecutor) { _, _ -> if (go.isActive) go.resume(null) }.build()
            .authenticate(BiometricPrompt.CryptoObject(c), stop, a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { if (go.isActive) go.resume(result.cryptoObject?.cipher) }
                override fun onAuthenticationError(code: Int, text: CharSequence) { if (go.isActive) go.resume(null) }
            })
    }

    companion object {
        private const val NAME = "anotelly-vault"
        private const val MODE = "AES/GCM/NoPadding"
        fun available(a: Activity) =
            a.getSystemService(BiometricManager::class.java)?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    }
}
