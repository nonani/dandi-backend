package com.dandi.nyummy.cutscene.service

import com.dandi.nyummy.auth.enum.AuthProvider
import com.dandi.nyummy.coin.entity.Coin
import com.dandi.nyummy.coin.enum.CoinHistoryCategory
import com.dandi.nyummy.coin.repository.CoinHistoryRepository
import com.dandi.nyummy.coin.repository.CoinRepository
import com.dandi.nyummy.cutscene.enum.Cutscene
import com.dandi.nyummy.cutscene.enum.CutsceneBundle
import com.dandi.nyummy.cutscene.repository.CutsceneBundleRewardRepository
import com.dandi.nyummy.cutscene.repository.UserCutsceneRepository
import com.dandi.nyummy.header.CommonHeader
import com.dandi.nyummy.user.entity.User
import com.dandi.nyummy.user.repository.UserRepository
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.mysql.MySQLContainer
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 도감 기록이 실제 DB에서 어떻게 남는지 확인한다.
 * 같은 컷신의 INSERT IGNORE와 동시에 들어온 보상 요청의 중복 지급 방지는 mock으로 볼 수 없다.
 */
@Testcontainers
@SpringBootTest
@ActiveProfiles("test")
class CutsceneServiceIntegrationTest @Autowired constructor(
    private val cutsceneService: CutsceneService,
    private val userRepository: UserRepository,
    private val coinRepository: CoinRepository,
    private val coinHistoryRepository: CoinHistoryRepository,
    private val userCutsceneRepository: UserCutsceneRepository,
    private val cutsceneBundleRewardRepository: CutsceneBundleRewardRepository,
    transactionManager: PlatformTransactionManager,
) {
    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val mysql = MySQLContainer("mysql:8.4.9")
            .withDatabaseName("nyummy_test")
            .withUsername("test")
            .withPassword("test")

        // 설정의 최소 버전(9.9.9)과 같은 Android 앱
        private val CUTSCENE_APP_HEADER = CommonHeader("9.9.9", null, "Android 14", null, null, "Asia/Seoul")
        private val OLD_APP_HEADER = CommonHeader("2.2.3", null, "Android 14", null, null, "Asia/Seoul")
    }

    private val transactionTemplate = TransactionTemplate(transactionManager)

    private fun createUserId(email: String): Long {
        val userId = userRepository.save(User(provider = AuthProvider.EMAIL, email = email)).id
        coinRepository.save(Coin(userId))
        return userId
    }

    private fun createUserCutscenes(userId: Long, cutscenes: List<Cutscene>) {
        transactionTemplate.executeWithoutResult {
            cutscenes.forEach { userCutsceneRepository.createUserCutscene(userId, it.name, Instant.now(), null) }
        }
    }

    @Test
    fun `같은 컷신을 두 번 넣으면 처음 것만 남고 두 번째는 0행이다`() {
        val userId = createUserId("cutscene-twice@test.com")
        val firstMetAt = Instant.parse("2026-12-01T00:00:00Z")

        val counts = transactionTemplate.execute {
            listOf(
                userCutsceneRepository.createUserCutscene(userId, "TIYOT", firstMetAt, 1L),
                userCutsceneRepository.createUserCutscene(userId, "TIYOT", Instant.parse("2026-12-02T00:00:00Z"), 2L),
            )
        }

        assertEquals(listOf(1, 0), counts)
        val saved = userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId).single()
        assertEquals(firstMetAt, saved.firstMetAt)
        assertEquals(1L, saved.firstMealId)
    }

    @Test
    fun `도감 앱의 식사는 컷신을 저장하고 옛 앱의 식사는 저장하지 않는다`() {
        val userId = createUserId("cutscene-version@test.com")

        val old = transactionTemplate.execute { cutsceneService.createMealCutscene(userId, 1L, OLD_APP_HEADER) }
        assertNull(old)
        assertTrue(userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId).isEmpty())

        val response = transactionTemplate.execute {
            cutsceneService.createMealCutscene(userId, 2L, CUTSCENE_APP_HEADER)
        }
        assertNotNull(response)
        assertTrue(response.isFirst)
        val saved = userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId).single()
        assertEquals(response.cutsceneId, saved.cutscene)
        assertEquals(2L, saved.firstMealId)
        assertTrue(cutsceneService.getCutsceneCollection(userId).hasNew)
    }

    @Test
    fun `보상 요청이 동시에 여러 번 와도 코인은 한 번만 준다`() {
        val userId = createUserId("cutscene-reward@test.com")
        createUserCutscenes(userId, Cutscene.getCutscenes(CutsceneBundle.WEEKDAY))

        val failures = runConcurrently(5) { cutsceneService.claimBundleReward(userId, "WEEKDAY") }

        assertTrue(failures.isEmpty(), "실패: $failures")
        assertEquals(1, cutsceneBundleRewardRepository.findAllByUserId(userId).size)
        assertEquals(50, coinRepository.findByUserId(userId)?.balance)
        assertTrue(coinHistoryRepository.existsByUserIdAndCategory(userId, CoinHistoryCategory.CUTSCENE_BUNDLE_REWARD))
        val response = cutsceneService.claimBundleReward(userId, "WEEKDAY")
        assertEquals(50, response.balance)
    }

    /** [count]개의 스레드가 같은 순간에 [action]을 실행하게 하고, 실패한 것의 예외를 돌려준다. */
    private fun runConcurrently(count: Int, action: () -> Unit): List<Throwable> {
        val startGate = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(count)
        val futures = (0 until count).map {
            executor.submit<Result<Unit>> {
                startGate.await()
                runCatching { action() }
            }
        }
        startGate.countDown()
        val results = futures.map { it.get(30, TimeUnit.SECONDS) }
        executor.shutdown()

        return results.mapNotNull { it.exceptionOrNull() }
    }
}
