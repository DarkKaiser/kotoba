package com.darkkaiser.kotoba.feature.detail

import javax.inject.Inject
import javax.inject.Singleton

/**
 * 암기 화면이나 검색 목록에서 단어 상세 화면으로 진입할 때
 * 이전/다음 단어로 연속 이동할 수 있도록 현재 단어 ID 시퀀스를 보관합니다.
 */
@Singleton
class DetailNavigationHolder @Inject constructor() {
    @Volatile
    private var wordIds: List<Long> = emptyList()

    fun setWordSequence(ids: List<Long>) {
        wordIds = ids
    }

    fun getSequence(): List<Long> = wordIds
}
