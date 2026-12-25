package com.dandi.nyummy.cutscene.service

import com.dandi.nyummy.coin.entity.Coin
import com.dandi.nyummy.coin.enum.CoinHistoryCategory
import com.dandi.nyummy.coin.service.CoinService
import com.dandi.nyummy.cutscene.dto.CutsceneBundleResult
import com.dandi.nyummy.cutscene.dto.CutsceneResult
import com.dandi.nyummy.cutscene.entity.CutsceneBundleReward
import com.dandi.nyummy.cutscene.entity.UserCutscene
import com.dandi.nyummy.cutscene.enum.CutsceneBundleRewardStatus
import com.dandi.nyummy.cutscene.repository.CutsceneBundleRewardRepository
import com.dandi.nyummy.cutscene.repository.UserCutsceneRepository
import com.dandi.nyummy.exception.BusinessException
import com.dandi.nyummy.exception.errorcode.CutsceneErrorCode
import com.dandi.nyummy.exception.errorcode.ErrorCode
import com.dandi.nyummy.language.enum.Language
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val USER_ID = 1L
private val NOW = Instant.parse("2026-12-15T03:00:00.789Z")
private val NOW_SECONDS = Instant.parse("2026-12-15T03:00:00Z")

class CutsceneCollectionServiceTest {
    private val cutsceneBundleService = mockk<CutsceneBundleService> {
        every { getCutsceneBundles() } returns listOf(
            CutsceneBundleResult(
                "EVERYDAY", 1, null, null, null, false, 300, "식사하면", mapOf("en" to "Log a meal"),
                listOf(
                    CutsceneResult(1, "EVERYDAY", 1, "기본 띠욧", mapOf("ja" to "いつものティヨッ"), null, null, null),
                    CutsceneResult(2, "EVERYDAY", 2, "앗뜨거", emptyMap(), null, null, null),
                ),
            ),
            CutsceneBundleResult(
                "RARE", 2, null, null, 10, false, 1000, "가끔", emptyMap(),
                listOf(CutsceneResult(51, "RARE", 1, "우주의 맛", emptyMap(), null, null, null)),
            ),
        )
    }
    private val userCutsceneRepository = mockk<UserCutsceneRepository>()
    private val cutsceneBundleRewardRepository = mockk<CutsceneBundleRewardRepository>()
    private val coin = Coin(USER_ID).apply { balance = 1000 }
    private val coinService = mockk<CoinService> {
        every { lockCoin(USER_ID) } returns coin
        every { increaseBalance(coin, any(), any(), any()) } answers {
            coin.balance += secondArg<Int>()
            coin.balance
        }
    }
    private val service = CutsceneCollectionService(
        cutsceneBundleService,
        userCutsceneRepository,
        cutsceneBundleRewardRepository,
        CutsceneBundleRewardTransactionService(cutsceneBundleRewardRepository, coinService),
        Clock.fixed(NOW, ZoneOffset.UTC),
    )

    private fun userCutscene(cutsceneId: Long, viewedAt: Instant? = null) =
        UserCutscene(USER_ID, cutsceneId, NOW_SECONDS, 7L).apply { this.viewedAt = viewedAt }

    @Test
    fun `도감은 못 만난 편까지 주고 묶음 상태와 NEW를 계산한다`() {
        every { userCutsceneRepository.findAllByUserId(USER_ID) } returns
            listOf(userCutscene(1), userCutscene(2, NOW_SECONDS))
        every { cutsceneBundleRewardRepository.findAllByUserId(USER_ID) } returns emptyList()

        val result = service.getCutsceneCollection(USER_ID, Language.JA)

        assertEquals(3 to 2, result.totalCount to result.collectedCount)
        assertTrue(result.hasNew)
        assertEquals(listOf(1L, 2L, 51L), result.cutscenes.map { it.cutsceneId })
        assertEquals(listOf("いつものティヨッ", "앗뜨거", "우주의 맛"), result.cutscenes.map { it.name })
        assertEquals(listOf(true, false, false), result.cutscenes.map { it.isNew })
        assertEquals(null, result.cutscenes[2].firstMetAt)
        val (everyday, rare) = result.bundles
        assertEquals(CutsceneBundleRewardStatus.CLAIMABLE, everyday.rewardStatus)
        assertEquals(300 to 1000, everyday.rewardCoinQuantity to rare.rewardCoinQuantity)
        assertEquals("식사하면", everyday.lockedDescription)
        assertTrue(everyday.hasNew)
        assertEquals(CutsceneBundleRewardStatus.LOCKED, rare.rewardStatus)
        assertTrue(rare.isRare)
        assertFalse(rare.hasNew)
    }

    @Test
    fun `받은 묶음은 받을 때 준 코인을 보여 준다`() {
        every { userCutsceneRepository.findAllByUserId(USER_ID) } returns
            listOf(userCutscene(1, NOW), userCutscene(2, NOW))
        every { cutsceneBundleRewardRepository.findAllByUserId(USER_ID) } returns
            listOf(CutsceneBundleReward(USER_ID, "EVERYDAY", 70, NOW_SECONDS))

        val result = service.getCutsceneCollection(USER_ID, Language.EN)

        assertEquals(CutsceneBundleRewardStatus.CLAIMED, result.bundles[0].rewardStatus)
        assertEquals(70, result.bundles[0].rewardCoinQuantity)
        assertEquals("Log a meal", result.bundles[0].lockedDescription)
        assertFalse(result.hasNew)
    }

    @Test
    fun `상세를 열면 처음 시각만 초 단위로 남긴다`() {
        val first = userCutscene(1)
        val viewed = userCutscene(2, NOW_SECONDS.minusSeconds(60))
        every { userCutsceneRepository.findByUserIdAndCutsceneId(USER_ID, 1L) } returns first
        every { userCutsceneRepository.findByUserIdAndCutsceneId(USER_ID, 2L) } returns viewed

        service.updateCutsceneViewedAt(USER_ID, 1L)
        service.updateCutsceneViewedAt(USER_ID, 2L)

        assertEquals(NOW_SECONDS, first.viewedAt)
        assertEquals(NOW_SECONDS.minusSeconds(60), viewed.viewedAt)
    }

    @Test
    fun `없는 컷신이나 못 만난 컷신은 열 수 없다`() {
        every { userCutsceneRepository.findByUserIdAndCutsceneId(USER_ID, 2L) } returns null

        assertBusinessException(CutsceneErrorCode.CUTSCENE_NOT_FOUND) { service.updateCutsceneViewedAt(USER_ID, 999L) }
        assertBusinessException(CutsceneErrorCode.CUTSCENE_NOT_COLLECTED) {
            service.updateCutsceneViewedAt(USER_ID, 2L)
        }
    }

    @Test
    fun `다 모은 묶음은 그 묶음의 보상 코인을 주고 받은 기록을 남긴다`() {
        val saved = slot<CutsceneBundleReward>()
        every { cutsceneBundleRewardRepository.findByUserIdAndBundleId(USER_ID, "EVERYDAY") } returns null
        every { userCutsceneRepository.findAllByUserId(USER_ID) } returns listOf(userCutscene(1), userCutscene(2))
        every { cutsceneBundleRewardRepository.save(capture(saved)) } answers { saved.captured }

        val result = service.claimCutsceneBundleReward(USER_ID, "EVERYDAY")

        assertEquals(300, result.coinQuantity)
        assertEquals(1300, result.balance)
        assertEquals(NOW_SECONDS, result.claimedAt)
        assertEquals(NOW_SECONDS, saved.captured.claimedAt)
        verify(exactly = 1) {
            coinService.increaseBalance(coin, 300, CoinHistoryCategory.CUTSCENE_BUNDLE_REWARD, any())
        }
    }

    @Test
    fun `이미 받은 묶음은 다시 주지 않고 처음 값과 지금 잔액을 준다`() {
        every { userCutsceneRepository.findAllByUserId(USER_ID) } returns listOf(userCutscene(1), userCutscene(2))
        every { cutsceneBundleRewardRepository.findByUserIdAndBundleId(USER_ID, "EVERYDAY") } returns
            CutsceneBundleReward(USER_ID, "EVERYDAY", 70, NOW_SECONDS.minusSeconds(3600))

        val result = service.claimCutsceneBundleReward(USER_ID, "EVERYDAY")

        assertEquals(70, result.coinQuantity)
        assertEquals(1000, result.balance)
        assertEquals(NOW_SECONDS.minusSeconds(3600), result.claimedAt)
        verify(exactly = 0) { coinService.increaseBalance(any(), any(), any(), any()) }
    }

    @Test
    fun `없는 묶음이나 다 모으지 않은 묶음은 코인 행을 잠그기 전에 거절한다`() {
        every { cutsceneBundleRewardRepository.findByUserIdAndBundleId(USER_ID, "EVERYDAY") } returns null
        every { userCutsceneRepository.findAllByUserId(USER_ID) } returns listOf(userCutscene(1))

        assertBusinessException(CutsceneErrorCode.BUNDLE_NOT_FOUND) {
            service.claimCutsceneBundleReward(USER_ID, "NOPE")
        }
        assertBusinessException(CutsceneErrorCode.BUNDLE_NOT_COMPLETED) {
            service.claimCutsceneBundleReward(USER_ID, "EVERYDAY")
        }
        verify(exactly = 0) { coinService.lockCoin(any()) }
        verify(exactly = 0) { cutsceneBundleRewardRepository.save(any()) }
        verify(exactly = 0) { coinService.increaseBalance(any(), any(), any(), any()) }
    }

    private fun assertBusinessException(expected: ErrorCode, block: () -> Unit) {
        val exception = assertFailsWith<BusinessException>(block = block)
        assertEquals(expected, exception.errorCode)
    }
}
