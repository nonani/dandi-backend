package com.dandi.nyummy.cutscene.repository

import com.dandi.nyummy.cutscene.entity.UserCutscene
import com.dandi.nyummy.cutscene.enum.Cutscene
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface UserCutsceneRepository : JpaRepository<UserCutscene, Long> {
    fun findAllByUserIdOrderByIdAsc(userId: Long): List<UserCutscene>

    fun findByUserIdAndCutscene(userId: Long, cutscene: Cutscene): UserCutscene?

    /**
     * 처음 얻은 컷신이면 행을 만들고, 이미 있으면 아무것도 하지 않는다.
     * 같은 사용자의 두 식사가 동시에 같은 컷신을 얻어도 유니크 제약 위반으로 식사 접수가 실패하지 않게 INSERT IGNORE를 쓴다.
     *
     * @return 만들었으면 1, 이미 있었으면 0
     */
    @Modifying
    @Query(
        value = "INSERT IGNORE INTO user_cutscenes (user_id, cutscene_id, first_met_at, first_meal_id) " +
            "VALUES (:userId, :cutsceneId, :firstMetAt, :firstMealId)",
        nativeQuery = true,
    )
    fun createUserCutscene(userId: Long, cutsceneId: String, firstMetAt: Instant, firstMealId: Long?): Int
    fun deleteByUserId(userId: Long)
}
