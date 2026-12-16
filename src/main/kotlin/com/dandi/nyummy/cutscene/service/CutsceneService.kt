package com.dandi.nyummy.cutscene.service

import com.dandi.nyummy.cutscene.calculator.pickCutscene
import com.dandi.nyummy.cutscene.dto.MealCutsceneResponse
import com.dandi.nyummy.cutscene.repository.UserCutsceneRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * 식사를 접수할 때 재생할 컷신을 서버가 뽑는다.
 */
@Service
class CutsceneService(
    private val cutsceneBundleService: CutsceneBundleService,
    private val userCutsceneRepository: UserCutsceneRepository,
    private val clock: Clock,
    private val random: Random,
) {
    companion object {
        private val logger = LoggerFactory.getLogger(CutsceneService::class.java)
        private val ZONE: ZoneId = ZoneId.of("Asia/Seoul")

        /** 튜토리얼에서 앱이 항상 재생하는 기본 컷신. */
        const val TUTORIAL_CUTSCENE_ID = 1L
    }

    /**
     * 접수된 식사에 재생할 컷신을 뽑고, 처음 만난 컷신이면 도감에 남긴다. 식사 접수 트랜잭션 안에서 부른다.
     *
     * 앱 버전으로 가르지 않는다. 옛 앱은 응답의 컷신을 모르고 지금처럼 스스로 뽑는다.
     * 시각과 요일은 Asia/Seoul로 구한다. 처음 만난 시각은 초 단위로 남긴다.
     *
     * @return 컷신과 이번 것까지 포함한 진행 수. 목록 데이터가 틀려 뽑지 못하면 null
     */
    fun pickMealCutscene(userId: Long, mealId: Long): MealCutsceneResponse? {
        val now = Instant.now(clock)
        val zonedNow = now.atZone(ZONE)
        val bundles = cutsceneBundleService.getCutsceneBundles()
        // 컷신은 식사 접수의 덤이다. 목록 데이터가 틀려 뽑지 못해도 식사 접수 트랜잭션은 되돌리지 않고 컷신만 뺀다.
        val cutscene = try {
            pickCutscene(bundles, zonedNow.hour, zonedNow.dayOfWeek, random)
        } catch (e: IllegalStateException) {
            logger.error("컷신을 뽑지 못해 컷신 없이 응답합니다", e)
            return null
        }

        // 저장과 진행 수 조회는 감싸지 않는다. 리포지토리 호출에서 난 DB 예외는 잡아도 이미 트랜잭션을 rollback-only로
        // 만들어 식사 접수를 살릴 수 없다. 중복은 INSERT IGNORE라 예외가 나지 않고, 그 밖의 DB 오류는 식사 저장도 같이 실패한다.
        val isFirst = userCutsceneRepository.createUserCutsceneIfAbsent(
            userId = userId,
            cutsceneId = cutscene.id,
            firstMetAt = now.truncatedTo(ChronoUnit.SECONDS),
            firstMealId = mealId,
        ) == 1
        val collectedIds = userCutsceneRepository.findCutsceneIdsWithLockByUserId(userId).toSet()
        val bundleCutsceneIds = bundles.single { it.id == cutscene.bundleId }.cutscenes.map { it.id }
        val bundleCollectedCount = bundleCutsceneIds.count { it in collectedIds }
        val allCutsceneIds = bundles.flatMap { bundle -> bundle.cutscenes.map { it.id } }

        return MealCutsceneResponse(
            cutsceneId = cutscene.id,
            bundleId = cutscene.bundleId,
            isFirst = isFirst,
            isBundleCompleted = isFirst && bundleCollectedCount == bundleCutsceneIds.size,
            bundleCollectedCount = bundleCollectedCount,
            bundleTotalCount = bundleCutsceneIds.size,
            collectedCount = allCutsceneIds.count { it in collectedIds },
            totalCount = allCutsceneIds.size,
        )
    }

    /**
     * 튜토리얼에서 재생한 기본 컷신을 도감에 남긴다. 튜토리얼 완료 트랜잭션 안에서 부른다.
     *
     * 튜토리얼에서는 서버가 뽑지 않고 앱이 항상 [TUTORIAL_CUTSCENE_ID]를 재생하므로 그 컷신만 남긴다.
     * 앱 버전으로 가르지 않는다. 옛 앱은 도감 화면이 없어 남겨도 보이지 않는다.
     * 튜토리얼은 meals 행을 만들지 않아 처음 만난 식사는 null이다.
     *
     * 이미 있으면 INSERT IGNORE로 넘어가 오류가 나지 않는다. 그 밖의 DB 오류는 [pickMealCutscene]과 같은 이유로
     * 감싸지 않아 튜토리얼 완료와 함께 실패한다.
     */
    fun createTutorialCutscene(userId: Long) {
        userCutsceneRepository.createUserCutsceneIfAbsent(
            userId = userId,
            cutsceneId = TUTORIAL_CUTSCENE_ID,
            firstMetAt = Instant.now(clock).truncatedTo(ChronoUnit.SECONDS),
            firstMealId = null,
        )
    }
}
