package com.labteto.dshmobile.connection

import com.labteto.dshmobile.core.wire.ConnectionLoop
import com.labteto.dshmobile.core.wire.DshApiClient
import com.labteto.dshmobile.core.wire.HostGeneration
import com.labteto.dshmobile.core.wire.LoopConfig
import com.labteto.dshmobile.core.wire.LoopSinks
import com.labteto.dshmobile.core.wire.OkHttpRpcTransport
import com.labteto.dshmobile.core.wire.RemoteStreamMux
import com.labteto.dshmobile.core.wire.RpcResult
import com.labteto.dshmobile.core.wire.WsChannel
import com.labteto.dshmobile.core.wire.dto.APPROVAL_REQUEST_EVENT
import com.labteto.dshmobile.core.wire.dto.ApprovalOutcome
import com.labteto.dshmobile.core.wire.dto.REMOTE_STREAM_MUX_PATH
import com.labteto.dshmobile.core.wire.dto.RemoteEventFrame
import com.labteto.dshmobile.core.wire.dto.RemoteEventOutcome
import com.labteto.dshmobile.mockharness.MockHarness
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 审批机制专项审计测试（阶段二第二阶段）。
 *
 * 审计对象：手机端对 DSH 原生审批请求（approval/request waterfall）的应答是否把
 * **正确的值、正确的关联字段**送到主机——批准必须以 `allowed-once`、拒绝必须以
 * `rejected` 落到 `$events/result`，且绑定当下连接代的 clientId 与请求自身的 eventId。
 * mock 端新增的 [MockHarness.eventAnswers] 记录的是"主机实际收到的线上对象"，
 * 断言因此针对线路内容而非仅仅调用成功。
 *
 * 边界（如实声明）：这些测试证明的是"手机端按协议应答、代际过期被拒、
 * 未知事件不得干扰已决请求"。审批对工具执行的**最终约束**发生在 DSH 进程内
 * 的 approval 缝（fail-closed），mock 不具备工具执行语义，该层由官方源码与文档佐证，
 * 真机验证列为需授权项。
 */
class ApprovalAuditTest {

    private lateinit var harness: MockHarness
    private var port: Int = -1
    private val http = OkHttpClient()

    private val baseUrl get() = "http://127.0.0.1:$port"

    @Before
    fun setUp() = runBlocking {
        harness = MockHarness(port = 0)
        port = harness.start()
    }

    @After
    fun tearDown() = runBlocking { harness.stop() }

    private fun mux() = RemoteStreamMux { sink -> WsChannel("$baseUrl$REMOTE_STREAM_MUX_PATH", http, sink) }

    private fun client() = DshApiClient(OkHttpRpcTransport(baseUrl, http, 5_000, 5_000))

    private class Recorder : LoopSinks {
        val connected = CopyOnWriteArrayList<HostGeneration>()
        val frames = CopyOnWriteArrayList<RemoteEventFrame>()
        override fun onEventFrame(frame: RemoteEventFrame) = Unit
        override fun onConnected(generation: HostGeneration) {
            connected.add(generation)
        }
        override fun onStateChange(state: com.labteto.dshmobile.core.wire.ConnectionState) = Unit
        override fun onHandshakeStep(step: com.labteto.dshmobile.core.wire.HandshakeStep) = Unit
        override fun onGenerationFailed(attempt: Int, failure: com.labteto.dshmobile.core.wire.GenerationFailure) = Unit
    }

    private suspend fun connectedGeneration(recorder: Recorder): HostGeneration {
        val loop = ConnectionLoop({ mux() }, recorder, LoopConfig(delay = { }))
        loop.start()
        try {
            while (recorder.connected.isEmpty()) kotlinx.coroutines.delay(50)
        } finally {
            loop.stop()
        }
        return recorder.connected.first()
    }

    private suspend fun pushApproval(eventId: String) {
        harness.pushEvent(
            buildJsonObject {
                put("type", "waterfall")
                put("event", APPROVAL_REQUEST_EVENT)
                put("eventId", eventId)
                put("agentId", "s1")
                putJsonObject("request") {
                    put("toolName", "bash")
                    put("reason", "audit")
                }
            },
        )
    }

    @Test
    fun `批准以 allowed-once 且携带正确关联字段到达主机`() = runBlocking {
        val generation = connectedGeneration(Recorder())
        pushApproval("evt-audit-approve")
        val answered = client().answerEvent(
            clientId = generation.clientId,
            eventId = "evt-audit-approve",
            outcome = RemoteEventOutcome.Result(value = JsonPrimitive(ApprovalOutcome.ALLOWED_ONCE)),
        )
        assertTrue("应答应被主机接受: $answered", answered is RpcResult.Ok)
        val received = harness.eventAnswers.last()
        assertEquals(generation.clientId, received["clientId"]!!.jsonPrimitive.content)
        assertEquals("evt-audit-approve", received["eventId"]!!.jsonPrimitive.content)
        val outcome = received["outcome"]!!.jsonObject
        assertEquals("result", outcome["kind"]!!.jsonPrimitive.content)
        assertEquals("allowed-once", outcome["value"]!!.jsonPrimitive.content)
    }

    @Test
    fun `拒绝以 rejected 到达主机且不携带允许值`() = runBlocking {
        val generation = connectedGeneration(Recorder())
        pushApproval("evt-audit-reject")
        val answered = client().answerEvent(
            clientId = generation.clientId,
            eventId = "evt-audit-reject",
            outcome = RemoteEventOutcome.Result(value = JsonPrimitive(ApprovalOutcome.REJECTED)),
        )
        assertTrue("拒绝应答应被主机接受: $answered", answered is RpcResult.Ok)
        val received = harness.eventAnswers.last()
        val outcome = received["outcome"]!!.jsonObject
        assertEquals("rejected", outcome["value"]!!.jsonPrimitive.content)
        // 拒绝与批准是同一信封的两个值：主机按 eventId 关联到同一个待审批操作
        assertEquals("evt-audit-reject", received["eventId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `对未决事件id的应答不得影响已记录的其他应答`() = runBlocking {
        val generation = connectedGeneration(Recorder())
        pushApproval("evt-real")
        client().answerEvent(
            clientId = generation.clientId,
            eventId = "evt-real",
            outcome = RemoteEventOutcome.Result(value = JsonPrimitive(ApprovalOutcome.ALLOWED_ONCE)),
        )
        // 一条对主机从未发出的 eventId 的应答：网关按 eventId 关联，落不到任何待审批操作上
        val stray = client().answerEvent(
            clientId = generation.clientId,
            eventId = "evt-never-existed",
            outcome = RemoteEventOutcome.Result(value = JsonPrimitive(ApprovalOutcome.ALLOWED_ONCE)),
        )
        assertTrue(stray is RpcResult.Ok)
        // 主机侧记录：evt-real 的应答在前且值正确，"幽灵"应答独立成条、不覆盖前者
        assertEquals(2, harness.eventAnswers.size)
        assertEquals("evt-real", harness.eventAnswers[0]["eventId"]!!.jsonPrimitive.content)
        assertEquals("allowed-once", harness.eventAnswers[0]["outcome"]!!.jsonObject["value"]!!.jsonPrimitive.content)
        assertEquals("evt-never-existed", harness.eventAnswers[1]["eventId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `代际不匹配的应答被网关拒绝（stale-generation）`() = runBlocking {
        pushApproval("evt-gen")
        val answered = client().answerEvent(
            clientId = "not-the-mock-client-id",
            eventId = "evt-gen",
            outcome = RemoteEventOutcome.Result(value = JsonPrimitive(ApprovalOutcome.ALLOWED_ONCE)),
        )
        assertTrue("过期代际的应答必须被拒绝: $answered", answered is RpcResult.Err)
        assertTrue("被拒应答不得进入主机记录", harness.eventAnswers.isEmpty())
    }
}
