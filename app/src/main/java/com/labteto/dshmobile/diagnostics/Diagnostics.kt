package com.labteto.dshmobile.diagnostics

import com.labteto.dshmobile.connection.AppSettings
import com.labteto.dshmobile.connection.HostConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 诊断报告（需求基线 #56）：导出前应用内预览，**默认脱敏**，不包含任何自动上传路径。
 *
 * 脱敏边界（导出内容中绝不允许出现）：
 * - 设备令牌 / launch token / cookie（主机地址的令牌路径段以 <token> 占位）；
 * - 会话内容、审批内容、文件内容（本报告根本不采集）；
 * - 凭据字段（凭据不进入 HostConfig 的报告字段）。
 */
object Diagnostics {

    private val json = Json { prettyPrint = true }

    private val TOKEN_PATH = Regex("^/[A-Za-z0-9_-]{32,128}$")

    /** 令牌路径段替换为占位符；非令牌路径（未来可能的非凭据前缀）原样保留。 */
    fun redactBasePath(basePath: String): String =
        if (TOKEN_PATH.matches(basePath)) "/<token>" else basePath

    fun build(
        appVersion: String,
        androidRelease: String,
        sdkInt: Int,
        deviceModel: String,
        hosts: List<HostConfig>,
        settings: AppSettings,
        connectionPhase: String,
        connectStage: String,
        recentFailure: String?,
        dshVersion: String?,
    ): String {
        val report: JsonObject = buildJsonObject {
            put("generatedAt", java.time.OffsetDateTime.now().toString())
            put("appVersion", appVersion)
            put("android", buildJsonObject {
                put("release", androidRelease)
                put("sdkInt", sdkInt)
                put("model", deviceModel)
            })
            // 需求基线 #71：DSH 版本展示受 0.1.x 接口限制（host.describe 已不存在，握手仅含 home），
            // 如实标注"接口未提供"，不得编造。
            put("dshVersion", dshVersion ?: "接口未提供（DSH 0.1.x 握手不含版本字段）")
            put("connection", buildJsonObject {
                put("phase", connectionPhase)
                put("stage", connectStage)
                put("recentFailure", recentFailure ?: "无")
            })
            put("settings", buildJsonObject {
                put("connectMode", settings.connectMode)
                put("keepConnectedInBackground", settings.keepConnectedInBackground)
                put("notifyTurnComplete", settings.notifyTurnComplete)
                put("notifyGoal", settings.notifyGoal)
                put("notifyNeedsAction", settings.notifyNeedsAction)
                put("notifySessionStart", settings.notifySessionStart)
                put("notifySessionError", settings.notifySessionError)
                put("updateCheckEnabled", settings.updateCheckEnabled)
            })
            put("hosts", buildJsonArray {
                hosts.forEach { h ->
                    add(buildJsonObject {
                        put("name", h.name)
                        put("host", h.host)
                        put("port", h.port)
                        put("useTls", h.useTls)
                        put("basePath", redactBasePath(h.basePath))
                        put("lastConnectedAt", h.lastConnectedAt)
                    })
                }
            })
            put("脱敏声明", "本报告不含令牌/会话内容/文件内容；主机地址中的设备令牌以 <token> 占位")
        }
        return json.encodeToString(JsonObject.serializer(), report)
    }
}
