package com.dandi.nyummy.exception.errorcode

import org.springframework.http.HttpStatus

enum class CutsceneErrorCode(override val status: HttpStatus, override val code: String, override val message: String) :
    ErrorCode {
    CUTSCENE_NOT_FOUND(HttpStatus.NOT_FOUND, "api.cutscene.notFound", "없는 컷신 id입니다."),
    CUTSCENE_NOT_COLLECTED(HttpStatus.NOT_FOUND, "api.cutscene.notCollected", "아직 얻지 않은 컷신입니다."),
    BUNDLE_NOT_FOUND(HttpStatus.NOT_FOUND, "api.cutscene.bundleNotFound", "없는 묶음 id입니다."),
    BUNDLE_NOT_COMPLETED(HttpStatus.CONFLICT, "api.cutscene.bundleNotCompleted", "묶음의 컷신을 다 모으지 않았습니다."),
}
