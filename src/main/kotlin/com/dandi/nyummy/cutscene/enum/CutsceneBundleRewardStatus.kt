package com.dandi.nyummy.cutscene.enum

/** 묶음 보상의 상태. 도감의 받기 버튼을 켤지 정한다. */
enum class CutsceneBundleRewardStatus {
    /** 아직 다 모으지 않았다 */
    LOCKED,

    /** 다 모았고 아직 받지 않았다 */
    CLAIMABLE,

    /** 받았다 */
    CLAIMED,
}
