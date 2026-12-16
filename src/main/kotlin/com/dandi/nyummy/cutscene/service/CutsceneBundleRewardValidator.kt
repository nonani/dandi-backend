package com.dandi.nyummy.cutscene.service

import com.dandi.nyummy.cutscene.config.CutsceneProperties
import com.dandi.nyummy.cutscene.repository.CutsceneBundleRepository
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * 모든 묶음에 보상 코인이 설정됐는지 기동 때 확인한다.
 *
 * 묶음은 DB에 있어 설정 바인딩([CutsceneProperties])에서는 확인할 수 없다.
 * 빠진 묶음이 있으면 그 묶음을 다 모은 사용자가 보상을 받을 때 실패하므로, 배포를 기동 단계에서 멈춘다.
 */
@Component
class CutsceneBundleRewardValidator(
    private val cutsceneBundleRepository: CutsceneBundleRepository,
    private val cutsceneProperties: CutsceneProperties,
) {
    /**
     * @throws IllegalStateException 보상 코인이 설정되지 않은 묶음이 있는 경우
     */
    @EventListener(ApplicationReadyEvent::class)
    fun validateBundleRewardCoinQuantities() {
        val missingBundleIds = cutsceneBundleRepository.findAll().map { it.id } -
            cutsceneProperties.bundleRewardCoinQuantities.keys
        check(missingBundleIds.isEmpty()) {
            "app.cutscene.bundle-reward-coin-quantities 에 없는 묶음이 있습니다: $missingBundleIds"
        }
    }
}
