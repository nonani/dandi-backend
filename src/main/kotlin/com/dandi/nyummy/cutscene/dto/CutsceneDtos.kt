package com.dandi.nyummy.cutscene.dto

import com.dandi.nyummy.cutscene.enum.Cutscene
import com.dandi.nyummy.cutscene.enum.CutsceneBundle
import com.dandi.nyummy.cutscene.enum.CutsceneBundleRewardStatus
import java.time.Instant

/**
 * 식사 접수 응답에 붙는 컷신 결과. 앱은 [cutsceneId]를 재생한다.
 *
 * @property isFirst 이번에 처음 얻었다. 앱이 새 컷신 획득 화면을 띄운다
 * @property isBundleCompleted 이번 획득으로 그 묶음을 다 모았다
 * @property bundleCollectedCount 이번 것까지 포함한 그 묶음의 모은 수
 * @property collectedCount 이번 것까지 포함한 전체 모은 수
 */
data class MealCutsceneResponse(
    val cutsceneId: Cutscene,
    val bundleId: CutsceneBundle,
    val isFirst: Boolean,
    val isBundleCompleted: Boolean,
    val bundleCollectedCount: Int,
    val bundleTotalCount: Int,
    val collectedCount: Int,
    val totalCount: Int,
)

/** 튜토리얼 식사 응답. 도감 앱에만 준다. */
data class TutorialMealResponse(val cutscene: MealCutsceneResponse)

data class CutsceneCollectionResponse(
    val totalCount: Int,
    val collectedCount: Int,
    val hasNew: Boolean,
    val bundles: List<CutsceneBundleResponse>,
    val cutscenes: List<CollectedCutsceneResponse>,
)

/**
 * @property rewardCoinQuantity 받은 묶음이면 받을 때 준 코인, 아니면 지금 설정된 코인
 */
data class CutsceneBundleResponse(
    val bundleId: CutsceneBundle,
    val totalCount: Int,
    val collectedCount: Int,
    val rewardCoinQuantity: Int,
    val rewardStatus: CutsceneBundleRewardStatus,
    val hasNew: Boolean,
)

data class CollectedCutsceneResponse(
    val cutsceneId: Cutscene,
    val bundleId: CutsceneBundle,
    val firstMetAt: Instant,
    val isNew: Boolean,
)

/**
 * @property coinQuantity 이 묶음으로 받은 코인(이미 받았으면 처음 받은 값)
 * @property balance 지금 보유 코인
 */
data class CutsceneBundleRewardResponse(
    val bundleId: CutsceneBundle,
    val coinQuantity: Int,
    val balance: Int,
    val claimedAt: Instant,
)
