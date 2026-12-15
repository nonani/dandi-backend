package com.dandi.nyummy.cutscene.repository

import com.dandi.nyummy.cutscene.entity.CutsceneBundleReward
import com.dandi.nyummy.cutscene.enum.CutsceneBundle
import org.springframework.data.jpa.repository.JpaRepository

interface CutsceneBundleRewardRepository : JpaRepository<CutsceneBundleReward, Long> {
    fun findAllByUserId(userId: Long): List<CutsceneBundleReward>

    fun findByUserIdAndBundle(userId: Long, bundle: CutsceneBundle): CutsceneBundleReward?
    fun deleteByUserId(userId: Long)
}
