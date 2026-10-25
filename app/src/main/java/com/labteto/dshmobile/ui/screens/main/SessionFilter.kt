package com.labteto.dshmobile.ui.screens.main

import com.labteto.dshmobile.data.SessionRow

/**
 * 会话列表状态筛选（需求基线 #73，阶段 A 问题 A-05）：按状态过滤，不提供全文搜索。
 * 纯函数，便于单元测试；筛选只作用于顶层会话——其子代理随父一起隐藏（视图语义）。
 */
enum class SessionFilter(val key: String) {
    ALL("all"),
    RUNNING("running"),
    PENDING("pending"),
}

/** [rows] 应为已做过"非归档/非空白"过滤的列表（与抽屉的 listable 同一语义）。 */
fun applySessionFilter(rows: List<SessionRow>, filter: SessionFilter): List<SessionRow> = when (filter) {
    SessionFilter.ALL -> rows
    SessionFilter.RUNNING -> rows.filter { it.running }
    // 待审批=该会话挂起任一交互（审批/计划评审/答问），与抽屉 pendingInteraction 标记同源
    SessionFilter.PENDING -> rows.filter { it.pendingInteraction != null }
}
