package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Cifra y descifra secretos (API keys, contraseñas, tokens) antes de guardarlos en disco. */
interface SecretCipher {
    fun encrypt(plain: String): String

    /**
     * Devuelve el secreto en claro. Un valor sin el prefijo de cifrado se considera de una versión
     * anterior de la app y se devuelve tal cual (luego se vuelve a guardar cifrado). Si no se puede
     * descifrar (p. ej. copia de seguridad restaurada en otro móvil, sin la clave) devuelve null.
     */
    fun decrypt(stored: String): String?

    fun isEncrypted(stored: String): Boolean = stored.startsWith(PREFIX)

    companion object {
        const val PREFIX = "enc1:"
    }
}

/**
 * AES-256-GCM con una clave que vive en el Android Keystore: no se puede extraer del dispositivo,
 * así que una copia del almacenamiento de la app no sirve para leer las credenciales.
 */
class KeystoreSecretCipher : SecretCipher {

    private val key: SecretKey by lazy { loadOrCreateKey() }

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val payload = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return SecretCipher.PREFIX + Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    override fun decrypt(stored: String): String? {
        if (!isEncrypted(stored)) return stored
        return runCatchingCancellable {
            val payload = Base64.decode(stored.removePrefix(SecretCipher.PREFIX), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, payload, 0, IV_BYTES))
            String(cipher.doFinal(payload, IV_BYTES, payload.size - IV_BYTES), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun loadOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "hondana_secrets"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
