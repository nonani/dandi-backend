package com.dandi.nyummy.cutscene.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * @property bundleRewardCoinQuantities 묶음을 다 모으면 주는 코인(키는 묶음 id). 받은 기록에는 받을 때의 값을 따로 저장한다.
 *   모든 묶음의 키가 있는지는 DB를 읽어야 해서 [com.dandi.nyummy.cutscene.service.CutsceneBundleRewardValidator]가 기동 때 확인한다
 */
@ConfigurationProperties("app.cutscene")
data class CutsceneProperties(val bundleRewardCoinQuantities: Map<String, Int>) {
    init {
        require(bundleRewardCoinQuantities.isNotEmpty()) { "app.cutscene.bundle-reward-coin-quantities 가 비어 있습니다" }
        bundleRewardCoinQuantities.forEach { (bundleId, coinQuantity) ->
            require(coinQuantity > 0) {
                "app.cutscene.bundle-reward-coin-quantities.$bundleId 는 1 이상이어야 합니다: $coinQuantity"
            }
        }
    }

    /**
     * @throws IllegalStateException 그 묶음의 보상 코인이 설정에 없는 경우
     */
    fun getBundleRewardCoinQuantity(bundleId: String): Int = bundleRewardCoinQuantities[bundleId]
        ?: throw IllegalStateException("app.cutscene.bundle-reward-coin-quantities.$bundleId 가 없습니다")
}
