package com.labteto.dshmobile.ui

import com.labteto.dshmobile.data.SessionRow
import com.labteto.dshmobile.ui.screens.main.SessionFilter
import com.labteto.dshmobile.ui.screens.main.applySessionFilter
import org.junit.Assert.assertEquals
import org.junit.Test

/** 需求基线 #73（阶段 A 问题 A-05）：状态筛选的纯函数测试。 */
class SessionFilterTest {

    private fun row(id: String, running: Boolean = false, pending: String? = null) = SessionRow(
        sessionId = id, title = id, running = running, blank = false,
        parentSessionId = null, origin = null, cwd = null, agentPreset = null,
        updatedAt = 0L, pendingInteraction = pending,
    )

    private val rows = listOf(
        row("idle-1"),
        row("run-1", running = true),
        row("approve-1", pending = "approval"),
        row("run-2", running = true),
    )

    @Test
    fun allKeepsOrder() {
        assertEquals(rows, applySessionFilter(rows, SessionFilter.ALL))
    }

    @Test
    fun runningOnlyKeepsRunning() {
        assertEquals(listOf("run-1", "run-2"), applySessionFilter(rows, SessionFilter.RUNNING).map { it.sessionId })
    }

    @Test
    fun pendingOnlyKeepsInteractiveSessions() {
        assertEquals(listOf("approve-1"), applySessionFilter(rows, SessionFilter.PENDING).map { it.sessionId })
    }

    @Test
    fun emptyInputStaysEmpty() {
        assertEquals(0, applySessionFilter(emptyList(), SessionFilter.RUNNING).size)
    }
}
