package com.yijie.xiangqi.data.settings

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 本地敏感字符串（BYOK API Key）的加解密。 */
interface SecretCipher {
    fun encrypt(plain: String): String

    /** 解密失败（密钥被清除、数据损坏）返回 null。 */
    fun decrypt(encoded: String): String?
}

/**
 * AES-256-GCM 实现：输出 Base64(版本 1 字节 + 12 字节 IV + 密文含 16 字节 tag)。
 * 密钥由 [keyProvider] 提供，Android 端为 Keystore 中不可导出的密钥，JVM 测试中为内存密钥。
 */
open class AesGcmCipher(private val keyProvider: () -> SecretKey) : SecretCipher {

    override fun encrypt(plain: String): String {
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.ENCRYPT_MODE, keyProvider())
        val iv = c.iv
        require(iv.size == IV_LEN) { "unexpected IV length ${iv.size}" }
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        val out = ByteArray(1 + iv.size + ct.size)
        out[0] = VERSION
        iv.copyInto(out, 1)
        ct.copyInto(out, 1 + iv.size)
        return Base64.getEncoder().encodeToString(out)
    }

    override fun decrypt(encoded: String): String? = runCatching {
        val raw = Base64.getDecoder().decode(encoded)
        if (raw.size < 1 + IV_LEN + TAG_BITS / 8 || raw[0] != VERSION) return null
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(TAG_BITS, raw, 1, IV_LEN))
        String(c.doFinal(raw, 1 + IV_LEN, raw.size - 1 - IV_LEN), Charsets.UTF_8)
    }.getOrNull()

    companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LEN = 12
        const val TAG_BITS = 128
        private const val VERSION: Byte = 1
    }
}

/** Android Keystore 中的 AES-GCM 密钥（不可导出，卸载即失效）。 */
class AndroidKeystoreCipher(private val alias: String = DEFAULT_ALIAS) : AesGcmCipher({ obtainKey(alias) }) {
    companion object {
        const val DEFAULT_ALIAS = "yijie_byok_key"
        private const val PROVIDER = "AndroidKeyStore"

        @Synchronized
        fun obtainKey(alias: String): SecretKey {
            val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
            (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
            gen.init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            return gen.generateKey()
        }
    }
}
