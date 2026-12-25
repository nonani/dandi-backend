package com.dandi.nyummy.cutscene.service

import com.dandi.nyummy.auth.enum.AuthProvider
import com.dandi.nyummy.coin.entity.Coin
import com.dandi.nyummy.coin.enum.CoinHistoryCategory
import com.dandi.nyummy.coin.repository.CoinHistoryRepository
import com.dandi.nyummy.coin.repository.CoinRepository
import com.dandi.nyummy.coin.service.CoinService
import com.dandi.nyummy.cutscene.dto.MealCutsceneResponse
import com.dandi.nyummy.cutscene.entity.UserCutscene
import com.dandi.nyummy.cutscene.enum.CutsceneBundleRewardStatus
import com.dandi.nyummy.cutscene.repository.CutsceneBundleRewardRepository
import com.dandi.nyummy.cutscene.repository.UserCutsceneRepository
import com.dandi.nyummy.exception.BusinessException
import com.dandi.nyummy.exception.errorcode.CutsceneErrorCode
import com.dandi.nyummy.exception.errorcode.ErrorCode
import com.dandi.nyummy.exception.errorcode.MealErrorCode
import com.dandi.nyummy.language.enum.Language
import com.dandi.nyummy.mail.enum.RewardBoxCategory
import com.dandi.nyummy.mail.service.MailService
import com.dandi.nyummy.meal.config.MealProperties
import com.dandi.nyummy.meal.entity.Meal
import com.dandi.nyummy.meal.enum.MealAnalysisVersion
import com.dandi.nyummy.meal.enum.MealStatus
import com.dandi.nyummy.meal.repository.MealRepository
import com.dandi.nyummy.meal.service.MealCutsceneService
import com.dandi.nyummy.meal.service.MealService
import com.dandi.nyummy.user.entity.Profile
import com.dandi.nyummy.user.entity.User
import com.dandi.nyummy.user.repository.ProfileRepository
import com.dandi.nyummy.user.repository.UserRepository
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.cache.CacheManager
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.mysql.MySQLContainer
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val WEEKDAY_IDS = listOf(57L, 58L, 59L)

/** 컷신 뽑기·저장·도감·보상을 실제 MySQL에서 받기부터 돌려 결과만 확인한다. 어떤 쿼리로 세는지에는 묶이지 않는다. */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CutsceneCollectionIntegrationTest @Autowired constructor(
    private val mealService: MealService,
    private val mealCutsceneService: MealCutsceneService,
    private val cutsceneService: CutsceneService,
    private val cutsceneCollectionService: CutsceneCollectionService,
    private val coinService: CoinService,
    private val mealProperties: MealProperties,
    private val userRepository: UserRepository,
    private val profileRepository: ProfileRepository,
    private val coinRepository: CoinRepository,
    private val coinHistoryRepository: CoinHistoryRepository,
    private val mealRepository: MealRepository,
    private val userCutsceneRepository: UserCutsceneRepository,
    private val cutsceneBundleRewardRepository: CutsceneBundleRewardRepository,
    private val transactionTemplate: TransactionTemplate,
    private val jdbcTemplate: JdbcTemplate,
    private val mockMvc: MockMvc,
    private val cacheManager: CacheManager,
    private val random: PickedRandom,
) {
    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val mysql = MySQLContainer("mysql:8.4.9")
            .withDatabaseName("nyummy_test")
            .withUsername("test")
            .withPassword("test")

        // 서울 2026-12-16(수) 16:00. 시간대 묶음도 요일 편도 없어 평소 묶음(1~12번)에서 뽑는다.
        private val NOW = Instant.parse("2026-12-16T07:00:00Z")
        private val MET_AT = Instant.parse("2026-12-15T03:00:00Z")
    }

    /** 확률은 늘 빗나가고, 후보에서는 [index]번째를 고른다. */
    class PickedRandom : Random() {
        @Volatile
        var index = 0

        override fun nextBits(bitCount: Int): Int = 0
        override fun nextInt(until: Int): Int = if (until == 100) 99 else index.coerceAtMost(until - 1)
    }

    @TestConfiguration
    class FixedPickConfig {
        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)

        @Bean
        @Primary
        fun pickedRandom() = PickedRandom()
    }

    @MockitoSpyBean
    private lateinit var mailService: MailService

    @BeforeTest
    fun resetState() {
        random.index = 0
        // 튜토리얼 보상 상자의 아이템은 마이그레이션이 넣지 않는다.
        mealProperties.tutorialRewardBox.itemIds.forEach {
            jdbcTemplate.update("INSERT IGNORE INTO items (id, name) VALUES (?, ?)", it, "아이템 $it")
        }
    }

    private fun resetCaches() = cacheManager.cacheNames.forEach { cacheManager.getCache(it)?.clear() }

    private fun createUser(): Long {
        val userId = userRepository.save(
            User(provider = AuthProvider.EMAIL, email = "${UUID.randomUUID()}@test.com"),
        ).id
        profileRepository.save(Profile(userId = userId))
        coinRepository.save(Coin(userId))
        return userId
    }

    private fun createUserCutscenes(userId: Long, cutsceneIds: Iterable<Long>) {
        userCutsceneRepository.saveAll(cutsceneIds.map { UserCutscene(userId, it, MET_AT, 1L) })
    }

    private fun createClaimableMeal(userId: Long): Long = mealRepository.save(
        Meal(
            status = MealStatus.WAITING,
            imageKey = "meals/$userId/${UUID.randomUUID()}.jpg",
            mealAt = NOW,
            userId = userId,
            analysisVersion = MealAnalysisVersion.V2,
            isCutsceneEligible = true,
        ),
    ).let { meal ->
        // 기록한 시각은 처음 저장할 때 지금 시각으로 덮이므로 다시 저장한다.
        mealRepository.save(meal.apply { createdAt = NOW }).id
    }

    private fun claimCutscene(userId: Long, mealId: Long = createClaimableMeal(userId)): MealCutsceneResponse =
        mealCutsceneService.claimMealCutscene(userId, mealId)

    private fun getBalance(userId: Long) = coinService.getBalance(userId)

    private fun getCoinHistories(userId: Long) = coinHistoryRepository.findAll().filter { it.userId == userId }

    private fun countMails(userId: Long) =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM mails WHERE user_id = ?", Int::class.java, userId)

    private fun assertBusinessException(expected: ErrorCode, block: () -> Unit) {
        val exception = assertFailsWith<BusinessException>(block = block)
        assertEquals(expected, exception.errorCode)
    }

    /** 모든 스레드가 준비된 뒤 한꺼번에 출발시킨다. */
    private fun <T> runConcurrently(count: Int, block: (Int) -> T): List<T> {
        val ready = CountDownLatch(count)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(count)
        try {
            val futures = (0 until count).map { index ->
                executor.submit(
                    Callable {
                        ready.countDown()
                        start.await()
                        block(index)
                    },
                )
            }
            ready.await()
            start.countDown()
            return futures.map { it.get(30, TimeUnit.SECONDS) }
        } finally {
            executor.shutdown()
        }
    }

    // 보상

    private fun assertRewardClaimedOnce(requestCount: Int) {
        val userId = createUser()
        createUserCutscenes(userId, WEEKDAY_IDS)

        val results =
            runConcurrently(requestCount) { cutsceneCollectionService.claimCutsceneBundleReward(userId, "WEEKDAY") }

        assertEquals(List(requestCount) { 300 to 300 }, results.map { it.coinQuantity to it.balance })
        assertEquals(1, results.map { it.claimedAt }.distinct().size)
        assertEquals(300, getBalance(userId))
        val reward = cutsceneBundleRewardRepository.findAllByUserId(userId).single()
        val history = getCoinHistories(userId).single()
        assertEquals(CoinHistoryCategory.CUTSCENE_BUNDLE_REWARD, history.category)
        assertEquals(listOf(300, 300), listOf(history.quantity, history.balanceAfter))
        assertEquals(reward.id, history.sourceId)
    }

    @Test
    fun `묶음 보상을 동시에 다섯 번 받아도 코인은 한 번만 준다`() = assertRewardClaimedOnce(5)

    @Test
    fun `묶음 보상을 동시에 여덟 번 받아도 코인은 한 번만 준다`() = assertRewardClaimedOnce(8)

    @Test
    fun `받은 뒤 보상 코인이 달라져도 처음 받은 값과 지금 잔액을 준다`() {
        val userId = createUser()
        createUserCutscenes(userId, WEEKDAY_IDS)
        val first = cutsceneCollectionService.claimCutsceneBundleReward(userId, "WEEKDAY")
        // 받은 기록을 지금 묶음의 보상 코인(300)과 다른 값으로 바꾼다.
        jdbcTemplate.update("UPDATE cutscene_bundle_rewards SET coin_quantity = 30 WHERE user_id = ?", userId)
        jdbcTemplate.update("UPDATE coins SET balance = 20 WHERE user_id = ?", userId)

        val again = cutsceneCollectionService.claimCutsceneBundleReward(userId, "WEEKDAY")

        assertEquals(30 to 20, again.coinQuantity to again.balance)
        assertEquals(first.claimedAt, again.claimedAt)
        assertEquals(20, getBalance(userId))
        assertEquals(1, getCoinHistories(userId).size)
        val bundle = cutsceneCollectionService.getCutsceneCollection(userId, Language.KO).bundles
            .single { it.bundleId == "WEEKDAY" }
        assertEquals(CutsceneBundleRewardStatus.CLAIMED to 30, bundle.rewardStatus to bundle.rewardCoinQuantity)
    }

    @Test
    fun `희귀 묶음을 다 모으면 천 코인을 준다`() {
        val userId = createUser()
        createUserCutscenes(userId, 51L..56L)

        val result = cutsceneCollectionService.claimCutsceneBundleReward(userId, "RARE")

        assertEquals(1000 to 1000, result.coinQuantity to result.balance)
        assertEquals(1000, getCoinHistories(userId).single().quantity)
    }

    @Test
    fun `묶음 행만 더해도 도감과 보상이 동작한다`() {
        val userId = createUser()
        jdbcTemplate.update(
            "INSERT INTO cutscene_bundles (id, display_order, name, pick_rate, reward_coin_quantity, " +
                "locked_description, locked_description_translations) VALUES ('SEASON', 8, '계절', 1, 70, '안내', '{}')",
        )
        jdbcTemplate.update(
            "INSERT INTO cutscenes (id, bundle_id, display_order, name, name_translations) " +
                "VALUES (60, 'SEASON', 1, '새 편', '{}')",
        )
        resetCaches()
        try {
            createUserCutscenes(userId, listOf(60L))

            val bundle = cutsceneCollectionService.getCutsceneCollection(userId, Language.KO).bundles.last()
            assertEquals(
                Triple("SEASON", 70, CutsceneBundleRewardStatus.CLAIMABLE),
                Triple(bundle.bundleId, bundle.rewardCoinQuantity, bundle.rewardStatus),
            )
            assertEquals(70, cutsceneCollectionService.claimCutsceneBundleReward(userId, "SEASON").balance)
        } finally {
            jdbcTemplate.update("DELETE FROM cutscene_bundle_rewards WHERE bundle_id = 'SEASON'")
            jdbcTemplate.update("DELETE FROM user_cutscenes WHERE cutscene_id = 60")
            jdbcTemplate.update("DELETE FROM cutscenes WHERE id = 60")
            jdbcTemplate.update("DELETE FROM cutscene_bundles WHERE id = 'SEASON'")
            resetCaches()
        }
    }

    @Test
    fun `자격 없는 보상 요청은 거절하고 코인도 기록도 남기지 않는다`() {
        val userId = createUser()
        createUserCutscenes(userId, listOf(57L, 58L) + (1L..11L))
        createUserCutscenes(createUser(), WEEKDAY_IDS)

        listOf("WEEKDAY", "EVERYDAY").forEach {
            assertBusinessException(CutsceneErrorCode.BUNDLE_NOT_COMPLETED) {
                cutsceneCollectionService.claimCutsceneBundleReward(userId, it)
            }
        }
        listOf("NOPE", "weekday").forEach {
            assertBusinessException(CutsceneErrorCode.BUNDLE_NOT_FOUND) {
                cutsceneCollectionService.claimCutsceneBundleReward(userId, it)
            }
        }
        assertEquals(0, getBalance(userId))
        assertTrue(getCoinHistories(userId).isEmpty())
        assertTrue(cutsceneBundleRewardRepository.findAllByUserId(userId).isEmpty())

        createUserCutscenes(userId, listOf(12L))
        assertEquals(300, cutsceneCollectionService.claimCutsceneBundleReward(userId, "EVERYDAY").balance)
    }

    @Test
    fun `보상을 받으면 코인 내역 제목이 요청한 언어로 나온다`() {
        val userId = createUser()
        createUserCutscenes(userId, WEEKDAY_IDS)
        cutsceneCollectionService.claimCutsceneBundleReward(userId, "WEEKDAY")

        val titles = listOf(Language.KO, Language.JA, Language.EN).map {
            coinService.getCoinHistories(userId, cursor = null, size = 10, language = it).coinHistories.single().title
        }

        assertEquals(listOf("도감 보상", "図鑑のごほうび", "Collection reward"), titles)
    }

    // 저장과 진행 수

    @Test
    fun `같은 컷신을 다시 만나면 처음이 아니고 처음 기록이 그대로 남는다`() {
        val userId = createUser()
        val firstMealId = createClaimableMeal(userId)

        val first = claimCutscene(userId, firstMealId)
        val again = claimCutscene(userId)

        assertEquals(1L to 1L, first.cutsceneId to again.cutsceneId)
        assertEquals(true to false, first.isFirst to again.isFirst)
        assertEquals(listOf(1 to 59, 1 to 59), listOf(first, again).map { it.collectedCount to it.totalCount })
        val saved = userCutsceneRepository.findAllByUserId(userId).single()
        assertEquals(NOW to firstMealId, saved.firstMetAt to saved.firstMealId)
    }

    @Test
    fun `묶음의 마지막 편을 처음 만날 때만 완성으로 알린다`() {
        val userId = createUser()
        createUserCutscenes(userId, 1L..11L)
        random.index = 11

        val last = claimCutscene(userId)
        val again = claimCutscene(userId)

        assertEquals(12L, last.cutsceneId)
        assertTrue(last.isFirst && last.isBundleCompleted)
        assertEquals(12 to 12, last.bundleCollectedCount to last.bundleTotalCount)
        assertFalse(again.isFirst || again.isBundleCompleted)
    }

    @Test
    fun `두 식사로 동시에 받아 같은 컷신을 뽑으면 한쪽만 처음이고 둘 다 진행 수 1을 본다`() {
        val userId = createUser()
        val mealIds = List(2) { createClaimableMeal(userId) }

        val results = runConcurrently(2) { claimCutscene(userId, mealIds[it]) }

        assertEquals(1, results.count { it.isFirst })
        assertEquals(listOf(1, 1), results.map { it.collectedCount })
        assertEquals(1, userCutsceneRepository.findAllByUserId(userId).size)
    }

    @Test
    fun `앞 요청이 커밋하기 전에 시작한 받기도 앞 요청이 넣은 컷신까지 센다`() {
        val userId = createUser()
        val mealId = createClaimableMeal(userId)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val claim = transactionTemplate.execute {
                // 앞 요청이 프로필 행을 잡고 있는 동안 뒤 받기의 트랜잭션을 먼저 시작시킨다.
                profileRepository.findProfileWithLockByUserId(userId)
                val future = executor.submit(Callable { claimCutscene(userId, mealId) })
                Thread.sleep(700)
                assertFalse(future.isDone)
                userCutsceneRepository.saveAndFlush(UserCutscene(userId, 2L, MET_AT, 99L))
                future
            }!!

            val result = claim.get(30, TimeUnit.SECONDS)

            assertTrue(result.isFirst)
            assertEquals(2 to 2, result.collectedCount to result.bundleCollectedCount)
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun `트랜잭션 없이 도감에 넣으려 하면 실패하고 아무것도 저장하지 않는다`() {
        val userId = createUser()

        assertFailsWith<IllegalTransactionStateException> { cutsceneService.createMealCutscene(userId, 1L, NOW) }
        assertFailsWith<IllegalTransactionStateException> { cutsceneService.createTutorialUserCutscene(userId) }

        assertTrue(userCutsceneRepository.findAllByUserId(userId).isEmpty())
    }

    @Test
    fun `다른 사용자의 받기가 커밋되기 전이어도 기다리지 않고 저장한다`() {
        val userId = createUser()
        val otherUserId = createUser()
        val executor = Executors.newSingleThreadExecutor()
        try {
            transactionTemplate.executeWithoutResult {
                cutsceneService.createMealCutscene(otherUserId, 1L, NOW)
                val result = executor.submit(
                    Callable { transactionTemplate.execute { cutsceneService.createMealCutscene(userId, 2L, NOW) } },
                ).get(10, TimeUnit.SECONDS)
                assertTrue(assertNotNull(result).isFirst)
            }
        } finally {
            executor.shutdown()
        }
    }

    /**
     * 앞 사용자의 받기가 커밋되기 전에 [follow]를 다른 스레드에서 끝까지 돌린다.
     * 앞 받기가 남긴 잠금에 막히면 잠금 대기 시간(3초)을 넘겨 예외가 난다.
     */
    private fun <T> followBeforeCommit(leaderId: Long, follow: () -> T): Pair<MealCutsceneResponse, T> {
        val leaderMealId = createClaimableMeal(leaderId)
        val executor = Executors.newSingleThreadExecutor()
        try {
            return transactionTemplate.execute {
                val lead = claimCutscene(leaderId, leaderMealId)
                lead to executor.submit(Callable { follow() }).get(10, TimeUnit.SECONDS)
            }
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun `새 사용자의 받기가 커밋되기 전이어도 id가 크거나 작은 새 사용자가 기다리지 않는다`() {
        val userIds = List(3) { createUser() }

        listOf(userIds.first(), userIds.last()).forEach { followerId ->
            val mealId = createClaimableMeal(followerId)
            val (lead, follow) = followBeforeCommit(userIds[1]) { claimCutscene(followerId, mealId) }
            assertEquals(followerId == userIds.first(), lead.isFirst)
            assertTrue(follow.isFirst)
        }
    }

    @Test
    fun `모은 컷신이 있는 사용자의 받기가 커밋되기 전이어도 이웃 사용자가 기다리지 않는다`() {
        val userIds = List(3) { createUser() }
        userIds.forEach { createUserCutscenes(it, listOf(3L, 6L, 9L)) }

        // 첫 편, 이미 모은 편 사이, 마지막 편을 넣는 경우를 모두 본다.
        listOf(0, 4, 11).forEach { index ->
            random.index = index
            listOf(userIds.first(), userIds.last()).forEach { followerId ->
                val mealId = createClaimableMeal(followerId)
                val (_, follow) = followBeforeCommit(userIds[1]) { claimCutscene(followerId, mealId) }
                assertTrue(follow.isFirst)
            }
        }
    }

    @Test
    fun `새 사용자의 받기가 커밋되기 전이어도 다른 사용자가 튜토리얼을 마칠 수 있다`() {
        val leaderId = createUser()
        val userId = createUser()

        followBeforeCommit(leaderId) { mealService.createTutorialMeal(userId, Language.KO) }

        assertEquals(1L, userCutsceneRepository.findAllByUserId(userId).single().cutsceneId)
    }

    @Test
    fun `이미 가진 컷신을 뽑은 받기가 커밋되기 전이어도 다른 사용자의 받기와 튜토리얼이 기다리지 않는다`() {
        val leaderId = createUser()
        createUserCutscenes(leaderId, 1L..59L)
        val userId = createUser()
        val tutorialUserId = createUser()
        val mealId = createClaimableMeal(userId)

        val (lead, follow) = followBeforeCommit(leaderId) {
            claimCutscene(userId, mealId).also { mealService.createTutorialMeal(tutorialUserId, Language.KO) }
        }

        assertFalse(lead.isFirst)
        assertEquals(59, lead.collectedCount)
        assertTrue(follow.isFirst)
        assertEquals(1, userCutsceneRepository.findAllByUserId(tutorialUserId).size)
    }

    @Test
    fun `이미 1번을 가진 사용자의 튜토리얼이 커밋되기 전이어도 다른 사용자의 받기가 기다리지 않는다`() {
        val leaderId = createUser()
        createUserCutscenes(leaderId, listOf(1L))
        val userId = createUser()
        val mealId = createClaimableMeal(userId)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val follow = transactionTemplate.execute {
                mealService.createTutorialMeal(leaderId, Language.KO)
                executor.submit(Callable { claimCutscene(userId, mealId) }).get(10, TimeUnit.SECONDS)
            }!!
            assertTrue(follow.isFirst)
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun `컷신 목록이 틀려 뽑지 못하면 아무것도 저장하지 않고 고친 뒤 다시 받을 수 있다`() {
        val userId = createUser()
        val mealId = createClaimableMeal(userId)
        // 기본 묶음이 없는 목록을 만든다. 목록은 캐시되므로 바꿀 때마다 비운다.
        jdbcTemplate.update("UPDATE cutscene_bundles SET start_hour = 3, end_hour = 4 WHERE id = 'EVERYDAY'")
        resetCaches()
        try {
            assertFailsWith<IllegalStateException> { claimCutscene(userId, mealId) }

            assertNull(mealRepository.findById(mealId).orElseThrow().cutsceneId)
            assertTrue(userCutsceneRepository.findAllByUserId(userId).isEmpty())
        } finally {
            jdbcTemplate.update("UPDATE cutscene_bundles SET start_hour = NULL, end_hour = NULL WHERE id = 'EVERYDAY'")
            resetCaches()
        }

        assertTrue(claimCutscene(userId, mealId).isFirst)
    }

    // 튜토리얼

    @Test
    fun `튜토리얼을 마치면 1번이 NEW로 남고 다시 마치려 하면 아무것도 바뀌지 않는다`() {
        val userId = createUser()

        mealService.createTutorialMeal(userId, Language.KO)

        val saved = userCutsceneRepository.findAllByUserId(userId).single()
        assertEquals(1L, saved.cutsceneId)
        assertNull(saved.firstMealId)
        assertNull(saved.viewedAt)
        val collection = cutsceneCollectionService.getCutsceneCollection(userId, Language.KO)
        assertEquals(1 to 59, collection.collectedCount to collection.totalCount)
        assertTrue(collection.cutscenes.single { it.cutsceneId == 1L }.isNew)

        assertBusinessException(MealErrorCode.TUTORIAL_ALREADY_COMPLETED) {
            mealService.createTutorialMeal(userId, Language.KO)
        }
        assertEquals(1, userCutsceneRepository.findAllByUserId(userId).size)
        assertEquals(1, countMails(userId))

        // 튜토리얼 뒤 첫 식사에서 1번이 다시 뽑히면 처음이 아니다.
        val claimed = claimCutscene(userId)
        assertEquals(1L to false, claimed.cutsceneId to claimed.isFirst)
    }

    @Test
    fun `이미 1번을 만난 사용자도 튜토리얼을 마칠 수 있고 처음 시각은 그대로다`() {
        val userId = createUser()
        createUserCutscenes(userId, listOf(1L))

        mealService.createTutorialMeal(userId, Language.KO)

        val saved = userCutsceneRepository.findAllByUserId(userId).single()
        assertEquals(MET_AT to 1L, saved.firstMetAt to saved.firstMealId)
    }

    @Test
    fun `튜토리얼 보상 우편을 만들지 못하면 완료 시각과 컷신도 남지 않는다`() {
        val userId = createUser()
        val rewardBox = mealProperties.tutorialRewardBox
        Mockito.doThrow(IllegalStateException("우편 실패")).`when`(mailService).createTutorialRewardMail(
            userId,
            RewardBoxCategory.GOLD,
            rewardBox.coinQuantity,
            null,
            rewardBox.itemIds,
            Language.KO,
        )

        assertFailsWith<IllegalStateException> { mealService.createTutorialMeal(userId, Language.KO) }

        assertNull(profileRepository.findProfileByUserId(userId)!!.tutorialCompletedAt)
        assertTrue(userCutsceneRepository.findAllByUserId(userId).isEmpty())
        assertEquals(0, countMails(userId))
    }

    // 도감 조회와 열람 표시

    @Test
    fun `빈 도감은 59편과 묶음 7개를 정한 순서와 보상 코인으로 준다`() {
        val userId = createUser()
        createUserCutscenes(createUser(), 1L..12L)

        val result = cutsceneCollectionService.getCutsceneCollection(userId, Language.KO)

        assertEquals(0 to 59, result.collectedCount to result.totalCount)
        assertFalse(result.hasNew)
        assertEquals((1L..59L).toList(), result.cutscenes.map { it.cutsceneId })
        assertTrue(result.cutscenes.none { it.isCollected || it.isNew || it.firstMetAt != null })
        assertEquals(
            listOf("EVERYDAY", "MORNING", "LUNCH", "DINNER", "LATE_NIGHT", "RARE", "WEEKDAY"),
            result.bundles.map { it.bundleId },
        )
        assertEquals(listOf(12, 12, 8, 8, 10, 6, 3), result.bundles.map { it.totalCount })
        assertEquals(listOf(300, 300, 300, 300, 300, 1000, 300), result.bundles.map { it.rewardCoinQuantity })
        assertTrue(result.bundles.all { it.rewardStatus == CutsceneBundleRewardStatus.LOCKED })
        assertEquals(listOf("RARE"), result.bundles.filter { it.isRare }.map { it.bundleId })
    }

    @Test
    fun `도감 이름과 안내 글은 요청한 언어로 나온다`() {
        val userId = createUser()

        val results = listOf(Language.KO, Language.JA, Language.EN)
            .map { cutsceneCollectionService.getCutsceneCollection(userId, it) }

        assertEquals(listOf("기본 띠욧", "定番ティヨッ", "Classic Tiyot"), results.map { it.cutscenes.first().name })
        results.first().bundles.indices.forEach { index ->
            val descriptions = results.map { it.bundles[index].lockedDescription }
            assertEquals(3, descriptions.toSet().size, "$descriptions")
        }
    }

    @Test
    fun `상세를 열면 NEW가 꺼지고 다시 열어도 처음 연 시각이 남는다`() {
        val userId = createUser()
        createUserCutscenes(userId, listOf(57L))

        val before = cutsceneCollectionService.getCutsceneCollection(userId, Language.KO)
        assertTrue(before.hasNew)
        assertEquals(listOf("WEEKDAY"), before.bundles.filter { it.hasNew }.map { it.bundleId })

        cutsceneCollectionService.updateCutsceneViewedAt(userId, 57L)
        assertEquals(NOW, userCutsceneRepository.findAllByUserId(userId).single().viewedAt)
        jdbcTemplate.update("UPDATE user_cutscenes SET viewed_at = ? WHERE user_id = ?", "2026-12-15 04:00:00", userId)
        val viewedAt = userCutsceneRepository.findAllByUserId(userId).single().viewedAt
        cutsceneCollectionService.updateCutsceneViewedAt(userId, 57L)

        assertEquals(viewedAt, userCutsceneRepository.findAllByUserId(userId).single().viewedAt)
        val after = cutsceneCollectionService.getCutsceneCollection(userId, Language.KO)
        assertFalse(after.hasNew || after.bundles.any { it.hasNew })
    }

    @Test
    fun `없는 컷신이나 남만 만난 컷신은 열 수 없고 남의 기록도 바뀌지 않는다`() {
        val userId = createUser()
        val otherUserId = createUser()
        createUserCutscenes(otherUserId, listOf(2L))

        assertBusinessException(CutsceneErrorCode.CUTSCENE_NOT_FOUND) {
            cutsceneCollectionService.updateCutsceneViewedAt(userId, 999L)
        }
        assertBusinessException(CutsceneErrorCode.CUTSCENE_NOT_COLLECTED) {
            cutsceneCollectionService.updateCutsceneViewedAt(userId, 2L)
        }
        assertNull(userCutsceneRepository.findAllByUserId(otherUserId).single().viewedAt)
    }

    @Test
    fun `토큰 없이 도감 API를 부르면 401이다`() {
        mockMvc.get("/api/v1/cutscene-collection").andExpect { status { isUnauthorized() } }
        mockMvc.post("/api/v1/cutscene-collection/cutscenes/1/view").andExpect { status { isUnauthorized() } }
        mockMvc.post("/api/v1/cutscene-collection/bundles/EVERYDAY/reward").andExpect { status { isUnauthorized() } }
    }
}
