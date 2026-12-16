package com.dandi.nyummy.cutscene.repository

import com.dandi.nyummy.cutscene.entity.UserCutscene
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface UserCutsceneRepository : JpaRepository<UserCutscene, Long> {
    fun findAllByUserId(userId: Long): List<UserCutscene>

    fun findByUserIdAndCutsceneId(userId: Long, cutsceneId: Long): UserCutscene?

    /**
     * 처음 만난 컷신이면 넣는다. 이미 있으면 넣지 않는다.
     *
     * 같은 사용자의 식사 두 건이 동시에 같은 컷신을 뽑아도 유니크 키로 한 건만 들어간다.
     * 예외 대신 넣은 행 수로 처음인지 알려 주어, 식사 접수 트랜잭션을 되돌리지 않는다.
     *
     * @param firstMealId 처음 만난 식사. 튜토리얼에서 만났으면 null
     * @return 넣었으면 1, 이미 있었으면 0
     */
    @Modifying(flushAutomatically = true)
    @Query(
        value = "INSERT IGNORE INTO user_cutscenes (user_id, cutscene_id, first_met_at, first_meal_id) " +
            "VALUES (:userId, :cutsceneId, :firstMetAt, :firstMealId)",
        nativeQuery = true,
    )
    fun createUserCutsceneIfAbsent(
        @Param("userId") userId: Long,
        @Param("cutsceneId") cutsceneId: Long,
        @Param("firstMetAt") firstMetAt: Instant,
        @Param("firstMealId") firstMealId: Long?,
    ): Int

    /**
     * 사용자가 만난 컷신 id를 잠금 읽기로 조회한다.
     *
     * REPEATABLE READ의 일반 조회는 트랜잭션 시작 때의 스냅샷을 읽어, 그 사이 다른 식사가 넣은 컷신을 못 본다.
     * 공유 잠금 읽기는 커밋된 최신 행을 읽으므로 진행 수와 묶음 완성 여부가 실제와 어긋나지 않는다.
     */
    @Query(value = "SELECT cutscene_id FROM user_cutscenes WHERE user_id = :userId FOR SHARE", nativeQuery = true)
    fun findCutsceneIdsWithLockByUserId(@Param("userId") userId: Long): List<Long>

    /**
     * 사용자가 만난 컷신을 전부 물리 삭제한다. 회원 탈퇴에서 호출한다.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from UserCutscene e where e.userId = :userId")
    fun deleteByUserId(@Param("userId") userId: Long): Int
}
