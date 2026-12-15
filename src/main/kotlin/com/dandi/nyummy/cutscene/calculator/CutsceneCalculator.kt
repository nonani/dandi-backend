package com.dandi.nyummy.cutscene.calculator

import com.dandi.nyummy.cutscene.dto.CutsceneBundleResult
import com.dandi.nyummy.cutscene.dto.CutsceneResult
import java.time.DayOfWeek
import kotlin.random.Random

private const val PERCENT = 100

/**
 * 이번 식사에 재생할 컷신을 고른다. 지금까지 Android `pickMealCutscene`이 하던 규칙을 묶음 테이블의 조건으로 옮긴 것이다.
 *
 * 1. 확률 묶음(`pickRate`가 있는 묶음, 희귀·요일)을 묶음 순서대로 본다. 지금 시각·요일에 나올 수 있는 편이 있을 때만
 *    `pickRate`%로 그중 하나를 고른다. 나올 편이 없으면 확률을 굴리지 않는다(요일 묶음은 대부분의 시각에 후보가 없다).
 * 2. 지금 시각이 든 시간대 묶음이 있으면 그 묶음에서 고른다. `isEverydayMixed`면 기본 묶음과 섞는다.
 * 3. 그 밖에는 기본 묶음(시각도 확률도 없는 묶음)에서 고른다.
 *
 * 어느 단계든 편마다 붙은 요일·시각 조건에 맞는 편만 후보로 둔다.
 *
 * @param bundles 묶음 순서대로의 전체 목록
 * @param hour Asia/Seoul의 지금 시(0~23)
 * @param dayOfWeek Asia/Seoul의 오늘 요일
 * @throws IllegalStateException 기본 묶음이 하나가 아니거나 고를 컷신이 없는 경우(목록 데이터 오류)
 */
fun pickCutscene(bundles: List<CutsceneBundleResult>, hour: Int, dayOfWeek: DayOfWeek, random: Random): CutsceneResult {
    bundles.filter { it.pickRate != null && it.isAvailable(hour) }.forEach { bundle ->
        val candidates = bundle.cutscenes.filter { it.isAvailable(hour, dayOfWeek) }
        if (candidates.isNotEmpty() && random.nextInt(PERCENT) < bundle.pickRate!!) {
            return candidates.random(random)
        }
    }

    val everydayBundle = bundles.singleOrNull { it.pickRate == null && it.startHour == null && it.endHour == null }
        ?: error("기본 컷신 묶음이 하나여야 합니다: ${bundles.map { it.id }}")
    val timeBundle = bundles.firstOrNull {
        it.pickRate == null && it.startHour != null && it.endHour != null && it.isAvailable(hour)
    }
    val candidates = when {
        timeBundle == null -> everydayBundle.cutscenes
        timeBundle.isEverydayMixed -> timeBundle.cutscenes + everydayBundle.cutscenes
        else -> timeBundle.cutscenes
    }.filter { it.isAvailable(hour, dayOfWeek) }
    check(candidates.isNotEmpty()) { "고를 컷신이 없습니다: hour=$hour bundle=${timeBundle?.id ?: everydayBundle.id}" }
    return candidates.random(random)
}

private fun CutsceneBundleResult.isAvailable(hour: Int): Boolean = isHourInRange(hour, startHour, endHour)

private fun CutsceneResult.isAvailable(hour: Int, dayOfWeek: DayOfWeek): Boolean =
    (daysOfWeek == null || dayOfWeek in daysOfWeek) && isHourInRange(hour, startHour, endHour)

/** [startHour, endHour) 반개구간. endHour가 startHour보다 작으면 자정을 넘는다. 둘 다 null이면 늘 참이다. */
private fun isHourInRange(hour: Int, startHour: Int?, endHour: Int?): Boolean {
    if (startHour == null || endHour == null) return true
    return if (startHour <= endHour) hour in startHour until endHour else hour >= startHour || hour < endHour
}
