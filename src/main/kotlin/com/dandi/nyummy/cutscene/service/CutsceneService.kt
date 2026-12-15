package com.dandi.nyummy.cutscene.service

import com.dandi.nyummy.coin.enum.CoinHistoryCategory
import com.dandi.nyummy.coin.service.CoinService
import com.dandi.nyummy.cutscene.calculator.pickCutscene
import com.dandi.nyummy.cutscene.config.CutsceneProperties
import com.dandi.nyummy.cutscene.dto.CollectedCutsceneResponse
import com.dandi.nyummy.cutscene.dto.CutsceneBundleResponse
import com.dandi.nyummy.cutscene.dto.CutsceneBundleRewardResponse
import com.dandi.nyummy.cutscene.dto.CutsceneCollectionResponse
import com.dandi.nyummy.cutscene.dto.MealCutsceneResponse
import com.dandi.nyummy.cutscene.entity.CutsceneBundleReward
import com.dandi.nyummy.cutscene.enum.Cutscene
import com.dandi.nyummy.cutscene.enum.CutsceneBundle
import com.dandi.nyummy.cutscene.enum.CutsceneBundleRewardStatus
import com.dandi.nyummy.cutscene.repository.CutsceneBundleRewardRepository
import com.dandi.nyummy.cutscene.repository.UserCutsceneRepository
import com.dandi.nyummy.exception.BusinessException
import com.dandi.nyummy.exception.errorcode.CutsceneErrorCode
import com.dandi.nyummy.header.CommonHeader
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/**
 * 냐미 이야기 도감. 식사를 접수할 때 컷신을 뽑아 저장하고, 도감 조회·상세 열람·묶음 보상을 맡는다.
 */
@Service
class CutsceneService(
    private val userCutsceneRepository: UserCutsceneRepository,
    private val cutsceneBundleRewardRepository: CutsceneBundleRewardRepository,
    private val coinService: CoinService,
    private val cutsceneProperties: CutsceneProperties,
    private val clock: Clock,
    private val random: Random,
) {
    companion object {
        private val logger = LoggerFactory.getLogger(CutsceneService::class.java)

        /** X-Timezone-Id가 없거나 틀렸을 때 쓰는 시간대. 사용자 대부분이 한국이다. */
        private val FALLBACK_ZONE: ZoneId = ZoneId.of("Asia/Seoul")
        private const val ANDROID_OS_PREFIX = "Android "
        private const val IOS_OS_PREFIX = "iOS "
        private val VERSION_REGEX = Regex("""^(\d+)\.(\d+)\.(\d+)""")
    }

    /**
     * 접수된 식사의 컷신을 뽑아 도감에 저장한다. 식사 접수 트랜잭션 안에서 부른다.
     *
     * 도감 기능이 없는 옛 앱이면 뽑지도 저장하지도 않고 null을 준다. 옛 앱은 지금처럼 스스로 뽑아 재생한다.
     * 기기 시각과 요일은 X-Timezone-Id로 구한다.
     *
     * @param mealId 접수된 식사. 튜토리얼 식사는 식사 행이 없어 null
     * @return 컷신 결과. 옛 앱이면 null
     */
    @Transactional(propagation = Propagation.MANDATORY)
    fun createMealCutscene(userId: Long, mealId: Long?, commonHeader: CommonHeader): MealCutsceneResponse? {
        if (!isCutsceneEnabled(commonHeader)) return null

        val now = Instant.now(clock)
        val deviceTime = now.atZone(convertZone(commonHeader.timezoneId))
        val cutscene = pickCutscene(deviceTime.hour, deviceTime.dayOfWeek, random)
        val isFirst = userCutsceneRepository.createUserCutscene(userId, cutscene.name, now, mealId) == 1

        val collected = userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId).map { it.cutscene }
        val bundleCollectedCount = collected.count { it.bundle == cutscene.bundle }
        val bundleTotalCount = Cutscene.getCutscenes(cutscene.bundle).size

        return MealCutsceneResponse(
            cutsceneId = cutscene,
            bundleId = cutscene.bundle,
            isFirst = isFirst,
            isBundleCompleted = isFirst && bundleCollectedCount == bundleTotalCount,
            bundleCollectedCount = bundleCollectedCount,
            bundleTotalCount = bundleTotalCount,
            collectedCount = collected.size,
            totalCount = Cutscene.entries.size,
        )
    }

    /**
     * 도감을 조회한다. 묶음 7개의 진행·보상 상태와 얻은 컷신 목록을 준다. 못 얻은 칸은 앱이 채운다.
     */
    @Transactional(readOnly = true)
    fun getCutsceneCollection(userId: Long): CutsceneCollectionResponse {
        val userCutscenes = userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId)
        val rewards = cutsceneBundleRewardRepository.findAllByUserId(userId).associateBy { it.bundle }

        val bundles = CutsceneBundle.entries.map { bundle ->
            val bundleCutscenes = userCutscenes.filter { it.cutscene.bundle == bundle }
            val totalCount = Cutscene.getCutscenes(bundle).size
            val reward = rewards[bundle]
            CutsceneBundleResponse(
                bundleId = bundle,
                totalCount = totalCount,
                collectedCount = bundleCutscenes.size,
                rewardCoinQuantity = reward?.coinQuantity ?: cutsceneProperties.getBundleRewardCoinQuantity(bundle),
                rewardStatus = when {
                    reward != null -> CutsceneBundleRewardStatus.CLAIMED
                    bundleCutscenes.size == totalCount -> CutsceneBundleRewardStatus.CLAIMABLE
                    else -> CutsceneBundleRewardStatus.LOCKED
                },
                hasNew = bundleCutscenes.any { it.isNew },
            )
        }

        return CutsceneCollectionResponse(
            totalCount = Cutscene.entries.size,
            collectedCount = userCutscenes.size,
            hasNew = userCutscenes.any { it.isNew },
            bundles = bundles,
            cutscenes = userCutscenes.map {
                CollectedCutsceneResponse(
                    cutsceneId = it.cutscene,
                    bundleId = it.cutscene.bundle,
                    firstMetAt = it.firstMetAt,
                    isNew = it.isNew,
                )
            },
        )
    }

    /**
     * 컷신 상세를 열었다고 남겨 NEW를 끈다. 여러 번 불러도 처음 연 때만 남는다.
     *
     * @throws BusinessException [CutsceneErrorCode.CUTSCENE_NOT_FOUND] 없는 컷신 id인 경우
     * @throws BusinessException [CutsceneErrorCode.CUTSCENE_NOT_COLLECTED] 아직 얻지 않은 컷신인 경우
     */
    @Transactional
    fun updateViewedAt(userId: Long, cutsceneId: String) {
        val cutscene = convertCutscene(cutsceneId)
        val userCutscene = userCutsceneRepository.findByUserIdAndCutscene(userId, cutscene)
            ?: throw BusinessException(CutsceneErrorCode.CUTSCENE_NOT_COLLECTED)
        userCutscene.updateViewedAt(Instant.now(clock))
    }

    /**
     * 다 모은 묶음의 보상 코인을 준다.
     *
     * 코인 행을 첫 문장에서 잠가 같은 사용자의 요청을 줄 세운다. 그래서 동시에 두 번 와도 두 번째는 받은 기록을 보고 다시 주지 않는다.
     * 유니크 제약(uk_cutscene_bundle_rewards_user_id_bundle_id)이 마지막 방어선이다.
     * 이미 받았으면 처음 받은 코인과 시각, 지금 잔액을 준다. 앱이 통신이 끊겨 다시 보내도 안전하다.
     *
     * @throws BusinessException [CutsceneErrorCode.BUNDLE_NOT_FOUND] 없는 묶음 id인 경우
     * @throws BusinessException [CutsceneErrorCode.BUNDLE_NOT_COMPLETED] 묶음을 다 모으지 않은 경우
     */
    @Transactional
    fun claimBundleReward(userId: Long, bundleId: String): CutsceneBundleRewardResponse {
        val bundle = convertBundle(bundleId)
        val coin = coinService.lockCoin(userId)

        cutsceneBundleRewardRepository.findByUserIdAndBundle(userId, bundle)?.let { reward ->
            return reward.toResponse(coin.balance)
        }

        val collectedCount = userCutsceneRepository.findAllByUserIdOrderByIdAsc(userId)
            .count { it.cutscene.bundle == bundle }
        if (collectedCount < Cutscene.getCutscenes(bundle).size) {
            throw BusinessException(CutsceneErrorCode.BUNDLE_NOT_COMPLETED)
        }

        val reward = cutsceneBundleRewardRepository.save(
            CutsceneBundleReward(
                userId = userId,
                bundle = bundle,
                coinQuantity = cutsceneProperties.getBundleRewardCoinQuantity(bundle),
                // DB 컬럼(TIMESTAMP)이 초 단위라, 다시 받았을 때의 응답과 같게 초로 자른다.
                claimedAt = Instant.now(clock).truncatedTo(ChronoUnit.SECONDS),
            ),
        )
        val balance = coinService.increaseBalance(
            coin,
            reward.coinQuantity,
            CoinHistoryCategory.CUTSCENE_BUNDLE_REWARD,
            reward.id,
        )
        return reward.toResponse(balance)
    }

    /**
     * 도감 기능이 있는 앱인지 본다. X-OS-Version 앞머리로 플랫폼을 가르고, X-App-Version을 플랫폼별 최소 버전과 비교한다.
     * 플랫폼을 모르거나 버전을 읽을 수 없으면 옛 앱으로 본다.
     */
    private fun isCutsceneEnabled(commonHeader: CommonHeader): Boolean {
        val osVersion = commonHeader.osVersion ?: return false
        val minAppVersion = when {
            osVersion.startsWith(ANDROID_OS_PREFIX) -> cutsceneProperties.minAppVersion.android
            osVersion.startsWith(IOS_OS_PREFIX) -> cutsceneProperties.minAppVersion.ios
            else -> return false
        }
        val appVersion = convertVersion(commonHeader.appVersion) ?: return false
        val minVersion = convertVersion(minAppVersion)
            ?: throw IllegalStateException("app.cutscene.min-app-version 형식이 틀렸습니다: $minAppVersion")
        return compareVersions(appVersion, minVersion) >= 0
    }

    private fun convertVersion(version: String?): List<Int>? =
        version?.let { VERSION_REGEX.find(it) }?.groupValues?.drop(1)?.map { it.toInt() }

    private fun compareVersions(a: List<Int>, b: List<Int>): Int =
        a.zip(b).firstOrNull { (x, y) -> x != y }?.let { (x, y) -> x.compareTo(y) } ?: 0

    private fun convertZone(timezoneId: String?): ZoneId {
        if (timezoneId == null) return FALLBACK_ZONE
        return try {
            ZoneId.of(timezoneId)
        } catch (e: DateTimeException) {
            logger.warn("X-Timezone-Id를 읽지 못해 {}로 봅니다: {}", FALLBACK_ZONE, timezoneId)
            FALLBACK_ZONE
        }
    }

    private fun convertCutscene(cutsceneId: String): Cutscene = Cutscene.entries.firstOrNull { it.name == cutsceneId }
        ?: throw BusinessException(CutsceneErrorCode.CUTSCENE_NOT_FOUND)

    private fun convertBundle(bundleId: String): CutsceneBundle =
        CutsceneBundle.entries.firstOrNull { it.name == bundleId }
            ?: throw BusinessException(CutsceneErrorCode.BUNDLE_NOT_FOUND)

    private fun CutsceneBundleReward.toResponse(balance: Int) = CutsceneBundleRewardResponse(
        bundleId = bundle,
        coinQuantity = coinQuantity,
        balance = balance,
        claimedAt = claimedAt,
    )
}
