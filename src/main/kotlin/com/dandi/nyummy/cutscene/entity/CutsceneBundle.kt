package com.dandi.nyummy.cutscene.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * 컷신 묶음과 그 묶음을 뽑는 조건. 행은 마이그레이션으로만 넣는다.
 *
 * 시각은 Asia/Seoul의 시(0~23)이고 [[startHour], [endHour]) 반개구간이다. [endHour]가 [startHour]보다 작으면 자정을 넘는다.
 *
 * @property id 묶음 id(`EVERYDAY`, `RARE` 등). 앱과 주고받는 값이다
 * @property name 관리용 한국어 이름
 * @property pickRate 시간대 묶음보다 먼저 이 확률(0~100)로 뽑는다. null이면 확률로 뽑는 묶음이 아니다
 * @property isEverydayMixed 이 시간대에 기본 묶음과 섞어 고른다
 */
@Entity
@Table(name = "cutscene_bundles")
class CutsceneBundle(
    @Id
    @Column(name = "id", nullable = false, length = 20)
    val id: String,

    @Column(name = "display_order", nullable = false)
    val displayOrder: Int,

    @Column(name = "name", nullable = false, length = 30)
    val name: String,

    @Column(name = "start_hour")
    val startHour: Int?,

    @Column(name = "end_hour")
    val endHour: Int?,

    @Column(name = "pick_rate")
    val pickRate: Int?,

    @Column(name = "is_everyday_mixed", nullable = false)
    val isEverydayMixed: Boolean,
)
