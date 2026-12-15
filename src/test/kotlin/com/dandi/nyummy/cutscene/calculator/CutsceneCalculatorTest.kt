package com.dandi.nyummy.cutscene.calculator

import com.dandi.nyummy.cutscene.enum.Cutscene
import com.dandi.nyummy.cutscene.enum.CutsceneBundle
import io.mockk.every
import io.mockk.mockk
import java.time.DayOfWeek
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CutsceneCalculatorTest {

    private val random = mockk<Random>()

    // 희귀 판정(첫 nextInt(10))·요일 판정(nextInt(5))·후보 고르기(nextInt(후보 수))를 따로 고정한다.
    // 후보 고르기는 넘겨받은 후보 수를 기록해 어느 묶음에서 골랐는지 확인한다.
    private var candidateCount = 0

    private fun pick(
        hour: Int,
        dayOfWeek: DayOfWeek,
        rareRoll: Int = 1,
        dayRoll: Int = 1,
        candidateIndex: Int = 0,
    ): Cutscene {
        // 첫 굴림은 늘 희귀 판정이다. 야식 묶음도 10편이라 인자만으로는 희귀 판정과 구분할 수 없다.
        var callCount = 0
        every { random.nextInt(any<Int>()) } answers {
            val until = firstArg<Int>()
            when {
                callCount++ == 0 -> rareRoll

                until == 5 -> dayRoll

                else -> {
                    candidateCount = until
                    candidateIndex.coerceAtMost(until - 1)
                }
            }
        }
        return pickCutscene(hour, dayOfWeek, random)
    }

    private fun bundleOf(cutscenes: List<Cutscene>): Set<CutsceneBundle> = cutscenes.map { it.bundle }.toSet()

    // pickCutscene

    @Test
    fun `컷신은 59편이고 묶음별 편수는 평소 12 아침 12 점심 8 저녁 8 야식 10 희귀 6 요일 3이다`() {
        assertEquals(59, Cutscene.entries.size)
        val counts = CutsceneBundle.entries.associateWith { Cutscene.getCutscenes(it).size }
        assertEquals(
            mapOf(
                CutsceneBundle.EVERYDAY to 12,
                CutsceneBundle.MORNING to 12,
                CutsceneBundle.LUNCH to 8,
                CutsceneBundle.DINNER to 8,
                CutsceneBundle.LATE_NIGHT to 10,
                CutsceneBundle.RARE to 6,
                CutsceneBundle.WEEKDAY to 3,
            ),
            counts,
        )
    }

    @Test
    fun `희귀 판정이 0이면 시각과 요일에 상관없이 희귀 묶음에서 고른다`() {
        val cutscene = pick(hour = 8, dayOfWeek = DayOfWeek.MONDAY, rareRoll = 0, dayRoll = 0, candidateIndex = 5)

        assertEquals(Cutscene.PUDDING_DETECTIVE, cutscene)
        assertEquals(6, candidateCount)
    }

    @Test
    fun `희귀가 아니면 월요일은 요일 판정이 0일 때 월요일 컷신이다`() {
        assertEquals(Cutscene.MONDAY_BLUES, pick(hour = 23, dayOfWeek = DayOfWeek.MONDAY, dayRoll = 0))
    }

    @Test
    fun `금요일은 하루 종일 요일 판정이 0일 때 금요일 컷신이다`() {
        assertEquals(Cutscene.FRIDAY_PARTY, pick(hour = 3, dayOfWeek = DayOfWeek.FRIDAY, dayRoll = 0))
        assertEquals(Cutscene.FRIDAY_PARTY, pick(hour = 18, dayOfWeek = DayOfWeek.FRIDAY, dayRoll = 0))
    }

    @Test
    fun `주말 브런치는 주말 9시부터 13시 59분까지만 나온다`() {
        assertEquals(Cutscene.WEEKEND_BRUNCH, pick(hour = 9, dayOfWeek = DayOfWeek.SATURDAY, dayRoll = 0))
        assertEquals(Cutscene.WEEKEND_BRUNCH, pick(hour = 13, dayOfWeek = DayOfWeek.SUNDAY, dayRoll = 0))
        assertEquals(CutsceneBundle.MORNING, pick(hour = 8, dayOfWeek = DayOfWeek.SATURDAY, dayRoll = 0).bundle)
        assertEquals(CutsceneBundle.EVERYDAY, pick(hour = 15, dayOfWeek = DayOfWeek.SUNDAY, dayRoll = 0).bundle)
    }

    @Test
    fun `요일 판정이 0이 아니면 요일 컷신이 있는 날에도 시간대 묶음에서 고른다`() {
        assertEquals(CutsceneBundle.LATE_NIGHT, pick(hour = 23, dayOfWeek = DayOfWeek.MONDAY, dayRoll = 4).bundle)
    }

    @Test
    fun `화수목은 요일 컷신이 없어 요일 판정을 하지 않는다`() {
        // 요일 판정 값이 0이어도 요일 컷신이 나오지 않는다.
        listOf(DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY).forEach { day ->
            assertEquals(CutsceneBundle.EVERYDAY, pick(hour = 16, dayOfWeek = day, dayRoll = 0).bundle)
        }
    }

    @Test
    fun `아침 5시부터 10시 59분까지는 아침 묶음 12편에서만 고른다`() {
        listOf(5, 10).forEach { hour ->
            assertEquals(Cutscene.MORNING_WAKE_UP, pick(hour = hour, dayOfWeek = DayOfWeek.TUESDAY))
            assertEquals(12, candidateCount)
        }
    }

    @Test
    fun `야식 21시부터 새벽 4시 59분까지는 야식 묶음 10편에서만 고른다`() {
        listOf(21, 23, 0, 4).forEach { hour ->
            assertEquals(Cutscene.MIDNIGHT_ACCOMPLICE, pick(hour = hour, dayOfWeek = DayOfWeek.TUESDAY))
            assertEquals(10, candidateCount)
        }
    }

    @Test
    fun `점심 11시부터 14시 59분까지는 점심 8편과 평소 12편을 섞어 고른다`() {
        listOf(11, 14).forEach { hour ->
            assertEquals(Cutscene.MENU_ROULETTE, pick(hour = hour, dayOfWeek = DayOfWeek.TUESDAY, candidateIndex = 0))
            assertEquals(20, candidateCount)
            assertEquals(Cutscene.TIYOT, pick(hour = hour, dayOfWeek = DayOfWeek.TUESDAY, candidateIndex = 8))
        }
    }

    @Test
    fun `저녁 17시부터 20시 59분까지는 저녁 8편과 평소 12편을 섞어 고른다`() {
        listOf(17, 20).forEach { hour ->
            assertEquals(Cutscene.WELCOME_HOME, pick(hour = hour, dayOfWeek = DayOfWeek.TUESDAY, candidateIndex = 0))
            assertEquals(20, candidateCount)
            assertEquals(Cutscene.ENDLESS_NOODLE, pick(hour = hour, dayOfWeek = DayOfWeek.TUESDAY, candidateIndex = 19))
        }
    }

    @Test
    fun `15시와 16시는 평소 묶음 12편에서만 고른다`() {
        listOf(15, 16).forEach { hour ->
            assertEquals(Cutscene.TIYOT, pick(hour = hour, dayOfWeek = DayOfWeek.WEDNESDAY))
            assertEquals(12, candidateCount)
        }
    }

    @Test
    fun `실제 난수로 많이 뽑으면 희귀는 대략 10번에 1번 나온다`() {
        val seeded = Random(42)
        val picks = List(20_000) { pickCutscene(16, DayOfWeek.WEDNESDAY, seeded) }
        val rareRatio = picks.count { it.bundle == CutsceneBundle.RARE } / 20_000.0

        assertTrue(rareRatio in 0.09..0.11, "희귀 비율: $rareRatio")
        assertEquals(setOf(CutsceneBundle.EVERYDAY, CutsceneBundle.RARE), bundleOf(picks))
    }
}
