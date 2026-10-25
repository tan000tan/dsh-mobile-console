package com.labteto.dshmobile.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** 离线快照中的一行：仅会话元数据，不含消息内容。 */
@Serializable
data class SnapshotRow(
    val sessionId: String,
    val title: String?,
    val running: Boolean,
    val updatedAt: Long,
    val cwd: String?,
)

/**
 * 会话列表的本机离线快照（需求 6.9 / 6.10）。
 *
 * 每次成功刷新会话列表时落盘到应用私有目录；断线时最近一次快照仍可查看、草稿仍可编辑。
 * 边界：这是只读缓存——删除本文件不触碰电脑端任何数据；快照不参与任何发送流程，
 * 重连后也绝不据此自动发送（发送永远需要用户显式操作与在线连接）。
 */
object OfflineSessionSnapshot {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SnapshotRow.serializer())

    /** 最多保留 200 行：快照只是"历史索引"，完整历史以电脑端为准。 */
    private const val MAX_ROWS = 200

    /** 尽力而为：先写临时文件再改名，失败静默（缓存写失败不影响在线功能）。 */
    /** 默认上限 200；阶段 A 问题 A-07 起可由设置传入（钳制在调用方完成）。 */
    fun save(file: File, rows: List<SnapshotRow>, limit: Int = MAX_ROWS) {
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(serializer, rows.take(limit.coerceIn(1, MAX_ROWS * 5))))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (_: Exception) {
            // 快照是尽力而为的缓存
        }
    }

    /** 读取快照；文件缺失或损坏时返回空列表（损坏的缓存不作展示）。 */
    fun load(file: File): List<SnapshotRow> = try {
        if (file.exists()) json.decodeFromString(serializer, file.readText()) else emptyList()
    } catch (_: Exception) {
        emptyList()
    }
}
