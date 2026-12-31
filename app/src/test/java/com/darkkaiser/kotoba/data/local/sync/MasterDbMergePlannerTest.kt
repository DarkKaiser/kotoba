package com.darkkaiser.kotoba.data.local.sync

import com.darkkaiser.kotoba.data.local.entity.WordEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class MasterDbMergePlannerTest {

    @Test
    fun detectsInsertsUpdatesAndDeactivationsWhilePreservingMasterIds() {
        val existing = listOf(
            WordEntity(id = 10L, masterId = "N5_0001", source = "MASTER", expression = "今日", reading = "きょう", meaning = "오늘", jlptLevel = "N5", posCodes = "NOUN"),
            WordEntity(id = 11L, masterId = "N5_0002", source = "MASTER", expression = "明日", reading = "あした", meaning = "내일(구)", jlptLevel = "N5", posCodes = "NOUN"),
            WordEntity(id = 12L, masterId = "N5_0003", source = "MASTER", expression = "削除予定", reading = "さくじょ", meaning = "삭제예정", jlptLevel = "N5", posCodes = "NOUN")
        )

        val incoming = listOf(
            SeedWordRecord("N5_0001", "今日", "きょう", "오늘", "N5", "NOUN", "", 0, 0),
            SeedWordRecord("N5_0002", "明日", "あした", "내일, 명일", "N5", "NOUN", "", 0, 100),
            SeedWordRecord("N5_0004", "昨日", "きのう", "어제", "N5", "NOUN", "", 0, 100)
        )

        val plan = MasterDbMergePlanner.plan(existing, incoming)
        assertEquals(listOf("N5_0004"), plan.toInsert.map { it.masterId })
        assertEquals(listOf(11L), plan.toUpdate.map { it.first.id })
        assertEquals("내일, 명일", plan.toUpdate.first().second.meaning)
        assertEquals(listOf("N5_0003"), plan.toDeactivateMasterIds)
    }
}
