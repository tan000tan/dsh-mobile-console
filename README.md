# DSH Mobile Console

![Android](https://img.shields.io/badge/Platform-Android-green?logo=android)
![Kotlin](https://img.shields.io/badge/Language-Kotlin-purple?logo=kotlin)
![Tests](https://img.shields.io/badge/Unit%20Tests-450%20green-success)
![Version](https://img.shields.io/badge/Version-0.19.0-orange)
![License](https://img.shields.io/badge/License-MIT-blue)

**DSH 手机远程控制台** —— 在手机上远程驾驶运行于电脑的 DeepSeek Harness（DSH）：局域网或公网均可，不必把会话交给一个随机的浏览器标签页。

> 本项目是开源 **DSH Mobile** 应用（MIT）的增强分支：在保留原应用全部能力的基础上，新增了**设备令牌桥接模式**与**扫码配对 Web UI 模式**。

---

## 🔌 两种接入方式

| 模式 | 工作原理 | 适用场景 |
|---|---|---|
| **桥接模式** | 电脑端运行单文件 Node.js 反向代理（[`bridge/`](bridge/)），按设备签发令牌，将 App 的原生协议转发给本机 `dsh web` | 完整原生 UI · 局域网 · 按设备吊销 · 审计日志 |
| **扫码模式（Web UI）** | 扫描 [`dsh-remote-web-ui`](https://www.npmjs.com/package/@linxin666/dsh-remote-web-ui) 插件展示的二维码，在 App 的加固 WebView 内打开官方 Web 界面 | 零配置公网访问（插件自带 Cloudflare 隧道）· 手机流量直连 · 免改防火墙 |

两种模式相互独立、并存共存，互不干扰对方状态。

## 🔒 安全设计

**扫码模式** —— 扫到的 URL 在被证明安全之前都视为攻击者可控：

- 仅允许 `https` 加载 `*.dsh-market.com` / `*.trycloudflare.com` 白名单域名
- 明文 http 的局域网 IP 默认拒绝，需屏幕上显式开关（配对令牌走 URL，风险自担）
- 每次页内导航重新过闸，SSL 错误一律拒绝

**桥接模式**：

- 每设备 64 位 hex 令牌 · cookie 交换握手
- 失败关闭（fail-closed）：无凭据不转发
- 设备吊销跨进程即时生效

原生配对流程（dsh-relay 二维码）与本项目的扫码模式**按设计互不兼容**：在 Web-UI 模式下扫到 relay JSON 载荷会被拒绝而非配对。基础应用信任模型见 [`SECURITY.md`](SECURITY.md)。

## 🏗 构建与测试

要求：JDK 17、Android SDK 35（`local.properties` 或 `ANDROID_HOME`）。

```bash
./gradlew :app:assembleDebug            # Debug 构建
DSH_VERSION_NAME=0.19.0 ./gradlew :app:assembleRelease   # Release（未提供 keystore 时为未签名）

# 单元测试：覆盖 :app / :core / :conformance，共 450 个
./gradlew :app:testDebugUnitTest
```

## 🌉 电脑端桥接

见 [`bridge/README.md`](bridge/README.md) 及独立电脑端桥接仓库 [`tan000tan/dsh-mobile-bridge`](https://github.com/tan000tan/dsh-mobile-bridge)。单文件 Node ≥ 20 服务：

```bash
node bridge.js bridge.config.json
```

本地仅存储 `devices.json`（设备 ID、名称、令牌哈希）与追加式审计日志，均不出本机目录。

## 🙏 Credits 与许可

- 本仓库与上游均以 **MIT** 发布（见 [`LICENSE`](LICENSE)）
- Android 应用基于开源 **DSH Mobile**（`com.labteto.dshmobile`）构建：其架构、线协议实现与测试基建（`core/`、`conformance/`、`mock-harness/`）归上游贡献者所有
- 扫码模式与 [`@linxin666/dsh-remote-web-ui`](https://www.npmjs.com/package/@linxin666/dsh-remote-web-ui) 互操作，但不是它的一部分
- "DeepSeek Harness"/DSH 归其所有者所有；本项目是独立客户端，与其无隶属关系

## 📍 状态

**v0.19.0** —— 扫码配对 Web UI 模式（Phase-2 计划 S1–S6）完成，450 个单元测试全绿，QR 门禁具备逻辑级对抗覆盖。摄像头与 WebView 运行时路径的真机验收进行中，已验证/未验证范围见 Release 说明。

### English

An Android client for the **DeepSeek Harness (DSH)** — a fork of the open-source DSH Mobile app (MIT) extended with a device-token bridge mode and a scan-to-pair Web UI mode. Drive a harness running on your computer from your phone, over LAN or internet. See the sections above; build with `./gradlew :app:assembleDebug`.
