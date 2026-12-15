package com.dandi.nyummy.cutscene.config

import com.dandi.nyummy.cutscene.enum.CutsceneBundle
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * @property minAppVersion 도감 기능이 있는 첫 앱 버전(플랫폼별). 이보다 낮은 앱의 식사에서는 컷신을 뽑지도 저장하지도 않는다
 * @property bundleRewardCoinQuantities 묶음을 다 모으면 주는 코인. 코드를 고치지 않고 설정으로 바꾼다
 */
@ConfigurationProperties("app.cutscene")
data class CutsceneProperties(
    val minAppVersion: MinAppVersion,
    val bundleRewardCoinQuantities: Map<CutsceneBundle, Int>,
) {
    init {
        CutsceneBundle.entries.forEach { bundle ->
            val quantity = bundleRewardCoinQuantities[bundle]
            require(quantity != null && quantity > 0) {
                "app.cutscene.bundle-reward-coin-quantities.$bundle 는 0보다 커야 합니다: $quantity"
            }
        }
    }

    fun getBundleRewardCoinQuantity(bundle: CutsceneBundle): Int = bundleRewardCoinQuantities.getValue(bundle)

    /**
     * @property android Android 앱(X-OS-Version이 "Android "로 시작)의 최소 버전
     * @property ios iOS 앱(X-OS-Version이 "iOS "로 시작)의 최소 버전
     */
    data class MinAppVersion(val android: String, val ios: String)
}
