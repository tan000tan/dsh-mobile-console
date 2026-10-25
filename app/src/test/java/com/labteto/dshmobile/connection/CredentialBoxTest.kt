package com.labteto.dshmobile.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 凭据封装（需求基线 #31）的纯逻辑测试：JVM 环境无 Android Keystore，
 * 用可逆替身验证封装语义；Keystore 真实路径属运行时行为（真机待验证）。
 */
class CredentialBoxTest {

    // 简单可逆替身：字节取反（模拟"有密钥才能解"的形态）
    private val encrypt: (String) -> ByteArray = { plain ->
        plain.toByteArray(Charsets.UTF_8).map { it.toInt().inv().toByte() }.toByteArray()
    }
    private val decrypt: (ByteArray) -> String = { blob ->
        String(blob.map { it.toInt().inv().toByte() }.toByteArray(), Charsets.UTF_8)
    }

    @Test
    fun roundTripThroughPrefix() {
        val json = """[{"id":"h1","host":"10.0.0.5","port":3090,"basePath":"/e2e0000"}]"""
        val stored = CredentialBox.wrap(encrypt, json)
        assertTrue("封装必须带 enc1: 前缀", stored.startsWith(CredentialBox.PREFIX))
        assertEquals(json, CredentialBox.unwrap(decrypt, stored))
    }

    @Test
    fun legacyPlaintextPassesThrough() {
        val json = """[{"id":"h1","host":"10.0.0.5","port":3090}]"""
        assertEquals("历史明文必须原样读出（平滑迁移）", json, CredentialBox.unwrap(decrypt, json))
        assertEquals("无加密能力时按明文落盘（声明的回退）", json, CredentialBox.wrap(null, json))
        assertEquals("无解密能力时按原文返回", json, CredentialBox.unwrap(null, json))
    }

    @Test
    fun corruptDataFallsBackToStored() {
        val stored = CredentialBox.PREFIX + "!!!不是合法密文!!!"
        assertEquals("解密失败不得静默改写", stored, CredentialBox.unwrap(decrypt, stored))
    }

    @Test
    fun ciphertextDoesNotContainPlaintext() {
        val secret = "secret-token-value-abc123"
        val stored = CredentialBox.wrap(encrypt, secret)
        assertTrue("封装结果不得包含明文", !stored.contains(secret))
        assertTrue(CredentialBox.unwrap(decrypt, stored) == secret)
    }
}
