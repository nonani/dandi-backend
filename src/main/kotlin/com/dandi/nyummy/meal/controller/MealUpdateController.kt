package com.dandi.nyummy.meal.controller

import com.dandi.nyummy.config.openapi.ApiErrorCodes
import com.dandi.nyummy.exception.errorcode.AuthErrorCode
import com.dandi.nyummy.exception.errorcode.MealErrorCode
import com.dandi.nyummy.meal.dto.MealResponse
import com.dandi.nyummy.meal.dto.UpdateMealNameRequest
import com.dandi.nyummy.meal.dto.UpdateMealNutritionRequest
import com.dandi.nyummy.meal.service.MealService
import com.dandi.nyummy.security.AuthUser
import com.dandi.nyummy.security.CurrentUser
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * `/api/v1/meals`와 `/api/v2/meals`를 한 메서드로 받을 수 없는 수정 API. 나머지는 [MealController]에 있다.
 *
 * 이름 수정은 v1이 쿼리(`?name=`)로, v2가 본문으로 이름을 받는다. 지금 앱이 V1 식사에는 v1을, V2 식사에는 v2를 부르므로
 * 어느 한쪽으로 바꾸면 앱이 깨진다. 영양 수정은 v1에만 있다.
 */
@Tag(name = "Meal")
@RestController
class MealUpdateController(private val mealService: MealService) {

    @Operation(
        summary = "식사 이름 수정 (쿼리)",
        description = "대표 이름을 쿼리로 받는다. 길이는 검사하지 않는다. 음식 줄과 영양은 바뀌지 않고 다시 계산하지 않는다. " +
            "응답은 단건 조회와 같은 모양이다.",
    )
    @ApiErrorCodes(meal = [MealErrorCode.MEAL_NOT_FOUND], auth = [AuthErrorCode.FORBIDDEN])
    @PutMapping("/api/v1/meals/{mealId}")
    fun updateMealNameByQuery(
        @CurrentUser user: AuthUser,
        @Parameter(description = "식사 ID") @PathVariable("mealId") mealId: Long,
        @Parameter(description = "변경할 식사 이름") @RequestParam name: String,
    ): MealResponse = mealService.updateMealName(user.userId, mealId, name)

    @Operation(
        summary = "식사 이름 수정 (본문)",
        description = "대표 이름을 본문으로 받는다(1~20자). 음식 줄과 영양은 바뀌지 않고 다시 계산하지 않는다. " +
            "응답은 단건 조회와 같은 모양이다.",
    )
    @ApiErrorCodes(meal = [MealErrorCode.MEAL_NOT_FOUND], auth = [AuthErrorCode.FORBIDDEN])
    @PutMapping("/api/v2/meals/{mealId}")
    fun updateMealName(
        @CurrentUser user: AuthUser,
        @Parameter(description = "식사 ID") @PathVariable("mealId") mealId: Long,
        @Valid @RequestBody request: UpdateMealNameRequest,
    ): MealResponse = mealService.updateMealName(user.userId, mealId, request.name)

    @Operation(
        summary = "식사 영양 수정",
        description = "식사의 칼로리 · 탄수화물 · 단백질 · 지방 중 바꾸려는 항목만 담아 보낸다 — 생략하거나 null로 보낸 항목은 유지된다. " +
            "0은 유지가 아니라 0으로 수정한다. 칼로리는 0~9999, 탄수화물·단백질·지방은 0~999이고, " +
            "벗어나면 api.common.invalidInputValue다. 칼로리와 탄수화물·단백질·지방이 서로 맞는지는 검사하지 않는다. " +
            "분석이 완료된(COMPLETED) 식사만 수정할 수 있다. 수정된 식사 정보를 반환하며, " +
            "이름 · 아이콘 · 고양이 한마디(catComment)는 바뀌지 않는다.",
    )
    @ApiErrorCodes(
        meal = [MealErrorCode.MEAL_NOT_FOUND, MealErrorCode.ANALYSIS_NOT_COMPLETED],
        auth = [AuthErrorCode.FORBIDDEN],
    )
    @PatchMapping("/api/v1/meals/{mealId}/nutrition")
    fun updateMealNutrition(
        @CurrentUser user: AuthUser,
        @Parameter(description = "식사 ID") @PathVariable("mealId") mealId: Long,
        @Valid @RequestBody request: UpdateMealNutritionRequest,
    ): MealResponse = mealService.updateMealNutrition(user.userId, mealId, request)
}
