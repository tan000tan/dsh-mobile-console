package com.labteto.dshmobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 离线快照（需求 6.9/6.10）的存储测试：落盘/读回/损坏容错/上限截断。
 * 快照是只读缓存——此处不验证任何发送行为，因为快照绝不参与发送。
 */
class OfflineSessionSnapshotTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun roundTrip() {
        val file = tmp.newFile("snapshot.json")
        val rows = listOf(
            SnapshotRow("s1", "修复登录页", true, 1761270000000, "D:/work"),
            SnapshotRow("s2", null, false, 1761270001000, null),
        )
        OfflineSessionSnapshot.save(file, rows)
        assertEquals(rows, OfflineSessionSnapshot.load(file))
    }

    @Test
    fun missingFileLoadsEmpty() {
        assertTrue(OfflineSessionSnapshot.load(tmp.newFile("nope.json")).isEmpty())
    }

    @Test
    fun corruptFileLoadsEmpty() {
        val file = tmp.newFile("bad.json")
        file.writeText("{{{不是JSON")
        assertTrue(OfflineSessionSnapshot.load(file).isEmpty())
    }

    @Test
    fun cappedAt200Rows() {
        val file = tmp.newFile("many.json")
        val rows = (1..500).map { SnapshotRow("s$it", null, false, it.toLong(), null) }
        OfflineSessionSnapshot.save(file, rows)
        val loaded = OfflineSessionSnapshot.load(file)
        assertEquals(200, loaded.size)
        // save 用 take(200)：保留传入顺序的前 200 行；调用方（SessionStore）负责先按更新时间排序
        assertEquals("s200", loaded.last().sessionId)
    }
}
