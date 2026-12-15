package com.dandi.nyummy.cutscene.entity

import com.dandi.nyummy.cutscene.enum.Cutscene
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 사용자가 얻은 컷신 한 편. 같은 컷신은 한 행이고, 다시 나와도 바꾸지 않는다. 행은 INSERT IGNORE로만 만든다.
 *
 * @property firstMetAt 처음 만난 때
 * @property firstMealId 처음 만난 식사. 튜토리얼 식사는 식사 행이 없어 null. 식사를 지워도 행은 남는다
 * @property viewedAt 상세를 처음 연 때. null이면 NEW
 */
@Entity
@Table(name = "user_cutscenes")
class UserCutscene(
    @Column(name = "user_id", nullable = false)
    val userId: Long,

    @Enumerated(EnumType.STRING)
    @Column(name = "cutscene_id", nullable = false, length = 30)
    val cutscene: Cutscene,

    @Column(name = "first_met_at", nullable = false)
    val firstMetAt: Instant,

    @Column(name = "first_meal_id")
    val firstMealId: Long?,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    val id: Long = 0L

    @Column(name = "viewed_at")
    var viewedAt: Instant? = null
        protected set

    val isNew: Boolean
        get() = viewedAt == null

    /** 상세를 연 때를 처음 한 번만 남긴다. */
    fun updateViewedAt(now: Instant) {
        if (viewedAt == null) viewedAt = now
    }
}
