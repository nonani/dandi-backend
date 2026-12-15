package com.dandi.nyummy.cutscene.calculator

import com.dandi.nyummy.cutscene.enum.Cutscene
import com.dandi.nyummy.cutscene.enum.CutsceneBundle
import java.time.DayOfWeek
import kotlin.random.Random

/** 희귀 컷신이 나올 확률은 1/[RARE_ODDS]. */
private const val RARE_ODDS = 10

/** 요일 컷신이 있는 날, 희귀 컷신이 아닐 때 그 편이 나올 확률은 1/[DAY_ODDS]. */
private const val DAY_ODDS = 5

private val MORNING_HOURS = 5..10
private val LUNCH_HOURS = 11..14
private val DINNER_HOURS = 17..20
private val BRUNCH_HOURS = 9..13
private val LATE_NIGHT_HOURS = (21..23) + (0..4)

/**
 * 이번 식사에 재생할 컷신을 고른다. Android `pickMealCutscene(hour, dayOfWeek)`와 규칙이 같다.
 *
 * 1. 1/10로 희귀 묶음 중 하나.
 * 2. 오늘 요일 컷신이 있으면 1/5로 그 편.
 * 3. 그 밖에는 시간대 묶음에서 고르게. 점심·저녁은 그 끼니 묶음과 평소 묶음을 섞는다. 아침·야식이 아니고 끼니도 아니면 평소 묶음.
 *
 * random을 부르는 횟수와 순서도 Android와 같게 둔다(희귀 판정 → 요일 판정 → 후보 고르기).
 *
 * @param hour 기기 시간대의 지금 시(0~23)
 * @param dayOfWeek 기기 시간대의 오늘 요일
 */
fun pickCutscene(hour: Int, dayOfWeek: DayOfWeek, random: Random): Cutscene {
    if (random.nextInt(RARE_ODDS) == 0) return Cutscene.getCutscenes(CutsceneBundle.RARE).random(random)
    val dayCutscene = pickDayCutscene(hour, dayOfWeek)
    if (dayCutscene != null && random.nextInt(DAY_ODDS) == 0) return dayCutscene
    val candidates = when (hour) {
        in MORNING_HOURS -> Cutscene.getCutscenes(CutsceneBundle.MORNING)
        in LATE_NIGHT_HOURS -> Cutscene.getCutscenes(CutsceneBundle.LATE_NIGHT)
        in LUNCH_HOURS -> Cutscene.getCutscenes(CutsceneBundle.LUNCH) + Cutscene.getCutscenes(CutsceneBundle.EVERYDAY)
        in DINNER_HOURS -> Cutscene.getCutscenes(CutsceneBundle.DINNER) + Cutscene.getCutscenes(CutsceneBundle.EVERYDAY)
        else -> Cutscene.getCutscenes(CutsceneBundle.EVERYDAY)
    }
    return candidates.random(random)
}

/** 오늘 요일에만 나오는 컷신. 월요일과 금요일은 하루 종일, 주말 브런치는 주말 9시 ~ 13시 59분이다. */
private fun pickDayCutscene(hour: Int, dayOfWeek: DayOfWeek): Cutscene? = when (dayOfWeek) {
    DayOfWeek.MONDAY -> Cutscene.MONDAY_BLUES
    DayOfWeek.FRIDAY -> Cutscene.FRIDAY_PARTY
    DayOfWeek.SATURDAY, DayOfWeek.SUNDAY -> Cutscene.WEEKEND_BRUNCH.takeIf { hour in BRUNCH_HOURS }
    else -> null
}
