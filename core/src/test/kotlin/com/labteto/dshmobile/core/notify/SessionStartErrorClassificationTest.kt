package com.labteto.dshmobile.core.notify

import com.labteto.dshmobile.core.session.SessionEventEnvelope
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本次适配新增的通知分类测试：任务开始（turn/start，每次运行只发一次）与会话错误
 * （api-session/error 位置参数，尽力解析消息）。数据全部取自 DSH 真实事件形状，
 * 不得为"让通知出现"而编造事件类型。
 */
class SessionStartErrorClassificationTest {

    private val classifier = CompletionClassifier()

    private fun event(type: String, seq: Long, data: kotlinx.serialization.json.JsonElement): SessionEventEnvelope =
        SessionEventEnvelope(type, seq, seq, data)

    @Test
    fun turnStartFiresOncePerRun() {
        val first = classifier.classifyEvent("s1", event("turn/start", 1, buildJsonObject {}))
        assertTrue("第一次 turn/start 应产生 SessionStarted", first is CompletionEvent.SessionStarted)
        assertEquals("started:s1:1", first!!.dedupKey)

        // 同一次运行内的后续 turn：不再重复通知
        assertNull(classifier.classifyEvent("s1", event("turn/start", 2, buildJsonObject {})))

        // 会话转 idle 后（模拟 api-session/status running:false），下一次运行应再次通知
        classifier.classifyNotification("api-session/status", listOf(JsonPrimitive("s1"), JsonPrimitive("false")))
        val third = classifier.classifyEvent("s1", event("turn/start", 3, buildJsonObject {}))
        assertTrue("idle 后新一轮运行的 turn/start 应再次通知", third is CompletionEvent.SessionStarted)
    }

    @Test
    fun sessionErrorParsesStringMessage() {
        val result = classifier.classifySessionError(listOf(JsonPrimitive("s1"), JsonPrimitive("boom")))
        assertTrue(result is CompletionEvent.SessionError)
        assertEquals("boom", (result as CompletionEvent.SessionError).message)
        assertEquals("error:s1:1", result.dedupKey)
        // 第二次错误：计数器推进，去重键不同
        val second = classifier.classifySessionError(listOf(JsonPrimitive("s1"), JsonPrimitive("boom")))
        assertEquals("error:s1:2", second!!.dedupKey)
    }

    @Test
    fun sessionErrorParsesObjectMessage() {
        val result = classifier.classifySessionError(
            listOf(JsonPrimitive("s1"), buildJsonObject { put("message", "wrapped") }),
        )
        assertEquals("wrapped", (result as CompletionEvent.SessionError).message)
    }

    @Test
    fun sessionErrorWithoutSessionIdIsIgnored() {
        assertNull(classifier.classifySessionError(emptyList()))
    }

    @Test
    fun statusRunningDoesNotSuppressTurnStartNotification() {
        // api-session/status(running:true) 先到，turn/start 随后：同一次运行仍要通知一次
        classifier.classifyNotification("api-session/status", listOf(JsonPrimitive("s2"), JsonPrimitive("true")))
        val result = classifier.classifyEvent("s2", event("turn/start", 1, buildJsonObject {}))
        assertTrue("status(running:true) 不得吞掉同轮的 SessionStarted", result is CompletionEvent.SessionStarted)
    }
}
