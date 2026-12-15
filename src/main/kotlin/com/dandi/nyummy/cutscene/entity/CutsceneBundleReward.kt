package com.dandi.nyummy.cutscene.entity

import com.dandi.nyummy.cutscene.enum.CutsceneBundle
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
 * 묶음 보상을 받은 기록. 사용자·묶음마다 한 행이고(uk_cutscene_bundle_rewards_user_id_bundle_id), 이것이 중복 지급을 막는다.
 * 추가만 하고 수정·삭제하지 않는다. coin_histories.source_id가 이 행을 가리킨다.
 *
 * @property coinQuantity 받은 때 준 코인. 설정이 바뀌어도 이 값은 그대로다
 */
@Entity
@Table(name = "cutscene_bundle_rewards")
class CutsceneBundleReward(
    @Column(name = "user_id", nullable = false)
    val userId: Long,

    @Enumerated(EnumType.STRING)
    @Column(name = "bundle_id", nullable = false, length = 20)
    val bundle: CutsceneBundle,

    @Column(name = "coin_quantity", nullable = false)
    val coinQuantity: Int,

    @Column(name = "claimed_at", nullable = false)
    val claimedAt: Instant,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    val id: Long = 0L
}
