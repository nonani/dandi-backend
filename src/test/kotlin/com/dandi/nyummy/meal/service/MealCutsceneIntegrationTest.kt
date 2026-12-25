package com.dandi.nyummy.meal.service

import com.dandi.nyummy.auth.enum.AuthProvider
import com.dandi.nyummy.cat.repository.CatRepository
import com.dandi.nyummy.cat.service.CatService
import com.dandi.nyummy.cutscene.entity.UserCutscene
import com.dandi.nyummy.cutscene.repository.UserCutsceneRepository
import com.dandi.nyummy.exception.BusinessException
import com.dandi.nyummy.exception.errorcode.AuthErrorCode
import com.dandi.nyummy.exception.errorcode.CutsceneErrorCode
import com.dandi.nyummy.exception.errorcode.ErrorCode
import com.dandi.nyummy.exception.errorcode.MealErrorCode
import com.dandi.nyummy.language.enum.Language
import com.dandi.nyummy.mail.enum.RewardBoxCategory
import com.dandi.nyummy.mail.service.MailService
import com.dandi.nyummy.meal.dto.CreateMealRequest
import com.dandi.nyummy.meal.dto.MealFoodRecognitionResult
import com.dandi.nyummy.meal.dto.MealFoodRequest
import com.dandi.nyummy.meal.dto.MealRecognitionOutcome
import com.dandi.nyummy.meal.dto.MealRecognitionResult
import com.dandi.nyummy.meal.dto.RewardBoxResult
import com.dandi.nyummy.meal.dto.ServingNutrition
import com.dandi.nyummy.meal.dto.ServingNutritionResult
import com.dandi.nyummy.meal.dto.UpdateMealFoodRequest
import com.dandi.nyummy.meal.dto.UpdateMealFoodsRequest
import com.dandi.nyummy.meal.entity.Icon
import com.dandi.nyummy.meal.entity.Meal
import com.dandi.nyummy.meal.entity.MealFood
import com.dandi.nyummy.meal.enum.MealAnalysisVersion
import com.dandi.nyummy.meal.enum.MealInputCategory
import com.dandi.nyummy.meal.enum.MealStatus
import com.dandi.nyummy.meal.mapper.toEntity
import com.dandi.nyummy.meal.mapper.toMealV2Response
import com.dandi.nyummy.meal.repository.IconRepository
import com.dandi.nyummy.meal.repository.MealAnalysisJobRepository
import com.dandi.nyummy.meal.repository.MealFoodRepository
import com.dandi.nyummy.meal.repository.MealRepository
import com.dandi.nyummy.security.jwt.JwtService
import com.dandi.nyummy.user.entity.Profile
import com.dandi.nyummy.user.entity.User
import com.dandi.nyummy.user.repository.ProfileRepository
import com.dandi.nyummy.user.repository.UserRepository
import com.dandi.nyummy.worker.config.WorkerProperties
import com.dandi.nyummy.worker.dto.MealAnalysisJobResult
import com.dandi.nyummy.worker.service.MealAnalysisJobTransactionService
import org.mockito.ArgumentMatchers
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.mysql.MySQLContainer
import java.math.BigDecimal
import java.sql.DriverManager
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Callable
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

/**
 * 컷신 받기를 식사 기록·음식 목록 보내기·재분석·Worker와 이어 실제 MySQL에서 확인한다.
 * 뽑기 규칙과 진행 수의 동시성은 CutsceneCollectionIntegrationTest와 CutsceneRaceTest가 본다.
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MealCutsceneIntegrationTest @Autowired constructor(
    private val mealService: MealService,
    private val mealCutsceneService: MealCutsceneService,
    private val userRepository: UserRepository,
    private val profileRepository: ProfileRepository,
    private val mealRepository: MealRepository,
    private val mealFoodRepository: MealFoodRepository,
    private val mealAnalysisJobRepository: MealAnalysisJobRepository,
    private val transactionTemplate: TransactionTemplate,
    private val iconRepository: IconRepository,
    private val random: PickedRandom,
    private val mockMvc: MockMvc,
    private val jwtService: JwtService,
    mealFoodService: MealFoodService,
    mailService: MailService,
    catRepository: CatRepository,
    catService: CatService,
    clock: Clock,
) {
    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val mysql = MySQLContainer("mysql:8.4.9")
            .withDatabaseName("nyummy_test")
            .withUsername("test")
            .withPassword("test")

        // 받는 시각은 서울 2026-12-21(월) 23:00이다.
        private val CLAIMED_AT = Instant.parse("2026-12-21T14:00:00Z")

        // 기록한 시각은 서울 2026-12-16(수) 08:00이라 아침 묶음(13~24번)에서 뽑는다.
        private val RECORDED_AT = Instant.parse("2026-12-15T23:00:00Z")

        private val RECOGNITION = MealRecognitionResult(
            inputCategory = MealInputCategory.FOOD_PHOTO,
            name = "불고기 백반",
            foods = listOf(MealFoodRecognitionResult(name = "불고기")),
            model = "gemini-recognition-test",
            promptVersion = "v1",
        )
    }

    /** 확률은 [isRateHit]이면 늘 맞고 아니면 빗나간다. 후보에서는 [index]번째를 고른다. */
    class PickedRandom : Random() {
        var index = 0
        var isRateHit = false
        var callCount = 0

        override fun nextBits(bitCount: Int): Int = 0
        override fun nextInt(until: Int): Int {
            callCount++
            return if (until == 100) (if (isRateHit) 15 else 99) else index.coerceAtMost(until - 1)
        }
    }

    @TestConfiguration
    class FixedPickConfig {
        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(CLAIMED_AT, ZoneOffset.UTC)

        @Bean
        @Primary
        fun pickedRandom() = PickedRandom()
    }

    @MockitoSpyBean
    private lateinit var userCutsceneRepository: UserCutsceneRepository

    private val iconId by lazy {
        iconRepository.save(Icon(name = "cutscene-test", imageUrl = "https://cdn.test/icon.png")).id
    }

    private val workerService = MealAnalysisJobTransactionService(
        mealAnalysisJobRepository = mealAnalysisJobRepository,
        mealRepository = mealRepository,
        mealFoodService = mealFoodService,
        mailService = mailService,
        catRepository = catRepository,
        catService = catService,
        workerProperties = WorkerProperties(enabled = true),
        clock = clock,
    )

    @BeforeTest
    fun resetRandom() {
        random.index = 0
        random.isRateHit = false
        random.callCount = 0
    }

    private fun createUser(): Long {
        val userId = userRepository.save(
            User(provider = AuthProvider.EMAIL, email = "${UUID.randomUUID()}@test.com"),
        ).id
        profileRepository.save(Profile(userId = userId))
        return userId
    }

    /** 실제 매퍼로 v2 식사를 만들어 [status]로 둔다. 음식 줄은 하나다. */
    private fun createMeal(
        userId: Long,
        status: MealStatus,
        recordedAt: Instant = RECORDED_AT,
        outcome: MealRecognitionOutcome = MealRecognitionOutcome.Recognized(RECOGNITION),
    ): Meal {
        val imageKey = "meals/$userId/${UUID.randomUUID()}.jpg"
        val meal = mealRepository.save(CreateMealRequest(imageKey).toEntity(userId, CLAIMED_AT, imageKey, outcome))
        mealFoodRepository.save(MealFood(meal.id, null, 1, "불고기", BigDecimal("1.0")))
        return mealRepository.save(
            meal.apply {
                createdAt = recordedAt
                updateStatus(status)
            },
        )
    }

    private fun claim(meal: Meal) = mealCutsceneService.claimMealCutscene(meal.userId, meal.id)

    private fun getMeal(meal: Meal) = mealRepository.findById(meal.id).orElseThrow()

    private fun getUserCutscenes(userId: Long) = userCutsceneRepository.findAllByUserId(userId)

    private fun submitFoods(meal: Meal, name: String = "불고기") = mealService.updateMealFoodsV2(
        meal.userId,
        meal.id,
        UpdateMealFoodsRequest(
            listOf(MealFoodRequest(getMealFood(meal).id, name, BigDecimal("1.0"))),
        ),
        Language.KO,
    )

    private fun getMealFood(meal: Meal) = mealFoodRepository.findAll().single { it.mealId == meal.id }

    private fun leaseJob(meal: Meal): MealAnalysisJobResult =
        transactionTemplate.execute { workerService.leaseMealAnalysisJobs(100) }.single { it.mealId == meal.id }

    private fun confirmNutrition(meal: Meal, job: MealAnalysisJobResult) = workerService.confirmMealNutrition(
        job,
        mapOf(
            getMealFood(meal).id to ServingNutritionResult(
                ServingNutrition(BigDecimal("350"), BigDecimal("15"), BigDecimal("25"), BigDecimal("20")),
                iconId = iconId,
                portion = BigDecimal("1.0"),
            ),
        ),
        "맛있다냥",
    )

    private fun assertBusinessException(expected: ErrorCode, block: () -> Unit) {
        assertEquals(expected, assertFailsWith<BusinessException>(block = block).errorCode)
    }

    private fun assertNotClaimable(meal: Meal) {
        assertFalse(getMeal(meal).canClaimCutscene)
        assertBusinessException(CutsceneErrorCode.CUTSCENE_NOT_CLAIMABLE) { claim(meal) }
        assertNull(getMeal(meal).cutsceneId)
        assertTrue(getUserCutscenes(meal.userId).isEmpty())
    }

    @Test
    fun `계산이 끝난 식사로 받으면 식사와 도감에 남고 다시 받으면 뽑지 않고 같은 응답을 준다`() {
        val meal = createMeal(createUser(), MealStatus.COMPLETED)
        assertTrue(getMeal(meal).canClaimCutscene)

        val first = claim(meal)
        val pickCount = random.callCount
        random.index = 5
        val again = claim(meal)

        assertEquals(13L to "MORNING", first.cutsceneId to first.bundleId)
        assertTrue(first.isFirst)
        assertEquals(first, again)
        assertEquals(pickCount, random.callCount)
        assertEquals(13L, getMeal(meal).cutsceneId)
        assertFalse(getMeal(meal).canClaimCutscene)
        val saved = getUserCutscenes(meal.userId).single()
        assertEquals(Triple(13L, meal.id, CLAIMED_AT), Triple(saved.cutsceneId, saved.firstMealId, saved.firstMetAt))
    }

    @Test
    fun `묶음을 채운 식사와 그 앞 식사를 다시 받아도 그때의 진행 수를 준다`() {
        val userId = createUser()
        userCutsceneRepository.saveAll((13L..22L).map { UserCutscene(userId, it, RECORDED_AT, null) })
        val (mealA, mealB) = List(2) { createMeal(userId, MealStatus.COMPLETED) }
        random.index = 10
        val a = claim(mealA)
        random.index = 11
        val b = claim(mealB)

        assertEquals(
            listOf(11 to false, 12 to true),
            listOf(a, b).map {
                it.bundleCollectedCount to it.isBundleCompleted
            },
        )
        assertEquals(listOf(a, b), listOf(claim(mealA), claim(mealB)))
    }

    @Test
    fun `이미 가진 컷신을 받은 식사는 다시 받아도 처음이 아니고 모은 수는 지금 값이다`() {
        val userId = createUser()
        // 튜토리얼처럼 처음 만난 식사가 없는 행이다.
        userCutsceneRepository.save(UserCutscene(userId, 13L, RECORDED_AT, null))
        val meal = createMeal(userId, MealStatus.COMPLETED)

        val first = claim(meal)
        userCutsceneRepository.save(UserCutscene(userId, 1L, RECORDED_AT, null))
        val again = claim(meal)

        assertEquals(13L to 13L, first.cutsceneId to again.cutsceneId)
        assertFalse(first.isFirst || again.isFirst)
        assertEquals(1 to 2, first.collectedCount to again.collectedCount)
        assertEquals(2, getUserCutscenes(userId).size)
    }

    @Test
    fun `음식 목록을 보내도 컷신은 뽑지 않고 이어서 받으면 분석 작업이 그대로 남아 계산이 끝난다`() {
        val meal = createMeal(createUser(), MealStatus.CONFIRMING)
        assertNotClaimable(meal)

        assertEquals(MealStatus.WAITING, submitFoods(meal).status)
        assertNull(getMeal(meal).cutsceneId)
        assertTrue(getUserCutscenes(meal.userId).isEmpty())
        assertEquals(0, random.callCount)
        // 응답이 끊겨 다시 보내면 거절되지만 컷신은 아직 받을 수 있다.
        assertBusinessException(MealErrorCode.MEAL_FOODS_NOT_UPDATABLE) { submitFoods(meal) }

        assertTrue(claim(meal).isFirst)
        assertEquals(1, mealAnalysisJobRepository.findAll().count { it.mealId == meal.id })

        val job = leaseJob(meal)
        transactionTemplate.execute { confirmNutrition(meal, job) }
        val completed = getMeal(meal)
        assertEquals(
            Triple(MealStatus.COMPLETED, 350, 13L),
            Triple(completed.status, completed.calory, completed.cutsceneId),
        )
    }

    @Test
    fun `계산 확정과 받기가 겹쳐도 영양과 컷신이 모두 남는다`() {
        listOf(true, false).forEach { isWorkerFirst ->
            val meal = createMeal(createUser(), MealStatus.CONFIRMING)
            submitFoods(meal)
            val job = leaseJob(meal)
            assertEquals(MealStatus.ANALYZING, getMeal(meal).status)

            val confirm = { transactionTemplate.execute { confirmNutrition(meal, job) } }
            val claimCutscene = { claim(meal) }
            val (lead, follow) = if (isWorkerFirst) confirm to claimCutscene else claimCutscene to confirm
            val executor = Executors.newSingleThreadExecutor()
            try {
                transactionTemplate.execute {
                    lead()
                    executor.submit(Callable { follow() }).also {
                        Thread.sleep(500)
                        assertFalse(it.isDone)
                    }
                }!!.get(10, TimeUnit.SECONDS)
            } finally {
                executor.shutdown()
            }

            val saved = getMeal(meal)
            assertEquals(Triple(MealStatus.COMPLETED, 350, 13L), Triple(saved.status, saved.calory, saved.cutsceneId))
        }
    }

    /**
     * 받기와 음식 목록 보내기는 모두 프로필 → 식사 순으로 잠가야 한다. 한쪽이 식사부터 잠그면 서로를 기다린다.
     *
     * 프로필을 미리 잠가 두 요청을 정한 순서로 세운 뒤 놓는다. 뒤에 선 요청이 식사를 이미 쥐고 있으면 앞선 요청이 그 식사를
     * 기다리게 되어 매번 교착이 난다. 어느 쪽 순서가 바뀌어도 잡도록 두 요청을 번갈아 앞에 세운다.
     */
    @Test
    fun `음식 목록 보내기와 받기가 같은 식사에서 겹쳐도 교착 없이 둘 다 끝난다`() {
        listOf(true, false).forEach { isSubmitFirst ->
            val meal = createMeal(createUser(), MealStatus.COMPLETED)
            val submit = { submitFoods(meal, name = "제육볶음") }
            val claimCutscene = { claim(meal) }
            val requests = if (isSubmitFirst) listOf(submit, claimCutscene) else listOf(claimCutscene, submit)
            val executor = Executors.newFixedThreadPool(requests.size)
            val failures = try {
                transactionTemplate.execute {
                    profileRepository.findProfileWithLockByUserId(meal.userId)
                    requests.mapIndexed { index, request ->
                        executor.submit(Callable { runCatching { request() } })
                            .also { awaitProfileLockWaits(index + 1) }
                    }
                }.mapNotNull { it.get(30, TimeUnit.SECONDS).exceptionOrNull() }
            } finally {
                executor.shutdown()
            }

            assertEquals(emptyList(), failures, "음식 목록 보내기가 먼저: $isSubmitFirst")
            val saved = getMeal(meal)
            assertEquals(MealStatus.WAITING to 13L, saved.status to saved.cutsceneId)
            assertEquals("제육볶음", getMealFood(meal).name)
            assertEquals(1, mealAnalysisJobRepository.findAll().count { it.mealId == meal.id })
            assertEquals(listOf(13L to meal.id), getUserCutscenes(meal.userId).map { it.cutsceneId to it.firstMealId })
        }
    }

    /** 프로필 행을 기다리는 잠금이 [expected]개가 될 때까지 기다린다. performance_schema 권한이 필요해 root로 읽는다. */
    private fun awaitProfileLockWaits(expected: Int) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        DriverManager.getConnection(mysql.jdbcUrl, "root", mysql.password).use { connection ->
            connection.prepareStatement(
                "SELECT COUNT(*) FROM performance_schema.data_locks WHERE OBJECT_NAME = 'profiles' AND LOCK_STATUS = 'WAITING'",
            ).use { statement ->
                while (true) {
                    val count = statement.executeQuery().use {
                        it.next()
                        it.getInt(1)
                    }
                    if (count == expected) return
                    check(System.nanoTime() < deadline) { "프로필 잠금을 기다리는 요청이 ${expected}개여야 하는데 ${count}개입니다" }
                    Thread.sleep(20)
                }
            }
        }
    }

    @Test
    fun `도감 저장이 실패하면 음식 목록과 분석 작업은 그대로이고 다시 받을 수 있다`() {
        val meal = createMeal(createUser(), MealStatus.CONFIRMING)
        submitFoods(meal)
        Mockito.doThrow(DataIntegrityViolationException("저장 실패")).`when`(userCutsceneRepository)
            .save(
                ArgumentMatchers.argThat<UserCutscene> { it?.userId == meal.userId }
                    ?: UserCutscene(0, 0, CLAIMED_AT, null),
            )

        assertFailsWith<DataIntegrityViolationException> { claim(meal) }

        assertNull(getMeal(meal).cutsceneId)
        assertEquals(MealStatus.WAITING, getMeal(meal).status)
        assertEquals("불고기", getMealFood(meal).name)
        assertEquals(1, mealAnalysisJobRepository.findAll().count { it.mealId == meal.id })

        Mockito.reset(userCutsceneRepository)
        assertTrue(claim(meal).isFirst)
    }

    @Test
    fun `받은 식사는 실패하고 재분석해 다시 보내도 처음 컷신만 준다`() {
        val meal = createMeal(createUser(), MealStatus.CONFIRMING)
        submitFoods(meal)
        val first = claim(meal)
        random.index = 7

        fun assertSameCutscene(status: MealStatus) {
            assertEquals(status, getMeal(meal).status)
            assertFalse(getMeal(meal).canClaimCutscene)
            assertEquals(first, claim(meal))
        }

        val job = leaseJob(meal)
        transactionTemplate.execute { workerService.failMealAnalysis(job) }
        assertSameCutscene(MealStatus.FAILED)
        mealService.retryNutritionAnalysisV2(meal.userId, meal.id, Language.KO)
        assertSameCutscene(MealStatus.RECOGNIZING)
        confirmRecognition(meal)
        assertSameCutscene(MealStatus.CONFIRMING)
        submitFoods(meal)
        assertSameCutscene(MealStatus.WAITING)
        assertEquals(1, getUserCutscenes(meal.userId).size)
    }

    private fun confirmRecognition(meal: Meal) {
        val job = leaseJob(meal)
        transactionTemplate.execute {
            workerService.confirmMealRecognition(
                job,
                RECOGNITION,
                Duration.ZERO,
                RewardBoxResult(RewardBoxCategory.GOLD, 412),
                CLAIMED_AT.plus(Duration.ofDays(7)),
            )
        }
    }

    @Test
    fun `음식이 아니라고 실패한 식사도 재분석해 음식 목록을 보내면 받을 수 있다`() {
        val meal = createMeal(createUser(), MealStatus.FAILED, outcome = MealRecognitionOutcome.NotFood)
        assertNotClaimable(meal)

        mealService.retryNutritionAnalysisV2(meal.userId, meal.id, Language.KO)
        assertNotClaimable(meal)
        confirmRecognition(meal)
        submitFoods(meal)

        assertTrue(claim(meal).isFirst)
    }

    @Test
    fun `계산이 끝난 식사의 음식을 고치기만 하면 뽑지 않고 계속 받을 수 있다`() {
        val meal = createMeal(createUser(), MealStatus.CONFIRMING)
        submitFoods(meal)
        val job = leaseJob(meal)
        transactionTemplate.execute { confirmNutrition(meal, job) }

        submitFoods(meal, name = "제육볶음")
        val secondJob = leaseJob(meal)
        transactionTemplate.execute { confirmNutrition(meal, secondJob) }
        mealService.updateMealFoodV2(
            meal.userId,
            meal.id,
            getMealFood(meal).id,
            UpdateMealFoodRequest(portion = BigDecimal("2.0")),
            Language.KO,
        )

        assertNull(getMeal(meal).cutsceneId)
        assertEquals(0, random.callCount)
        assertTrue(getMeal(meal).canClaimCutscene)
    }

    @Test
    fun `금요일 밤에 기록한 식사를 월요일에 받으면 금요일 규칙으로 뽑는다`() {
        // 서울 2026-12-18(금) 23:50. 확률 15는 희귀(10)는 빗나가고 요일(20)은 맞는다.
        random.isRateHit = true
        val meal = createMeal(createUser(), MealStatus.COMPLETED, Instant.parse("2026-12-18T14:50:00Z"))
        assertEquals(58L, claim(meal).cutsceneId)

        random.isRateHit = false
        val lateNightMeal = createMeal(createUser(), MealStatus.COMPLETED, Instant.parse("2026-12-18T14:50:00Z"))
        assertEquals("LATE_NIGHT", claim(lateNightMeal).bundleId)
    }

    @Test
    fun `받을 수 없는 상태의 식사는 거절하고 아무것도 저장하지 않는다`() {
        val statuses = MealStatus.entries - setOf(MealStatus.WAITING, MealStatus.ANALYZING, MealStatus.COMPLETED)
        statuses.forEach { assertNotClaimable(createMeal(createUser(), it)) }
    }

    @Test
    fun `v1 식사와 배포 전에 기록한 식사는 계산이 끝나도 받을 수 없다`() {
        val userId = createUser()
        val v1ImageKey = "meals/$userId/${UUID.randomUUID()}.jpg"
        val v1Meal = mealRepository.save(CreateMealRequest(v1ImageKey).toEntity(userId, CLAIMED_AT, v1ImageKey))
        assertNotClaimable(v1Meal)

        val oldMeal = mealRepository.save(
            Meal(
                status = MealStatus.FAILED,
                imageKey = "meals/$userId/${UUID.randomUUID()}.jpg",
                mealAt = CLAIMED_AT,
                userId = userId,
                analysisVersion = MealAnalysisVersion.V2,
            ),
        )
        mealService.retryNutritionAnalysisV2(userId, oldMeal.id, Language.KO)
        confirmRecognition(oldMeal)
        submitFoods(oldMeal)
        assertNotClaimable(oldMeal)
        val job = leaseJob(oldMeal)
        transactionTemplate.execute { confirmNutrition(oldMeal, job) }
        assertEquals(MealStatus.COMPLETED, getMeal(oldMeal).status)
        assertNotClaimable(oldMeal)
    }

    @Test
    fun `남의 식사와 없는 식사, 지운 식사로는 받을 수 없다`() {
        val meal = createMeal(createUser(), MealStatus.COMPLETED)
        val otherUserId = createUser()
        assertBusinessException(AuthErrorCode.FORBIDDEN) {
            mealCutsceneService.claimMealCutscene(otherUserId, meal.id)
        }
        assertBusinessException(MealErrorCode.MEAL_NOT_FOUND) {
            mealCutsceneService.claimMealCutscene(otherUserId, Long.MAX_VALUE)
        }
        val claimedMeal = createMeal(meal.userId, MealStatus.COMPLETED).also { claim(it) }
        listOf(meal, claimedMeal).forEach {
            mealRepository.save(getMeal(it).apply { updateDeletedAt(CLAIMED_AT) })
            assertBusinessException(MealErrorCode.MEAL_NOT_FOUND) { claim(it) }
        }

        assertNull(getMeal(meal).cutsceneId)
        assertTrue(getUserCutscenes(otherUserId).isEmpty())
        assertEquals(1, getUserCutscenes(meal.userId).size)
    }

    /** 실제 토큰으로 받기 API를 HTTP로 부른다. */
    private fun postClaim(userId: Long, mealId: Long) = mockMvc.post("/api/v2/meals/$mealId/cutscene") {
        header("Authorization", "Bearer ${jwtService.createTokenPair(userId).first}")
    }

    private fun assertRejected(userId: Long, mealId: Long, expectedStatus: Int, code: String) {
        postClaim(userId, mealId).andExpect {
            status { isEqualTo(expectedStatus) }
            jsonPath("$.code") { value(code) }
        }
    }

    @Test
    fun `받기 API는 감싸지 않은 8칸을 주고 다시 불러도 같은 본문을 준다`() {
        val meal = createMeal(createUser(), MealStatus.WAITING)
        val expected = """
            {"cutsceneId": 13, "bundleId": "MORNING", "isFirst": true, "isBundleCompleted": false,
             "bundleCollectedCount": 1, "bundleTotalCount": 12, "collectedCount": 1, "totalCount": 59}
        """

        repeat(2) {
            postClaim(meal.userId, meal.id).andExpect {
                status { isOk() }
                content { json(expected, JsonCompareMode.STRICT) }
            }
        }

        assertEquals(1, getUserCutscenes(meal.userId).size)
    }

    @Test
    fun `받기 API는 거절하는 까닭마다 정한 상태 코드와 오류 코드를 준다`() {
        val userId = createUser()
        val meal = createMeal(userId, MealStatus.COMPLETED)

        assertRejected(createUser(), meal.id, 403, "api.auth.forbidden")
        assertRejected(userId, Long.MAX_VALUE, 404, "api.meal.notFound")
        assertRejected(userId, createMeal(userId, MealStatus.CONFIRMING).id, 409, "api.cutscene.notClaimable")
        // 앞 요청이 프로필 행을 놓지 않으면 잠금 대기 시간을 넘겨 409로 끝난다.
        val executor = Executors.newSingleThreadExecutor()
        try {
            transactionTemplate.executeWithoutResult {
                profileRepository.findProfileWithLockByUserId(userId)
                executor.submit { assertRejected(userId, meal.id, 409, "api.common.requestConflict") }
                    .get(30, TimeUnit.SECONDS)
            }
        } finally {
            executor.shutdown()
        }

        assertNull(getMeal(meal).cutsceneId)
        assertTrue(getUserCutscenes(userId).isEmpty())
        mockMvc.post("/api/v2/meals/${meal.id}/cutscene").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `음식 한 줄을 지워도 뽑지 않고 계속 받을 수 있다`() {
        val meal = createMeal(createUser(), MealStatus.CONFIRMING)
        submitFoods(meal)
        val job = leaseJob(meal)
        transactionTemplate.execute { confirmNutrition(meal, job) }
        val added = mealFoodRepository.save(MealFood(meal.id, null, 2, "김치", BigDecimal("1.0")))

        mealService.deleteMealFoodV2(meal.userId, meal.id, added.id, Language.KO)

        assertEquals("불고기", getMealFood(meal).name)
        assertEquals(MealStatus.COMPLETED, getMeal(meal).status)
        assertNull(getMeal(meal).cutsceneId)
        assertEquals(0, random.callCount)
        assertTrue(getUserCutscenes(meal.userId).isEmpty())
        assertTrue(getMeal(meal).canClaimCutscene)
    }

    @Test
    fun `상세 응답과 받기의 판단이 같다`() {
        val meal = createMeal(createUser(), MealStatus.COMPLETED)
        assertTrue(assertNotNull(getMeal(meal)).toMealV2Response("url", true, emptyList()).canClaimCutscene)

        claim(meal)

        assertFalse(getMeal(meal).toMealV2Response("url", true, emptyList()).canClaimCutscene)
    }
}
