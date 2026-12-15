package com.dandi.nyummy.cutscene.dto

import java.time.DayOfWeek

/**
 * 음식 목록 보내기 응답에 붙는 컷신. 앱은 자기가 뽑지 않고 [cutsceneId]를 재생한다.
 *
 * @property cutsceneId 이번에 재생할 컷신의 숫자 id. 앱이 모르는 id면 재생을 건너뛴다
 */
data class MealCutsceneResponse(val cutsceneId: Long)

/**
 * 묶음과 그 묶음의 컷신. 목록 캐시에 담는 값이다.
 *
 * @property cutscenes 묶음 안 순서([CutsceneResult.displayOrder])대로
 */
data class CutsceneBundleResult(
    val id: String,
    val displayOrder: Int,
    val startHour: Int?,
    val endHour: Int?,
    val pickRate: Int?,
    val isEverydayMixed: Boolean,
    val cutscenes: List<CutsceneResult>,
)

data class CutsceneResult(
    val id: Long,
    val bundleId: String,
    val displayOrder: Int,
    val daysOfWeek: List<DayOfWeek>?,
    val startHour: Int?,
    val endHour: Int?,
)
