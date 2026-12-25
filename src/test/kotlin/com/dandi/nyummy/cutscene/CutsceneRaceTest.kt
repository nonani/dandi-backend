package com.dandi.nyummy.cutscene

import com.dandi.nyummy.auth.enum.AuthProvider
import com.dandi.nyummy.cutscene.dto.MealCutsceneResponse
import com.dandi.nyummy.cutscene.repository.UserCutsceneRepository
import com.dandi.nyummy.language.enum.Language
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
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Tag
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.mysql.MySQLContainer
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 컷신 받기와 튜토리얼을 실제 MySQL에서 동시에 여러 번 부딪혀, 실패·교착이 없고 진행 수가 저장된 행과 맞는지 센다.
 * 컷신은 실제 확률로 뽑아 요청마다 id가 다르다. `./gradlew raceTest --tests '*CutsceneRaceTest' -PraceRounds=300`으로 돌린다.
 */
@Tag("race")
@Testcontainers
@SpringBootTest
@ActiveProfiles("test")
class CutsceneRaceTest @Autowired constructor(
    private val mealService: MealService,
    private val mealCutsceneService: MealCutsceneService,
    private val mealProperties: MealProperties,
    private val userRepository: UserRepository,
    private val profileRepository: ProfileRepository,
    private val mealRepository: MealRepository,
    private val userCutsceneRepository: UserCutsceneRepository,
    private val jdbcTemplate: JdbcTemplate,
) {
    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val mysql = MySQLContainer("mysql:8.4.9")
            .withDatabaseName("nyummy_test")
            .withUsername("test")
            .withPassword("test")

        private const val MAX_THREADS = 16

        // 서울 2026-12-16(수) 16:00. 평소 묶음 12편과 희귀 6편에서 뽑는다.
        private val NOW = Instant.parse("2026-12-16T07:00:00Z")
        private val pool = Executors.newFixedThreadPool(MAX_THREADS)

        @AfterAll
        @JvmStatic
        fun shutdownPool() {
            pool.shutdownNow()
        }
    }

    @TestConfiguration
    class FixedClockConfig {
        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)
    }

    private val rounds = System.getProperty("raceRounds")?.toInt() ?: 200

    @BeforeTest
    fun createTutorialItems() {
        mealProperties.tutorialRewardBox.itemIds.forEach {
            jdbcTemplate.update("INSERT IGNORE INTO items (id, name) VALUES (?, ?)", it, "아이템 $it")
        }
    }

    private fun createUser(): Long {
        val userId = userRepository.save(
            User(provider = AuthProvider.EMAIL, email = "${UUID.randomUUID()}@test.com"),
        ).id
        profileRepository.save(Profile(userId = userId))
        return userId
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
    ).let { meal -> mealRepository.save(meal.apply { createdAt = NOW }).id }

    private fun claimCutscene(userId: Long, mealId: Long): MealCutsceneResponse =
        mealCutsceneService.claimMealCutscene(userId, mealId)

    private fun <T> runConcurrently(blocks: List<() -> T>): List<Result<T>> {
        val barrier = CyclicBarrier(blocks.size)
        return blocks.map { block ->
            pool.submit(
                Callable {
                    barrier.await()
                    runCatching(block)
                },
            )
        }.map { it.get(60, TimeUnit.SECONDS) }
    }

    /** 서버 전체의 교착 횟수. PROCESS 권한이 필요해 root로 읽는다. */
    private fun countDeadlocks(): Long =
        DriverManager.getConnection(mysql.jdbcUrl, "root", mysql.password).use { connection ->
            connection.createStatement().executeQuery(
                "SELECT COUNT FROM information_schema.INNODB_METRICS WHERE NAME = 'lock_deadlocks' AND STATUS = 'enabled'",
            ).use {
                check(it.next()) { "lock_deadlocks 지표가 꺼져 있습니다" }
                it.getLong(1)
            }
        }

    /** [runRound]를 [rounds]번 돌려 실패와 교착이 하나도 없는지 확인한다. */
    private fun assertNoFailure(name: String, runRound: () -> List<Result<*>>) {
        val deadlocksBefore = countDeadlocks()
        val results = (1..rounds).flatMap { runRound() }
        val failures = results.mapNotNull { it.exceptionOrNull() }
        val deadlocks = countDeadlocks() - deadlocksBefore

        println(
            "RACE_SUMMARY $name rounds=$rounds requests=${results.size} failures=${failures.size} deadlocks=$deadlocks",
        )
        assertEquals(0, failures.size, failures.groupingBy { it.toString().take(200) }.eachCount().toString())
        assertEquals(0L, deadlocks)
    }

    /** 처음 만난 응답 수는 저장된 행 수와 같고, 그 응답들의 진행 수는 1부터 빈틈없이 이어진다. */
    private fun assertCollectedCounts(userId: Long, results: List<Result<MealCutsceneResponse>>) {
        val rowCount = userCutsceneRepository.findAllByUserId(userId).size
        val firsts = results.mapNotNull { it.getOrNull() }.filter { it.isFirst }
        assertEquals((1..rowCount).toList(), firsts.map { it.collectedCount }.sorted())
    }

    private fun assertSameUserRace(mealCount: Int) = assertNoFailure("같은 사용자 받기 ${mealCount}건") {
        val userId = createUser()
        val mealIds = List(mealCount) { createClaimableMeal(userId) }
        runConcurrently(mealIds.map { mealId -> { claimCutscene(userId, mealId) } })
            .also { assertCollectedCounts(userId, it) }
    }

    @Test
    fun `같은 사용자의 식사 두 건으로 동시에 받아도 실패가 없고 진행 수가 이어진다`() = assertSameUserRace(2)

    @Test
    fun `같은 사용자의 식사 네 건으로 동시에 받아도 실패가 없고 진행 수가 이어진다`() = assertSameUserRace(4)

    @Test
    fun `같은 식사에 받기 여덟 개가 동시에 와도 한 번만 뽑고 모두 같은 응답이다`() = assertNoFailure("같은 식사 받기 8건") {
        val userId = createUser()
        val mealId = createClaimableMeal(userId)
        runConcurrently(List(8) { { claimCutscene(userId, mealId) } }).also { results ->
            assertEquals(1, results.map { it.getOrNull() }.distinct().size)
            assertEquals(1, userCutsceneRepository.findAllByUserId(userId).size)
        }
    }

    @Test
    fun `같은 사용자의 받기와 튜토리얼이 겹쳐도 실패가 없고 1번이 남는다`() = assertNoFailure("받기와 튜토리얼") {
        val userId = createUser()
        val mealId = createClaimableMeal(userId)
        val results = runConcurrently<Any>(
            listOf({ claimCutscene(userId, mealId) }, { mealService.createTutorialMeal(userId, Language.KO) }),
        )
        val cutsceneIds = userCutsceneRepository.findAllByUserId(userId).map { it.cutsceneId }
        val claimed = results.first().getOrNull() as MealCutsceneResponse?
        assertEquals(setOfNotNull(1L, claimed?.cutsceneId), cutsceneIds.toSet())
        results
    }

    @Test
    fun `서로 다른 사용자 열여섯 명이 동시에 받아도 실패가 없다`() {
        // 같은 사용자들로 이어 돌려, 도감이 차면서 이미 가진 컷신을 뽑는 받기가 섞이게 한다.
        val userIds = List(MAX_THREADS) { createUser() }
        assertNoFailure("서로 다른 사용자 $MAX_THREADS 명") {
            val requests = userIds.map { userId ->
                val mealId = createClaimableMeal(userId)
                val block = { claimCutscene(userId, mealId) }
                block
            }
            runConcurrently(requests)
        }
    }
}
