package com.dandi.nyummy.cutscene.service

import com.dandi.nyummy.cutscene.dto.CutsceneBundleResult
import com.dandi.nyummy.cutscene.dto.CutsceneResult
import com.dandi.nyummy.cutscene.entity.UserCutscene
import com.dandi.nyummy.cutscene.repository.UserCutsceneRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val USER_ID = 1L
private const val MEAL_ID = 10L

/** 서울 시각으로 뽑는지와 무엇을 저장하는지 확인한다. 진행 수는 [CutsceneCollectionIntegrationTest]가 실제 DB로 확인한다. */
class CutsceneServiceTest {
    private val cutsceneBundleService = mockk<CutsceneBundleService> {
        every { getCutsceneBundles() } returns listOf(
            createBundle("EVERYDAY", createCutscene(1)),
            createBundle("MORNING", createCutscene(13), startHour = 5, endHour = 11),
            createBundle(
                "WEEKDAY",
                createCutscene(57, listOf(DayOfWeek.MONDAY)),
                createCutscene(58, listOf(DayOfWeek.FRIDAY)),
                createCutscene(59, listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), startHour = 9, endHour = 14),
                pickRate = 20,
            ),
        )
    }

    private val saved = mutableListOf<UserCutscene>()
    private val userCutsceneRepository = mockk<UserCutsceneRepository> {
        every { findAllByUserId(USER_ID) } returns emptyList()
        every { findByUserIdAndCutsceneId(USER_ID, any()) } returns null
        every { save(capture(saved)) } answers { firstArg() }
    }

    private fun assertSaved(cutsceneId: Long, firstMetAt: String, firstMealId: Long?) {
        val userCutscene = saved.single()
        assertEquals(USER_ID to cutsceneId, userCutscene.userId to userCutscene.cutsceneId)
        assertEquals(Instant.parse(firstMetAt) to firstMealId, userCutscene.firstMetAt to userCutscene.firstMealId)
    }

    private fun createBundle(
        id: String,
        vararg cutscenes: CutsceneResult,
        startHour: Int? = null,
        endHour: Int? = null,
        pickRate: Int? = null,
    ) = CutsceneBundleResult(
        id, 1, startHour, endHour, pickRate, false, 300, "", emptyMap(),
        cutscenes.map {
            it.copy(bundleId = id)
        },
    )

    private fun createCutscene(
        id: Long,
        daysOfWeek: List<DayOfWeek>? = null,
        startHour: Int? = null,
        endHour: Int? = null,
    ) = CutsceneResult(id, "", 1, "", emptyMap(), daysOfWeek, startHour, endHour)

    /** 확률은 [roll]로 굴리고 후보는 첫 편을 고른다. */
    private fun createService(now: String, roll: Int = 99) = CutsceneService(
        cutsceneBundleService,
        userCutsceneRepository,
        Clock.fixed(Instant.parse(now), ZoneOffset.UTC),
        object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(until: Int): Int = if (until == 100) roll else 0
        },
    )

    /** 받은 시각은 늘 서울 수요일 16:00이다. 뽑는 규칙은 [recordedAt]만 따라야 한다. */
    private fun pick(recordedAt: String, roll: Int = 99) = createService("2026-12-16T07:00:00.789Z", roll)
        .createMealCutscene(USER_ID, MEAL_ID, Instant.parse(recordedAt))

    @Test
    fun `받은 시각이 아니라 기록한 시각의 서울 요일과 시로 뽑는다`() {
        // UTC 일요일 15:30 = 서울 월요일 00:30
        assertEquals(57L, pick("2026-12-27T15:30:00Z", 19).cutsceneId)
        // UTC 목요일 20:00 = 서울 금요일 05:00
        assertEquals(13L, pick("2026-12-24T20:00:00Z", 20).cutsceneId)
        // UTC 토요일 00:00 = 서울 토요일 09:00
        assertEquals(59L, pick("2026-12-26T00:00:00Z", 19).cutsceneId)
    }

    @Test
    fun `시간대 경계는 04시까지 야식이고 05시부터 아침이다`() {
        every { cutsceneBundleService.getCutsceneBundles() } returns listOf(
            createBundle("EVERYDAY", createCutscene(1)),
            createBundle("MORNING", createCutscene(13), startHour = 5, endHour = 11),
            createBundle("LATE_NIGHT", createCutscene(41), startHour = 21, endHour = 5),
        )

        val cutsceneIds = listOf("2026-12-15T19:59:59Z", "2026-12-15T20:00:00Z", "2026-12-15T12:00:00Z")
            .map { pick(it).cutsceneId }

        assertEquals(listOf(41L, 13L, 41L), cutsceneIds)
    }

    @Test
    fun `뽑은 컷신을 받은 시각의 초 단위 UTC와 식사 id로 저장한다`() {
        val response = pick("2026-12-15T22:30:00.123Z")

        assertSaved(13L, "2026-12-16T07:00:00Z", MEAL_ID)
        assertEquals(listOf(true, true), listOf(response.isFirst, response.isBundleCompleted))
        assertEquals(1 to 5, response.collectedCount to response.totalCount)
    }

    @Test
    fun `이미 만난 컷신을 뽑으면 다시 저장하지 않고 처음이 아니라고 알린다`() {
        every { userCutsceneRepository.findAllByUserId(USER_ID) } returns
            listOf(1L, 13L).map { UserCutscene(USER_ID, it, Instant.EPOCH, null) }

        val response = pick("2026-12-15T22:30:00Z")

        assertEquals(emptyList(), saved)
        assertEquals(listOf(false, false), listOf(response.isFirst, response.isBundleCompleted))
        assertEquals(2 to 1, response.collectedCount to response.bundleCollectedCount)
    }

    @Test
    fun `목록 데이터가 틀려 뽑지 못하면 예외를 던지고 저장하지 않는다`() {
        every { cutsceneBundleService.getCutsceneBundles() } returns emptyList()

        assertFailsWith<IllegalStateException> { pick("2026-12-15T22:30:00Z") }

        assertEquals(emptyList(), saved)
    }

    @Test
    fun `튜토리얼은 뽑지 않고 1번 컷신을 식사 없이 초 단위 시각으로 저장한다`() {
        createService("2026-12-15T22:30:00.789Z").createTutorialUserCutscene(USER_ID)

        assertSaved(1L, "2026-12-15T22:30:00Z", null)
        verify(exactly = 0) { cutsceneBundleService.getCutsceneBundles() }
    }

    @Test
    fun `이미 1번을 만났으면 튜토리얼에서 다시 저장하지 않는다`() {
        every { userCutsceneRepository.findByUserIdAndCutsceneId(USER_ID, 1L) } returns
            UserCutscene(USER_ID, 1L, Instant.EPOCH, MEAL_ID)

        createService("2026-12-15T22:30:00Z").createTutorialUserCutscene(USER_ID)

        assertEquals(emptyList(), saved)
    }
}
