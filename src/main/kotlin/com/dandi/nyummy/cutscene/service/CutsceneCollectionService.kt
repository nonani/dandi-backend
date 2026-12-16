package com.dandi.nyummy.cutscene.service

import com.dandi.nyummy.cutscene.config.CutsceneProperties
import com.dandi.nyummy.cutscene.dto.CutsceneBundleRewardResponse
import com.dandi.nyummy.cutscene.dto.CutsceneCollectionBundleResponse
import com.dandi.nyummy.cutscene.dto.CutsceneCollectionCutsceneResponse
import com.dandi.nyummy.cutscene.dto.CutsceneCollectionResponse
import com.dandi.nyummy.cutscene.enum.CutsceneBundleRewardStatus
import com.dandi.nyummy.cutscene.repository.CutsceneBundleRewardRepository
import com.dandi.nyummy.cutscene.repository.UserCutsceneRepository
import com.dandi.nyummy.exception.BusinessException
import com.dandi.nyummy.exception.errorcode.CutsceneErrorCode
import com.dandi.nyummy.language.enum.Language
import com.dandi.nyummy.language.pickTranslation
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * 컷신 도감: 조회, 상세 열람 표시, 묶음 보상 받기.
 */
@Service
class CutsceneCollectionService(
    private val cutsceneBundleService: CutsceneBundleService,
    private val userCutsceneRepository: UserCutsceneRepository,
    private val cutsceneBundleRewardRepository: CutsceneBundleRewardRepository,
    private val cutsceneBundleRewardTransactionService: CutsceneBundleRewardTransactionService,
    private val cutsceneProperties: CutsceneProperties,
    private val clock: Clock,
) {
    companion object {
        private const val RARE_BUNDLE_ID = "RARE"
    }

    /**
     * 못 만난 컷신까지 모든 묶음과 컷신을 준다. 이름과 안내 글은 [language]로 고른다.
     */
    @Transactional(readOnly = true)
    fun getCutsceneCollection(userId: Long, language: Language): CutsceneCollectionResponse {
        val bundles = cutsceneBundleService.getCutsceneBundles()
        val userCutscenesByCutsceneId = userCutsceneRepository.findAllByUserId(userId).associateBy { it.cutsceneId }
        val rewardsByBundleId = cutsceneBundleRewardRepository.findAllByUserId(userId).associateBy { it.bundleId }

        val cutscenes = bundles.flatMap { bundle ->
            bundle.cutscenes.map { cutscene ->
                val userCutscene = userCutscenesByCutsceneId[cutscene.id]
                CutsceneCollectionCutsceneResponse(
                    cutsceneId = cutscene.id,
                    bundleId = cutscene.bundleId,
                    displayOrder = cutscene.displayOrder,
                    name = cutscene.nameTranslations.pickTranslation(language, cutscene.name),
                    isCollected = userCutscene != null,
                    firstMetAt = userCutscene?.firstMetAt,
                    isNew = userCutscene?.isNew ?: false,
                )
            }
        }
        val cutscenesByBundleId = cutscenes.groupBy { it.bundleId }
        val bundleResponses = bundles.map { bundle ->
            val bundleCutscenes = cutscenesByBundleId[bundle.id].orEmpty()
            val collectedCount = bundleCutscenes.count { it.isCollected }
            val reward = rewardsByBundleId[bundle.id]
            CutsceneCollectionBundleResponse(
                bundleId = bundle.id,
                displayOrder = bundle.displayOrder,
                isRare = bundle.id == RARE_BUNDLE_ID,
                totalCount = bundleCutscenes.size,
                collectedCount = collectedCount,
                rewardCoinQuantity = reward?.coinQuantity ?: cutsceneProperties.getBundleRewardCoinQuantity(bundle.id),
                rewardStatus = when {
                    reward != null -> CutsceneBundleRewardStatus.CLAIMED
                    collectedCount == bundleCutscenes.size -> CutsceneBundleRewardStatus.CLAIMABLE
                    else -> CutsceneBundleRewardStatus.LOCKED
                },
                hasNew = bundleCutscenes.any { it.isNew },
                lockedDescription = bundle.lockedDescription?.let {
                    bundle.lockedDescriptionTranslations.pickTranslation(language, it)
                },
            )
        }

        return CutsceneCollectionResponse(
            totalCount = cutscenes.size,
            collectedCount = cutscenes.count { it.isCollected },
            hasNew = cutscenes.any { it.isNew },
            bundles = bundleResponses,
            cutscenes = cutscenes,
        )
    }

    /**
     * 도감에서 컷신 상세를 열었다고 남겨 NEW를 끈다. 여러 번 불러도 처음 연 시각을 그대로 둔다.
     *
     * @throws BusinessException [CutsceneErrorCode.CUTSCENE_NOT_FOUND] 없는 컷신 id인 경우
     * @throws BusinessException [CutsceneErrorCode.CUTSCENE_NOT_COLLECTED] 아직 만나지 않은 컷신인 경우
     */
    @Transactional
    fun updateCutsceneViewedAt(userId: Long, cutsceneId: Long) {
        val bundles = cutsceneBundleService.getCutsceneBundles()
        val exists = bundles.any { bundle -> bundle.cutscenes.any { it.id == cutsceneId } }
        if (!exists) throw BusinessException(CutsceneErrorCode.CUTSCENE_NOT_FOUND)

        val userCutscene = userCutsceneRepository.findByUserIdAndCutsceneId(userId, cutsceneId)
            ?: throw BusinessException(CutsceneErrorCode.CUTSCENE_NOT_COLLECTED)
        userCutscene.updateViewedAt(Instant.now(clock).truncatedTo(ChronoUnit.SECONDS))
    }

    /**
     * 다 모은 묶음의 보상 코인을 준다.
     *
     * 없는 묶음과 다 모으지 않은 묶음은 코인 행을 잠그기 전에 거절해, 잘못된 요청이 사용자 잠금을 기다리지 않게 한다.
     * 만난 컷신은 늘기만 하므로 잠금 밖에서 본 "다 모았다"는 잠금 뒤에도 그대로다.
     * 지급은 잠금을 첫 문장으로 잡아야 해서 별도 빈([CutsceneBundleRewardTransactionService])의 트랜잭션에서 한다.
     * 이 메서드에 트랜잭션을 두면 앞선 조회가 스냅샷을 먼저 만들어, 잠금 뒤에도 동시 요청이 남긴 받은 기록을 못 본다.
     *
     * @throws BusinessException [CutsceneErrorCode.BUNDLE_NOT_FOUND] 없는 묶음 id인 경우
     * @throws BusinessException [CutsceneErrorCode.BUNDLE_NOT_COMPLETED] 그 묶음을 다 모으지 않은 경우
     */
    fun claimCutsceneBundleReward(userId: Long, bundleId: String): CutsceneBundleRewardResponse {
        val bundle = cutsceneBundleService.getCutsceneBundles().find { it.id == bundleId }
            ?: throw BusinessException(CutsceneErrorCode.BUNDLE_NOT_FOUND)

        val collectedIds = userCutsceneRepository.findAllByUserId(userId).map { it.cutsceneId }.toSet()
        if (!bundle.cutscenes.all { it.id in collectedIds }) {
            throw BusinessException(CutsceneErrorCode.BUNDLE_NOT_COMPLETED)
        }

        return cutsceneBundleRewardTransactionService.claimCutsceneBundleReward(
            userId = userId,
            bundleId = bundleId,
            coinQuantity = cutsceneProperties.getBundleRewardCoinQuantity(bundleId),
            claimedAt = Instant.now(clock).truncatedTo(ChronoUnit.SECONDS),
        )
    }
}
