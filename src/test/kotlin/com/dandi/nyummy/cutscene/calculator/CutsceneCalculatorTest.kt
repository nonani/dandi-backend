package com.dandi.nyummy.cutscene.calculator

import com.dandi.nyummy.cutscene.dto.CutsceneBundleResult
import com.dandi.nyummy.cutscene.dto.CutsceneResult
import java.time.DayOfWeek
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CutsceneCalculatorTest {
    // V0.64와 같은 묶음·편 수와 조건
    private val bundles = listOf(
        bundle("EVERYDAY", 1, null, null, null, false, 1..12),
        bundle("MORNING", 2, 5, 11, null, false, 13..24),
        bundle("LUNCH", 3, 11, 15, null, true, 25..32),
        bundle("DINNER", 4, 17, 21, null, true, 33..40),
        bundle("LATE_NIGHT", 5, 21, 5, null, false, 41..50),
        bundle("RARE", 6, null, null, 10, false, 51..56),
        CutsceneBundleResult(
            "WEEKDAY",
            7,
            null,
            null,
            20,
            false,
            300,
            "",
            emptyMap(),
            listOf(
                CutsceneResult(57, "WEEKDAY", 1, "", emptyMap(), listOf(DayOfWeek.MONDAY), null, null),
                CutsceneResult(58, "WEEKDAY", 2, "", emptyMap(), listOf(DayOfWeek.FRIDAY), null, null),
                CutsceneResult(59, "WEEKDAY", 3, "", emptyMap(), listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), 9, 14),
            ),
        ),
    )

    private fun bundle(id: String, order: Int, start: Int?, end: Int?, rate: Int?, mixed: Boolean, ids: IntRange) =
        CutsceneBundleResult(
            id,
            order,
            start,
            end,
            rate,
            mixed,
            300,
            "",
            emptyMap(),
            ids.mapIndexed { i, cutsceneId ->
                CutsceneResult(cutsceneId.toLong(), id, i + 1, "", emptyMap(), null, null, null)
            },
        )

    /** 확률을 굴리면 [rolls]를 차례로 주고, 후보를 고를 때는 [pickIndex]를 준다. */
    private class FixedRandom(private val rolls: List<Int>, private val pickIndex: Int = 0) : Random() {
        private var i = 0
        override fun nextBits(bitCount: Int): Int = error("쓰지 않음")
        override fun nextInt(until: Int): Int = if (until == 100) rolls[i++] else pickIndex.coerceAtMost(until - 1)
        val rollCount get() = i
    }

    private fun pickIds(hour: Int, day: DayOfWeek, seed: Int = 0, times: Int = 3000): Set<Long> {
        val random = Random(seed)
        return (1..times).map { pickCutscene(bundles, hour, day, random).id }.toSet()
    }

    @Test
    fun `희귀 확률에 걸리면 시각과 상관없이 희귀 편이 나온다`() {
        val random = FixedRandom(rolls = listOf(9), pickIndex = 5)
        assertEquals(56L, pickCutscene(bundles, 3, DayOfWeek.WEDNESDAY, random).id)
    }

    @Test
    fun `요일 편이 없는 날은 요일 확률을 굴리지 않는다`() {
        val random = FixedRandom(rolls = listOf(50))
        pickCutscene(bundles, 16, DayOfWeek.WEDNESDAY, random)
        assertEquals(1, random.rollCount)
    }

    @Test
    fun `월요일에 요일 확률에 걸리면 월요일 편이 나온다`() {
        val random = FixedRandom(rolls = listOf(50, 19))
        assertEquals(57L, pickCutscene(bundles, 16, DayOfWeek.MONDAY, random).id)
    }

    @Test
    fun `주말 브런치는 9시부터 13시까지만 나온다`() {
        assertEquals(59L, pickCutscene(bundles, 9, DayOfWeek.SUNDAY, FixedRandom(listOf(50, 0))).id)
        assertEquals(59L, pickCutscene(bundles, 13, DayOfWeek.SATURDAY, FixedRandom(listOf(50, 0))).id)
        val at14 = FixedRandom(listOf(50))
        pickCutscene(bundles, 14, DayOfWeek.SATURDAY, at14)
        assertEquals(1, at14.rollCount)
        val at8 = FixedRandom(listOf(50))
        pickCutscene(bundles, 8, DayOfWeek.SUNDAY, at8)
        assertEquals(1, at8.rollCount)
    }

    @Test
    fun `시간대 경계마다 Android와 같은 묶음에서 고른다`() {
        val everyday = (1L..12L).toSet()
        val noRare = { hour: Int ->
            (1..200).map {
                pickCutscene(
                    bundles,
                    hour,
                    DayOfWeek.WEDNESDAY,
                    FixedRandom(
                        listOf(99),
                        it % 20,
                    ),
                ).id
            }.toSet()
        }
        assertEquals((13L..24L).toSet(), noRare(5) + noRare(10))
        assertEquals((25L..32L).toSet() + everyday, noRare(11) + noRare(14))
        assertEquals(everyday, noRare(15) + noRare(16))
        assertEquals((33L..40L).toSet() + everyday, noRare(17) + noRare(20))
        assertEquals((41L..50L).toSet(), noRare(21) + noRare(0) + noRare(4))
    }

    @Test
    fun `어느 시각에도 희귀 편과 그 시각 묶음 편만 나온다`() {
        val rare = (51L..56L).toSet()
        val everyday = (1L..12L).toSet()
        (0..23).forEach { hour ->
            val expected = when (hour) {
                in 5..10 -> (13L..24L).toSet()
                in 11..14 -> (25L..32L).toSet() + everyday
                in 17..20 -> (33L..40L).toSet() + everyday
                in 15..16 -> everyday
                else -> (41L..50L).toSet()
            }
            assertEquals(expected + rare, pickIds(hour, DayOfWeek.WEDNESDAY), "hour=$hour")
        }
    }

    @Test
    fun `희귀는 약 10퍼센트 나온다`() {
        val random = Random(7)
        val rareCount = (1..20000).count { pickCutscene(bundles, 16, DayOfWeek.WEDNESDAY, random).id in 51L..56L }
        assertTrue(rareCount in 1800..2200, "rare=$rareCount")
    }

    @Test
    fun `기본 묶음이 없으면 데이터 오류로 실패한다`() {
        assertFailsWith<IllegalStateException> {
            pickCutscene(bundles.filter { it.id != "EVERYDAY" }, 16, DayOfWeek.WEDNESDAY, FixedRandom(listOf(99, 99)))
        }
    }

    @Test
    fun `시각이 한쪽만 있는 묶음은 기본 묶음이나 시간대 묶음으로 보지 않는다`() {
        val broken = bundles.map { if (it.id == "EVERYDAY") it.copy(endHour = 5) else it }
        assertFailsWith<IllegalStateException> {
            pickCutscene(broken, 16, DayOfWeek.WEDNESDAY, FixedRandom(listOf(99, 99)))
        }
    }

    /** 확률 굴림을 [rolls]로 고정하고 나올 수 있는 편을 모두 모은다. 굴림 횟수가 [rolls]와 다르면 실패한다. */
    private fun assertCandidates(day: DayOfWeek, hour: Int, rolls: List<Int>, expected: Iterable<Long>) {
        val candidates = (0 until 30).map { index ->
            val random = FixedRandom(rolls, index)
            val id = pickCutscene(bundles, hour, day, random).id
            assertEquals(rolls.size, random.rollCount, "$day $hour 시 $rolls 굴림 횟수")
            id
        }.toSet()
        assertEquals(expected.toSet(), candidates, "$day $hour 시 $rolls")
    }

    @Test
    fun `요일과 시각, 확률마다 정한 후보에서만 고른다`() {
        val everyday = 1L..12L
        val morning = 13L..24L
        val lunch = everyday + (25L..32L)
        val dinner = everyday + (33L..40L)
        val lateNight = 41L..50L

        assertCandidates(DayOfWeek.TUESDAY, 12, listOf(9), 51L..56L)
        assertCandidates(DayOfWeek.TUESDAY, 12, listOf(10), lunch)
        assertCandidates(DayOfWeek.MONDAY, 12, listOf(10, 19), listOf(57L))
        assertCandidates(DayOfWeek.MONDAY, 12, listOf(10, 20), lunch)
        assertCandidates(DayOfWeek.FRIDAY, 0, listOf(10, 19), listOf(58L))
        assertCandidates(DayOfWeek.SATURDAY, 0, listOf(10), lateNight)
        assertCandidates(DayOfWeek.SATURDAY, 8, listOf(10), morning)
        assertCandidates(DayOfWeek.SATURDAY, 9, listOf(10, 19), listOf(59L))
        assertCandidates(DayOfWeek.SUNDAY, 13, listOf(10, 19), listOf(59L))
        assertCandidates(DayOfWeek.SUNDAY, 14, listOf(10), lunch)
        mapOf(
            4 to lateNight,
            5 to morning,
            10 to morning,
            11 to lunch,
            14 to lunch,
            15 to everyday,
            16 to everyday,
            17 to dinner,
            20 to dinner,
            21 to lateNight,
            0 to lateNight,
        ).forEach { (hour, expected) -> assertCandidates(DayOfWeek.TUESDAY, hour, listOf(10), expected) }
    }

    @Test
    fun `기본 묶음이 둘이거나 고를 편이 없으면 데이터 오류로 실패한다`() {
        val everyday = bundles.first()
        val brokenBundles = listOf(
            bundles + everyday.copy(id = "EVERYDAY_2"),
            listOf(everyday.copy(cutscenes = emptyList())),
        )

        brokenBundles.forEach {
            assertFailsWith<IllegalStateException> {
                pickCutscene(it, 16, DayOfWeek.TUESDAY, FixedRandom(listOf(99, 99)))
            }
        }
    }
}
