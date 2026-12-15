package com.dandi.nyummy.cutscene.controller

import com.dandi.nyummy.config.openapi.ApiErrorCodes
import com.dandi.nyummy.cutscene.dto.CutsceneBundleRewardResponse
import com.dandi.nyummy.cutscene.dto.CutsceneCollectionResponse
import com.dandi.nyummy.cutscene.service.CutsceneService
import com.dandi.nyummy.exception.errorcode.CutsceneErrorCode
import com.dandi.nyummy.security.AuthUser
import com.dandi.nyummy.security.CurrentUser
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Cutscene Collection", description = "냐미 이야기 도감. 식사를 접수하면 서버가 뽑은 컷신을 모은다.")
@RestController
@RequestMapping("/api/v1/cutscene-collection")
class CutsceneCollectionController(private val cutsceneService: CutsceneService) {
    @Operation(
        summary = "도감 조회",
        description = "묶음 7개의 진행·보상 상태와 얻은 컷신(처음 만난 순서)을 준다. 못 얻은 칸은 앱이 채운다. " +
            "rewardStatus는 LOCKED(모으는 중)·CLAIMABLE(다 모음, 받기 전)·CLAIMED(받음)이다. " +
            "rewardCoinQuantity는 받은 묶음이면 받을 때 준 코인, 아니면 지금 설정된 코인이다. " +
            "isNew는 상세를 아직 열지 않은 컷신이고, hasNew는 묶음·전체에 NEW가 하나라도 있는지다.",
    )
    @GetMapping
    fun getCutsceneCollection(@CurrentUser user: AuthUser): CutsceneCollectionResponse =
        cutsceneService.getCutsceneCollection(user.userId)

    @Operation(
        summary = "컷신 상세 열람 표시",
        description = "상세 시트를 열 때 부른다. 처음이면 NEW를 끈다. 여러 번 불러도 결과가 같다.",
    )
    @ApiResponse(responseCode = "204", description = "표시 성공")
    @ApiErrorCodes(cutscene = [CutsceneErrorCode.CUTSCENE_NOT_FOUND, CutsceneErrorCode.CUTSCENE_NOT_COLLECTED])
    @PostMapping("/cutscenes/{cutsceneId}/view")
    fun updateViewedAt(
        @CurrentUser user: AuthUser,
        @Parameter(description = "컷신 id (예: FOOD_CRITIC)") @PathVariable("cutsceneId") cutsceneId: String,
    ): ResponseEntity<Void> {
        cutsceneService.updateViewedAt(user.userId, cutsceneId)
        return ResponseEntity.noContent().build()
    }

    @Operation(
        summary = "묶음 보상 받기",
        description = "다 모은 묶음의 코인을 준다. 이미 받았으면 코인을 다시 주지 않고 처음 받은 coinQuantity·claimedAt과 " +
            "지금 balance를 준다. 동시에 여러 번 와도 한 번만 지급한다.",
    )
    @ApiErrorCodes(cutscene = [CutsceneErrorCode.BUNDLE_NOT_FOUND, CutsceneErrorCode.BUNDLE_NOT_COMPLETED])
    @PostMapping("/bundles/{bundleId}/reward")
    fun claimBundleReward(
        @CurrentUser user: AuthUser,
        @Parameter(description = "묶음 id (예: EVERYDAY)") @PathVariable("bundleId") bundleId: String,
    ): CutsceneBundleRewardResponse = cutsceneService.claimBundleReward(user.userId, bundleId)
}
