package com.darkkaiser.kotoba.core.model

enum class JlptLevel(val code: String, val label: String) {
    N5("N5", "N5"),
    N4("N4", "N4"),
    N3("N3", "N3"),
    N2("N2", "N2"),
    N1("N1", "N1"),
    NONE("NONE", "미분류");

    companion object {
        fun fromCode(code: String?): JlptLevel =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: NONE

        val graded: List<JlptLevel> = listOf(N5, N4, N3, N2, N1)
    }
}

enum class PartOfSpeech(val code: String, val labelKo: String, val labelJa: String) {
    NOUN("NOUN", "명사", "名詞"),
    VERB("VERB", "동사", "動詞"),
    ADJ_I("ADJ_I", "い형용사", "い形容詞"),
    ADJ_NA("ADJ_NA", "な형용사", "な形容詞"),
    ADV("ADV", "부사", "副詞"),
    PRON("PRON", "대명사", "代名詞"),
    PARTICLE("PARTICLE", "조사", "助詞"),
    CONJ("CONJ", "접속사", "接続詞"),
    INTERJ("INTERJ", "감동사", "感動詞"),
    PREFIX_SUFFIX("PREFIX_SUFFIX", "접사", "接辞"),
    EXPR("EXPR", "표현", "表現"),
    OTHER("OTHER", "기타", "その他");

    companion object {
        fun fromCode(code: String): PartOfSpeech =
            entries.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) } ?: OTHER

        fun parseList(csv: String): List<PartOfSpeech> =
            csv.split(",").mapNotNull { s -> s.trim().takeIf { it.isNotEmpty() }?.let(::fromCode) }
                .ifEmpty { listOf(OTHER) }
    }
}

enum class WordSource(val code: String) {
    MASTER("MASTER"),
    USER("USER");

    companion object {
        fun fromCode(code: String?): WordSource =
            if (code.equals("USER", ignoreCase = true)) USER else MASTER
    }
}

enum class MemorizeTarget(val label: String) {
    EXPRESSION("한자(표기)"),
    READING("히라가나/가타카나")
}

enum class MemorizeOrder(val label: String) {
    RANDOM("무작위순"),
    EXPRESSION("한자순"),
    READING("가나순"),
    MEANING("뜻순")
}

enum class ThemeMode(val label: String) {
    SYSTEM("시스템 설정"),
    LIGHT("라이트 모드"),
    DARK("다크 모드")
}

enum class FontStyle(val label: String) {
    SANS("고딕체 (기본)"),
    SERIF("명조체 (한자 강조)")
}

enum class SrsRating(val label: String, val quality: Int) {
    AGAIN("다시", 1),
    HARD("어려움", 3),
    GOOD("알아요", 4),
    EASY("완벽해요", 5)
}

enum class QuizType(val label: String, val description: String) {
    EXPRESSION_TO_MEANING("한자 → 뜻", "일본어 표기를 보고 한국어 뜻 맞추기"),
    MEANING_TO_EXPRESSION("뜻 → 일본어", "한국어 뜻을 보고 일본어 단어 맞추기"),
    READING_TO_MEANING("가나 → 뜻", "히라가나/가타카나를 보고 뜻 맞추기"),
    LISTENING_TO_MEANING("듣기(TTS) → 뜻", "일본어 발음을 듣고 한국어 뜻 맞추기")
}

enum class WordSort(val label: String) {
    EXPRESSION("한자순"),
    READING("가나순"),
    MEANING("뜻순"),
    RECENT("최근 등록·수정순")
}
