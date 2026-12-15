package com.dandi.nyummy.cutscene.service

import com.dandi.nyummy.coin.entity.Coin
import com.dandi.nyummy.coin.enum.CoinHistoryCategory
import com.dandi.nyummy.coin.service.CoinService
import com.dandi.nyummy.cutscene.config.CutsceneProperties
import com.dandi.nyummy.cutscene.entity.CutsceneBundleReward
import com.dandi.nyummy.cutscene.entity.UserCutscene
import com.dandi.nyummy.cutscene.enum.Cutscene
import com.dandi.nyummy.cutscene.enum.CutsceneBundle
import com.dandi.nyummy.cutscene.enum.CutsceneBundleRewardStatus
import com.dandi.nyummy.cutscene.repository.CutsceneBundleRewardRepository
import com.dandi.nyummy.cutscene.repository.UserCutsceneRepository
import com.dandi.nyummy.exception.BusinessException
import com.dandi.nyummy.exception.errorcode.CutsceneErrorCode
import com.dandi.nyummy.exception.errorcode.ErrorCode
import com.dandi.nyummy.header.CommonHeader
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CutsceneServiceTest {

    private val userId = 1L
    private val mealId = 10L

    // 2026-12-16(수) 07:00 UTC = 서울 16시(평소), 런던 07시(아침).
    private val now = Instant.parse("2026-12-16T07:00:00.123Z")

    private val userCutsceneRepository = mockk<UserCutsceneRepository>()
    private val cutsceneBundleRewardRepository = mockk<CutsceneBundleRewardRepository>()
    private val coinService = mockk<CoinService>()
    private val random = mockk<Random>()

    private val properties = CutsceneProperties(
        minAppVersion = CutsceneProperties.MinAppVersion(android = "2.3.0", ios = "1.1.0"),
        bundleRewardCoinQuantities = mapOf(
            CutsceneBundle.EVERYDAY to 100,
            CutsceneBundle.MORNING to 100,
            CutsceneBundle.LUNCH to 80,
            CutsceneBundle.DINNER to 80,
            CutsceneBundle.LATE_NIGHT to 100,
            CutsceneBundle.RARE to 300,
            CutsceneBundle.WEEKDAY to 50,
        ),
    )

    private val cutsceneService = CutsceneService(
        userCutsceneRepository = userCutsceneRepository,
        cutsceneBundleRewardRepository = cutsceneBundleRewardRepository,
        coinService = coinService,
        cutsceneProperties = properties,
        clock = Clock.fixed(now, ZoneOffset.UTC),
        random = random,
    )

    private fun assertBusinessException(expected: ErrorCode, block: () -> Unit) {
        val exception = assertFailsWith<BusinessException>(block = block)
        assertEquals(expected, exception.errorCode)
    }

    private fun createHeader(
        appVersion: String? = "2.3.0",
        osVersion: String? = "Android 14",
        timezoneId: String? = "Asia/Seoul",
    ) = CommonHeader(appVersion, null, osVersion, null, null, timezoneId)

    private fun createUserCutscene(cutscene: Cutscene, viewedAt: Instant? = null) =
        UserCutscene(userId = userId, cutscene = cutscene, firstMetAt = now, firstMealId = mealId).apply {
            viewedAt?.let { updateViewedAt(it) }
        }

    // 희귀·요일 판정은 넘기고 후보의 첫 편을 고른다.
    private fun givenFirstCandidate() {
        every { random.nextInt(any<Int>()) } answers { if (firstArg<Int>() == 10) 1 else 0 }
    }

    // createMealCutscene

    @Test
    fun `기기 시간대의 시각으로 컷신을 뽑아 처음 얻은 컷신으로 저장한다`() {
        givenFirstCandidate()
        every { userCutsceneRepository.createUserCutscene(userId, "TIYOT", now, mealId) } returns 1
        every { userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId) } returns
            listOf(createUserCutscene(Cutscene.TIYOT))

        val response = cutsceneService.createMealCutscene(userId, mealId, createHeader())

        assertNotNull(response)
        assertEquals(Cutscene.TIYOT, response.cutsceneId)
        assertEquals(CutsceneBundle.EVERYDAY, response.bundleId)
        assertTrue(response.isFirst)
        assertFalse(response.isBundleCompleted)
        assertEquals(1, response.bundleCollectedCount)
        assertEquals(12, response.bundleTotalCount)
        assertEquals(1, response.collectedCount)
        assertEquals(59, response.totalCount)
    }

    @Test
    fun `X-Timezone-Id의 시간대로 시각을 구한다`() {
        // 런던은 07시(아침)라 아침 묶음의 첫 편이다.
        givenFirstCandidate()
        every { userCutsceneRepository.createUserCutscene(any(), any(), any(), any()) } returns 1
        every { userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId) } returns emptyList()

        val response = cutsceneService.createMealCutscene(userId, mealId, createHeader(timezoneId = "Europe/London"))

        assertEquals(Cutscene.MORNING_WAKE_UP, response?.cutsceneId)
    }

    @Test
    fun `시간대가 없거나 틀리면 서울 시각으로 뽑는다`() {
        givenFirstCandidate()
        every { userCutsceneRepository.createUserCutscene(any(), any(), any(), any()) } returns 1
        every { userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId) } returns emptyList()

        listOf(null, "Mars/Olympus").forEach { timezoneId ->
            val response = cutsceneService.createMealCutscene(userId, mealId, createHeader(timezoneId = timezoneId))
            assertEquals(Cutscene.TIYOT, response?.cutsceneId)
        }
    }

    @Test
    fun `이미 가진 컷신이면 처음이 아니고 묶음 완성도 아니다`() {
        givenFirstCandidate()
        every { userCutsceneRepository.createUserCutscene(any(), any(), any(), any()) } returns 0
        every { userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId) } returns
            Cutscene.getCutscenes(CutsceneBundle.EVERYDAY).map { createUserCutscene(it) }

        val response = cutsceneService.createMealCutscene(userId, mealId, createHeader())

        assertNotNull(response)
        assertFalse(response.isFirst)
        assertFalse(response.isBundleCompleted)
        assertEquals(12, response.bundleCollectedCount)
    }

    @Test
    fun `마지막 한 편을 처음 얻으면 묶음이 이번에 완성된 것이다`() {
        givenFirstCandidate()
        every { userCutsceneRepository.createUserCutscene(any(), any(), any(), any()) } returns 1
        every { userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId) } returns
            Cutscene.getCutscenes(CutsceneBundle.EVERYDAY).map { createUserCutscene(it) }

        val response = cutsceneService.createMealCutscene(userId, mealId, createHeader())

        assertNotNull(response)
        assertTrue(response.isFirst)
        assertTrue(response.isBundleCompleted)
    }

    @Test
    fun `플랫폼별 최소 버전보다 낮은 옛 앱이면 뽑지도 저장하지도 않는다`() {
        val oldHeaders = listOf(
            createHeader(appVersion = "2.2.9", osVersion = "Android 14"),
            createHeader(appVersion = "1.0.9", osVersion = "iOS 18.1"),
            // iOS 번호는 Android 최소 버전보다 낮아도 iOS 기준으로 본다. 반대로 Android 2.2.x는 iOS 최소 버전보다 높아도 옛 앱이다.
            createHeader(appVersion = "2.2.0", osVersion = "Android 14"),
            createHeader(appVersion = null),
            createHeader(appVersion = "abc"),
            createHeader(osVersion = null),
            createHeader(osVersion = "Windows 11"),
        )

        oldHeaders.forEach { header -> assertNull(cutsceneService.createMealCutscene(userId, mealId, header)) }

        verify(exactly = 0) { userCutsceneRepository.createUserCutscene(any(), any(), any(), any()) }
        verify(exactly = 0) { random.nextInt(any<Int>()) }
    }

    @Test
    fun `최소 버전과 같거나 높으면 도감 앱이다`() {
        givenFirstCandidate()
        every { userCutsceneRepository.createUserCutscene(any(), any(), any(), any()) } returns 1
        every { userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId) } returns emptyList()

        listOf(
            createHeader(appVersion = "2.3.0", osVersion = "Android 14"),
            createHeader(appVersion = "2.10.0", osVersion = "Android 15"),
            createHeader(appVersion = "1.1.0", osVersion = "iOS 18.1"),
            createHeader(appVersion = "1.1.1-debug", osVersion = "iOS 26.0"),
        ).forEach { header -> assertNotNull(cutsceneService.createMealCutscene(userId, mealId, header)) }
    }

    // getCutsceneCollection

    @Test
    fun `도감은 묶음 7개의 진행과 보상 상태, 얻은 컷신과 NEW를 준다`() {
        val everyday = Cutscene.getCutscenes(CutsceneBundle.EVERYDAY).map { createUserCutscene(it, viewedAt = now) }
        val morning = createUserCutscene(Cutscene.MORNING_WAKE_UP)
        val lunch = Cutscene.getCutscenes(CutsceneBundle.LUNCH).map { createUserCutscene(it, viewedAt = now) }
        every { userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId) } returns everyday + morning + lunch
        every { cutsceneBundleRewardRepository.findAllByUserId(userId) } returns listOf(
            CutsceneBundleReward(userId, CutsceneBundle.LUNCH, coinQuantity = 70, claimedAt = now),
        )

        val response = cutsceneService.getCutsceneCollection(userId)

        assertEquals(59, response.totalCount)
        assertEquals(21, response.collectedCount)
        assertTrue(response.hasNew)
        assertEquals(CutsceneBundle.entries, response.bundles.map { it.bundleId })
        val bundles = response.bundles.associateBy { it.bundleId }
        assertEquals(CutsceneBundleRewardStatus.CLAIMABLE, bundles.getValue(CutsceneBundle.EVERYDAY).rewardStatus)
        assertFalse(bundles.getValue(CutsceneBundle.EVERYDAY).hasNew)
        assertEquals(CutsceneBundleRewardStatus.LOCKED, bundles.getValue(CutsceneBundle.MORNING).rewardStatus)
        assertTrue(bundles.getValue(CutsceneBundle.MORNING).hasNew)
        assertEquals(1, bundles.getValue(CutsceneBundle.MORNING).collectedCount)
        // 받은 묶음은 받을 때 준 코인, 나머지는 지금 설정값이다.
        assertEquals(CutsceneBundleRewardStatus.CLAIMED, bundles.getValue(CutsceneBundle.LUNCH).rewardStatus)
        assertEquals(70, bundles.getValue(CutsceneBundle.LUNCH).rewardCoinQuantity)
        assertEquals(300, bundles.getValue(CutsceneBundle.RARE).rewardCoinQuantity)
        assertEquals(
            listOf(true),
            response.cutscenes.filter {
                it.cutsceneId == Cutscene.MORNING_WAKE_UP
            }.map { it.isNew },
        )
    }

    @Test
    fun `빈 도감은 0편이고 모든 묶음이 모으는 중이다`() {
        every { userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId) } returns emptyList()
        every { cutsceneBundleRewardRepository.findAllByUserId(userId) } returns emptyList()

        val response = cutsceneService.getCutsceneCollection(userId)

        assertEquals(0, response.collectedCount)
        assertFalse(response.hasNew)
        assertTrue(response.cutscenes.isEmpty())
        assertTrue(response.bundles.all { it.rewardStatus == CutsceneBundleRewardStatus.LOCKED })
    }

    // updateViewedAt

    @Test
    fun `상세를 처음 열면 연 때를 남기고 다시 열어도 바꾸지 않는다`() {
        val userCutscene = createUserCutscene(Cutscene.FOOD_CRITIC)
        every { userCutsceneRepository.findByUserIdAndCutscene(userId, Cutscene.FOOD_CRITIC) } returns userCutscene

        cutsceneService.updateViewedAt(userId, "FOOD_CRITIC")
        assertEquals(now, userCutscene.viewedAt)

        userCutscene.updateViewedAt(now.plusSeconds(60))
        assertEquals(now, userCutscene.viewedAt)
    }

    @Test
    fun `없는 컷신 id면 notFound, 얻지 않은 컷신이면 notCollected다`() {
        every { userCutsceneRepository.findByUserIdAndCutscene(userId, Cutscene.COSMIC_TASTE) } returns null

        assertBusinessException(CutsceneErrorCode.CUTSCENE_NOT_FOUND) { cutsceneService.updateViewedAt(userId, "NOPE") }
        assertBusinessException(CutsceneErrorCode.CUTSCENE_NOT_COLLECTED) {
            cutsceneService.updateViewedAt(userId, "COSMIC_TASTE")
        }
    }

    // claimBundleReward

    @Test
    fun `다 모은 묶음이면 받은 기록을 남기고 설정된 코인을 준다`() {
        val coin = Coin(userId).apply { increaseBalance(1000) }
        every { coinService.lockCoin(userId) } returns coin
        every { cutsceneBundleRewardRepository.findByUserIdAndBundle(userId, CutsceneBundle.WEEKDAY) } returns null
        every { userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId) } returns
            Cutscene.getCutscenes(CutsceneBundle.WEEKDAY).map { createUserCutscene(it) }
        val saved = slot<CutsceneBundleReward>()
        every { cutsceneBundleRewardRepository.save(capture(saved)) } answers { firstArg() }
        every { coinService.increaseBalance(coin, 50, CoinHistoryCategory.CUTSCENE_BUNDLE_REWARD, any()) } returns 1050

        val response = cutsceneService.claimBundleReward(userId, "WEEKDAY")

        assertEquals(CutsceneBundle.WEEKDAY, response.bundleId)
        assertEquals(50, response.coinQuantity)
        assertEquals(1050, response.balance)
        assertEquals(Instant.parse("2026-12-16T07:00:00Z"), response.claimedAt)
        assertEquals(50, saved.captured.coinQuantity)
        verify(exactly = 1) { coinService.increaseBalance(coin, 50, CoinHistoryCategory.CUTSCENE_BUNDLE_REWARD, any()) }
    }

    @Test
    fun `이미 받은 묶음이면 코인을 다시 주지 않고 처음 받은 값과 지금 잔액을 준다`() {
        val claimedAt = now.minusSeconds(3600)
        val coin = Coin(userId).apply { increaseBalance(1050) }
        every { coinService.lockCoin(userId) } returns coin
        every { cutsceneBundleRewardRepository.findByUserIdAndBundle(userId, CutsceneBundle.WEEKDAY) } returns
            CutsceneBundleReward(userId, CutsceneBundle.WEEKDAY, coinQuantity = 40, claimedAt = claimedAt)

        val response = cutsceneService.claimBundleReward(userId, "WEEKDAY")

        assertEquals(40, response.coinQuantity)
        assertEquals(1050, response.balance)
        assertEquals(claimedAt, response.claimedAt)
        verify(exactly = 0) { cutsceneBundleRewardRepository.save(any()) }
        verify(exactly = 0) { coinService.increaseBalance(any(), any(), any(), any()) }
    }

    @Test
    fun `다 모으지 않은 묶음이면 bundleNotCompleted로 거절하고 코인을 주지 않는다`() {
        every { coinService.lockCoin(userId) } returns Coin(userId)
        every { cutsceneBundleRewardRepository.findByUserIdAndBundle(userId, CutsceneBundle.WEEKDAY) } returns null
        every { userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId) } returns
            listOf(createUserCutscene(Cutscene.MONDAY_BLUES), createUserCutscene(Cutscene.FRIDAY_PARTY))

        assertBusinessException(CutsceneErrorCode.BUNDLE_NOT_COMPLETED) {
            cutsceneService.claimBundleReward(userId, "WEEKDAY")
        }

        verify(exactly = 0) { cutsceneBundleRewardRepository.save(any()) }
        verify(exactly = 0) { coinService.increaseBalance(any(), any(), any(), any()) }
    }

    @Test
    fun `없는 묶음 id면 bundleNotFound로 거절하고 코인 행을 잠그지 않는다`() {
        assertBusinessException(CutsceneErrorCode.BUNDLE_NOT_FOUND) {
            cutsceneService.claimBundleReward(userId, "NOPE")
        }

        verify(exactly = 0) { coinService.lockCoin(any()) }
    }
}
