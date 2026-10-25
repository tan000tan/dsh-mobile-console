package com.labteto.dshmobile.connection

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 连接凭据的静态封装（需求基线 #31：系统级保护）。
 *
 * 设计：主机配置（含设备令牌路径段）在 DataStore 中以 Android Keystore 的 AES-256-GCM
 * 密钥加密落盘，密钥不出 TEE/Keystore；IV 随机并前置于密文。封装格式 `enc1:<base64(iv+ct)>`。
 * - Keystore 不可用（极少数设备/测试环境）→ 两个操作返回 null，按**原文明文**读写：
 *   宁可维持可用性也不丢失连接配置；该回退行为已在交付文档中声明。
 * - 解密失败（密钥被清除/数据损坏）→ 按原文返回：坏数据不静默改写，留待用户重新配对。
 * - 纯逻辑与 Android 实现分离，加解密语义可在 JVM 单测中用替身验证。
 */
object CredentialBox {
    const val PREFIX = "enc1:"

    /** [encrypt] 把 UTF-8 明文变为密文字节（含 IV）；null 表示无加密能力。 */
    fun wrap(encrypt: ((String) -> ByteArray)?, plain: String): String {
        if (encrypt == null) return plain
        return try {
            PREFIX + java.util.Base64.getEncoder().encodeToString(encrypt(plain))
        } catch (_: Exception) {
            plain // 加密失败：按明文落盘优于丢配置（与回退策略一致）
        }
    }

    /** [decrypt] 接收 iv+ct 字节返回 UTF-8 明文；null 或失败时按原文返回。 */
    fun unwrap(decrypt: ((ByteArray) -> String)?, stored: String): String {
        if (!stored.startsWith(PREFIX)) return stored
        if (decrypt == null) return stored
        return try {
            decrypt(java.util.Base64.getDecoder().decode(stored.removePrefix(PREFIX)))
        } catch (_: Exception) {
            stored // 密钥失效/数据损坏：不静默改写，让上层按原文解析失败自然暴露
        }
    }
}

/** Android Keystore 的加解密操作对；任一环节失败返回 null（调用方回退明文）。 */
object AndroidKeystoreCredentialCipher {
    private const val ALIAS = "dsh-console-creds"
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    fun operations(): Pair<(String) -> ByteArray, (ByteArray) -> String>? = try {
        val key = obtainKey()
        val encrypt: (String) -> ByteArray = { plain ->
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        }
        val decrypt: (ByteArray) -> String = { blob ->
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, blob.copyOfRange(0, IV_LEN)))
            String(cipher.doFinal(blob.copyOfRange(IV_LEN, blob.size)), Charsets.UTF_8)
        }
        encrypt to decrypt
    } catch (_: Exception) {
        null
    }

    private fun obtainKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generator.generateKey()
        return ks.getKey(ALIAS, null) as SecretKey
    }
}
