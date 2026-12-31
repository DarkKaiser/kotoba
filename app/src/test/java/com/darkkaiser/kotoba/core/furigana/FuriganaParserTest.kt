package com.darkkaiser.kotoba.core.furigana

import org.junit.Assert.assertEquals
import org.junit.Test

class FuriganaParserTest {

    @Test
    fun parsesStandardRubyAndPlainSegments() {
        val tokens = FuriganaParser.parse("{今日|きょう}はいい{天気|てんき}です。")
        assertEquals(
            listOf(
                FuriganaToken.Ruby("今日", "きょう"),
                FuriganaToken.Plain("はいい"),
                FuriganaToken.Ruby("天気", "てんき"),
                FuriganaToken.Plain("です。")
            ),
            tokens
        )
        assertEquals("今日はいい天気です。", FuriganaParser.toPlainJapanese("{今日|きょう}はいい{天気|てんき}です。"))
    }

    @Test
    fun fallsBackSafelyOnMalformedBraces() {
        val raw = "{壊れた{ネスト|ねすと}テスト}"
        val plain = FuriganaParser.toPlainJapanese(raw)
        assertEquals("{壊れたネストテスト}", plain)
    }
}
