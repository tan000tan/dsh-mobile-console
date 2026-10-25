package com.labteto.dshmobile.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

/** 阶段 A 问题 A-13 的修复验证：诊断报告的令牌路径脱敏逻辑。 */
class DiagnosticsTest {

    @Test
    fun tokenPathIsRedacted() {
        // 64 位 hex 设备令牌路径段必须替换为占位符
        assertEquals("/<token>", Diagnostics.redactBasePath("/e2e00000e80a7dd6ed2a042edfc48961e91528d6f7bc125a54d41c9d8ee00ed335e1"))
    }

    @Test
    fun shortOrNonTokenPathsPassThrough() {
        assertEquals("", Diagnostics.redactBasePath(""))
        assertEquals("/relay", Diagnostics.redactBasePath("/relay"))
        // 非 hex 字符集/长度不足不误伤（脱敏宁可漏报也不改坏正常前缀——误伤会让用户无法核对地址）
        assertEquals("/abc", Diagnostics.redactBasePath("/abc"))
    }

    @Test
    fun reportTextNeverContainsToken() {
        val token = "e2e00000e80a7dd6ed2a042edfc48961e91528d6f7bc125a54d41c9d8ee00ed335e1"
        val report = Diagnostics.build(
            appVersion = "test",
            androidRelease = "16",
            sdkInt = 36,
            deviceModel = "sdk_gphone",
            hosts = listOf(
                com.labteto.dshmobile.connection.HostConfig(
                    id = "h1", name = "pc", host = "192.168.1.20", port = 3090,
                    basePath = "/$token",
                ),
            ),
            settings = com.labteto.dshmobile.connection.AppSettings(),
            connectionPhase = "DISCONNECTED",
            connectStage = "Idle",
            recentFailure = null,
            dshVersion = null,
        )
        org.junit.Assert.assertTrue("报告不得包含令牌明文", !report.contains(token))
        org.junit.Assert.assertTrue("报告应包含占位符", report.contains("<token>"))
    }
}
