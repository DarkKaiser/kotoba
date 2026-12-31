package com.darkkaiser.kotoba.core.furigana

sealed interface FuriganaToken {
    data class Plain(val text: String) : FuriganaToken
    data class Ruby(val base: String, val reading: String) : FuriganaToken
}

/**
 * `{漢字|かんじ}` 형식의 후리가나 마크업을 안전하게 파싱합니다.
 * 잘못된 괄호나 불완전한 구문이 있더라도 예외를 던지지 않고 일반 텍스트로 안전하게 폴백합니다.
 */
object FuriganaParser {

    fun parse(input: String): List<FuriganaToken> {
        if (input.isEmpty()) return emptyList()
        val tokens = mutableListOf<FuriganaToken>()
        val plainBuf = StringBuilder()

        var i = 0
        while (i < input.length) {
            if (input[i] == '{') {
                val closeIdx = input.indexOf('}', startIndex = i + 1)
                if (closeIdx > i + 1) {
                    val inner = input.substring(i + 1, closeIdx)
                    val pipeIdx = inner.indexOf('|')
                    val hasNested = inner.indexOf('{') >= 0
                    if (!hasNested && pipeIdx > 0 && pipeIdx < inner.length - 1 && inner.indexOf('|', pipeIdx + 1) == -1) {
                        if (plainBuf.isNotEmpty()) {
                            tokens += FuriganaToken.Plain(plainBuf.toString())
                            plainBuf.clear()
                        }
                        val base = inner.substring(0, pipeIdx)
                        val reading = inner.substring(pipeIdx + 1)
                        tokens += FuriganaToken.Ruby(base, reading)
                        i = closeIdx + 1
                        continue
                    }
                }
            }
            plainBuf.append(input[i])
            i++
        }

        if (plainBuf.isNotEmpty()) {
            tokens += FuriganaToken.Plain(plainBuf.toString())
        }
        return tokens
    }

    /** TTS 재생이나 검색을 위해 후리가나 마크업을 제거한 순수 일본어 문장 반환 */
    fun toPlainJapanese(input: String): String =
        parse(input).joinToString("") { token ->
            when (token) {
                is FuriganaToken.Plain -> token.text
                is FuriganaToken.Ruby -> token.base
            }
        }
}
