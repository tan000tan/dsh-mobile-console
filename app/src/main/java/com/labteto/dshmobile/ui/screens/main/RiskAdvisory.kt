package com.labteto.dshmobile.ui.screens.main

/**
 * 咨询性风险提示（本地启发式，需求 6.5 的手机侧补充）。
 *
 * 边界必须明确：这不是安全机制。真正的执行边界是 DSH 端 fail-closed 的 approval 缝——
 * 敏感工具调用由电脑端拦截并向用户请求一次性批准。这里只做一件事：在任务文本命中
 * 高风险关键词时，让手机端在发送前多问一句，避免误触。匹配为纯文本启发式，会漏报也
 * 会误报；未命中不代表安全。
 *
 * 纯函数、无状态，便于单元测试。
 */
object RiskAdvisory {
    enum class Kind {
        /** 删除/覆盖/清空数据。 */
        DESTRUCTIVE,
        /** 修改系统配置、注册表、环境变量。 */
        SYSTEM_CONFIG,
        /** 安装/卸载/升级软件。 */
        INSTALL_UNINSTALL,
        /** 关机、强杀进程等高危命令。 */
        HIGH_RISK_COMMAND,
        /** 向外部发送数据。 */
        DATA_EXFILTRATION,
        /** 暴露网络服务/公网。 */
        NETWORK_EXPOSURE,
        /** 产生费用。 */
        COST,
        /** 不可逆操作。 */
        IRREVERSIBLE,
    }

    data class Flag(val kind: Kind, val matched: String)

    private val patterns: List<Pair<Kind, List<String>>> = listOf(
        Kind.DESTRUCTIVE to listOf("删除", "清除", "清空", "格式化", "rm -rf", "rmdir /s", "del /f", "drop table", "truncate", "覆盖写入"),
        Kind.SYSTEM_CONFIG to listOf("注册表", "reg add", "reg delete", "系统环境变量", "setx ", "组策略", "防火墙", "hosts文件"),
        Kind.INSTALL_UNINSTALL to listOf("卸载", "安装", "npm install", "pip install", "winget install", "apt install", "choco install", "升级系统"),
        Kind.HIGH_RISK_COMMAND to listOf("shutdown", "taskkill /f", "format ", "diskpart", "cipher /w", "重启电脑", "关机"),
        Kind.DATA_EXFILTRATION to listOf("上传到", "发送到", "curl -d", "curl --data", "推送到", "git push", "post to"),
        Kind.NETWORK_EXPOSURE to listOf("0.0.0.0", "端口映射", "公网", "ngrok", "frp", "内网穿透", "暴露端口"),
        Kind.COST to listOf("付费", "购买", "充值", "订阅", "扣费"),
        Kind.IRREVERSIBLE to listOf("不可恢复", "永久删除", "重置系统", "恢复出厂", "不可逆"),
    )

    /** 返回命中的风险标记（每类最多一条，按声明顺序）。空列表 = 未命中任何启发式。 */
    fun evaluate(text: String): List<Flag> {
        if (text.isBlank()) return emptyList()
        val lower = text.lowercase()
        return patterns.mapNotNull { (kind, words) ->
            words.firstOrNull { lower.contains(it) }?.let { Flag(kind, it) }
        }
    }
}
