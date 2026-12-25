package com.dandi.nyummy.cutscene

import com.dandi.nyummy.auth.enum.AuthProvider
import com.dandi.nyummy.cutscene.entity.CutsceneBundleReward
import com.dandi.nyummy.cutscene.entity.UserCutscene
import com.dandi.nyummy.cutscene.repository.CutsceneBundleRepository
import com.dandi.nyummy.cutscene.repository.CutsceneBundleRewardRepository
import com.dandi.nyummy.cutscene.repository.CutsceneRepository
import com.dandi.nyummy.cutscene.repository.UserCutsceneRepository
import com.dandi.nyummy.user.entity.User
import com.dandi.nyummy.user.repository.UserRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.mysql.MySQLContainer
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** V0.64의 문구와 V0.65의 도감 테이블을 실제 MySQL에서 확인한다. */
@Testcontainers
@SpringBootTest
@ActiveProfiles("test")
class CutsceneCollectionSchemaIntegrationTest @Autowired constructor(
    private val cutsceneRepository: CutsceneRepository,
    private val cutsceneBundleRepository: CutsceneBundleRepository,
    private val userCutsceneRepository: UserCutsceneRepository,
    private val cutsceneBundleRewardRepository: CutsceneBundleRewardRepository,
    private val userRepository: UserRepository,
    private val transactionTemplate: TransactionTemplate,
) {
    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val mysql = MySQLContainer(
            "mysql:8.4.9",
        ).withDatabaseName("nyummy_test").withUsername("test").withPassword("test")

        private val NOW = Instant.parse("2026-12-15T03:00:00Z")
    }

    @Test
    fun `59편 모두 일본어·영어 이름이 있다`() {
        val cutscenes = cutsceneRepository.findAll()

        assertEquals(59, cutscenes.size)
        cutscenes.forEach {
            assertEquals(setOf("ja", "en"), it.nameTranslations.keys, "id ${it.id}")
            assertTrue(it.nameTranslations.values.all(String::isNotBlank), "id ${it.id}")
        }
        val critic = cutscenes.single { it.id == 4L }
        assertEquals("미식 평론가", critic.name)
        assertEquals(mapOf("ja" to "グルメ評論家", "en" to "Food Critic"), critic.nameTranslations)
    }

    @Test
    fun `묶음 7개 모두 안내 글과 번역이 있다`() {
        val bundles = cutsceneBundleRepository.findAll()

        assertEquals(7, bundles.size)
        bundles.forEach {
            assertTrue(it.lockedDescription.isNotBlank(), it.id)
            assertEquals(setOf("ja", "en"), it.lockedDescriptionTranslations.keys, it.id)
        }
        assertEquals(
            mapOf(
                "EVERYDAY" to "오전 11시부터 밤 9시 사이에 기록하면 만날 수 있어요.",
                "MORNING" to "오전 5시부터 11시 사이에 기록하면 만날 수 있어요.",
                "LUNCH" to "오전 11시부터 오후 3시 사이에 기록하면 만날 수 있어요.",
                "DINNER" to "오후 5시부터 밤 9시 사이에 기록하면 만날 수 있어요.",
                "LATE_NIGHT" to "밤 9시부터 새벽 5시 사이에 기록하면 만날 수 있어요.",
                "RARE" to "식사를 기록하다 보면 아주 가끔 만나요.",
                "WEEKDAY" to "주말 오전 9시~오후 2시, 또는 월·금요일에 기록하면 만날 수 있어요.",
            ),
            bundles.associate { it.id to it.lockedDescription },
        )
    }

    @Test
    fun `같은 사용자가 같은 컷신을 두 번 저장하면 막힌다`() {
        val userId = createUser()
        userCutsceneRepository.saveAndFlush(UserCutscene(userId, 4L, NOW, 1L))

        assertFailsWith<DataIntegrityViolationException> {
            userCutsceneRepository.saveAndFlush(UserCutscene(userId, 4L, NOW, 2L))
        }
        assertEquals(1, userCutsceneRepository.findAllByUserId(userId).size)
    }

    @Test
    fun `같은 사용자가 같은 묶음 보상을 두 번 저장하면 막힌다`() {
        val userId = createUser()
        cutsceneBundleRewardRepository.saveAndFlush(CutsceneBundleReward(userId, "EVERYDAY", 100, NOW))

        assertFailsWith<DataIntegrityViolationException> {
            cutsceneBundleRewardRepository.saveAndFlush(CutsceneBundleReward(userId, "EVERYDAY", 100, NOW))
        }
    }

    @Test
    fun `없는 컷신이나 묶음은 저장되지 않는다`() {
        val userId = createUser()

        assertFailsWith<DataIntegrityViolationException> {
            userCutsceneRepository.saveAndFlush(UserCutscene(userId, 999L, NOW, 1L))
        }
        assertFailsWith<DataIntegrityViolationException> {
            cutsceneBundleRewardRepository.saveAndFlush(CutsceneBundleReward(userId, "NOPE", 100, NOW))
        }
    }

    @Test
    fun `탈퇴용 삭제는 그 사용자의 행만 지운다`() {
        val userId = createUser()
        val otherUserId = createUser()
        userCutsceneRepository.saveAll(listOf(UserCutscene(userId, 1L, NOW, 1L), UserCutscene(userId, 2L, NOW, 1L)))
        userCutsceneRepository.save(UserCutscene(otherUserId, 1L, NOW, 2L))
        cutsceneBundleRewardRepository.save(CutsceneBundleReward(userId, "EVERYDAY", 100, NOW))
        cutsceneBundleRewardRepository.save(CutsceneBundleReward(otherUserId, "EVERYDAY", 100, NOW))

        val deleted = transactionTemplate.execute {
            userCutsceneRepository.deleteByUserId(userId) to cutsceneBundleRewardRepository.deleteByUserId(userId)
        }

        assertEquals(2 to 1, deleted)
        assertEquals(0, userCutsceneRepository.findAllByUserId(userId).size)
        assertEquals(0, cutsceneBundleRewardRepository.findAllByUserId(userId).size)
        assertEquals(1, userCutsceneRepository.findAllByUserId(otherUserId).size)
        assertEquals(1, cutsceneBundleRewardRepository.findAllByUserId(otherUserId).size)
    }

    private fun createUser(): Long =
        userRepository.save(User(provider = AuthProvider.EMAIL, email = "${UUID.randomUUID()}@test.com")).id
}
