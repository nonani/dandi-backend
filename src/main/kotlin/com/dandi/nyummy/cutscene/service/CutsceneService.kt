package com.dandi.nyummy.cutscene.service

import com.dandi.nyummy.cutscene.calculator.pickCutscene
import com.dandi.nyummy.cutscene.dto.MealCutsceneResponse
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random

/**
 * 식사를 접수할 때 재생할 컷신을 서버가 뽑는다.
 */
@Service
class CutsceneService(
    private val cutsceneBundleService: CutsceneBundleService,
    private val clock: Clock,
    private val random: Random,
) {
    companion object {
        private val logger = LoggerFactory.getLogger(CutsceneService::class.java)
        private val ZONE: ZoneId = ZoneId.of("Asia/Seoul")
    }

    /**
     * 접수된 식사에 재생할 컷신을 뽑는다. 저장하지 않는다.
     *
     * 앱 버전으로 가르지 않는다. 옛 앱은 응답의 컷신을 모르고 지금처럼 스스로 뽑는다.
     * 시각과 요일은 Asia/Seoul로 구한다.
     *
     * @return 컷신. 목록 데이터가 틀려 뽑지 못하면 null
     */
    fun pickMealCutscene(): MealCutsceneResponse? {
        val now = Instant.now(clock).atZone(ZONE)
        // 컷신은 식사 접수의 덤이다. 목록 데이터가 틀려 뽑지 못해도 식사 접수 트랜잭션은 되돌리지 않고 컷신만 뺀다.
        val cutscene = try {
            pickCutscene(cutsceneBundleService.getCutsceneBundles(), now.hour, now.dayOfWeek, random)
        } catch (e: IllegalStateException) {
            logger.error("컷신을 뽑지 못해 컷신 없이 응답합니다", e)
            return null
        }
        return MealCutsceneResponse(cutsceneId = cutscene.id)
    }
}
