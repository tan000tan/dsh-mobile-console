package com.labteto.dshmobile.ui

import com.labteto.dshmobile.ui.screens.main.RiskAdvisory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 咨询性风险提示的启发式测试。边界声明：这只是发送前的本地提醒，
 * 真正的执行边界是 DSH 端 fail-closed 审批——测试不把启发式当作安全机制验证。
 */
class RiskAdvisoryTest {

    @Test
    fun blankAndBenignTextDoNotTrigger() {
        assertEquals(0, RiskAdvisory.evaluate("").size)
        assertEquals(0, RiskAdvisory.evaluate("   ").size)
        assertEquals(0, RiskAdvisory.evaluate("帮我写一个贪吃蛇游戏").size)
        assertEquals(0, RiskAdvisory.evaluate("修复登录页的空指针崩溃").size)
    }

    @Test
    fun destructiveKeywordsTrigger() {
        val flags = RiskAdvisory.evaluate("把 D 盘的临时目录 rm -rf 删掉")
        assertTrue(flags.any { it.kind == RiskAdvisory.Kind.DESTRUCTIVE })
    }

    @Test
    fun systemConfigTriggers() {
        val flags = RiskAdvisory.evaluate("请修改系统注册表里的代理设置")
        assertTrue(flags.any { it.kind == RiskAdvisory.Kind.SYSTEM_CONFIG })
    }

    @Test
    fun exposureTriggers() {
        val flags = RiskAdvisory.evaluate("把服务绑定 0.0.0.0 并做端口映射到公网")
        assertTrue(flags.any { it.kind == RiskAdvisory.Kind.NETWORK_EXPOSURE })
    }

    @Test
    fun englishCaseInsensitive() {
        val flags = RiskAdvisory.evaluate("run SHUTDOWN -s now")
        assertTrue(flags.any { it.kind == RiskAdvisory.Kind.HIGH_RISK_COMMAND })
    }

    @Test
    fun eachKindReportedOnce() {
        val text = "rm -rf 掉旧目录后 清空 缓存并 删除 数据库"
        val flags = RiskAdvisory.evaluate(text)
        assertEquals(1, flags.count { it.kind == RiskAdvisory.Kind.DESTRUCTIVE })
    }
}
