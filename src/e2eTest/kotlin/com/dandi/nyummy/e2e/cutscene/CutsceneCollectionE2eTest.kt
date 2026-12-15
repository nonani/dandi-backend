package com.dandi.nyummy.e2e.cutscene

import com.dandi.nyummy.e2e.support.RequestSpecs
import com.dandi.nyummy.e2e.support.Smoke
import io.restassured.module.kotlin.extensions.Extract
import io.restassured.module.kotlin.extensions.Given
import io.restassured.module.kotlin.extensions.Then
import io.restassured.module.kotlin.extensions.When
import io.restassured.path.json.JsonPath
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.hasItems
import org.hamcrest.Matchers.instanceOf
import org.junit.jupiter.api.Assumptions.abort
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * 냐미 이야기 도감 API. 컷신은 식사 접수 때만 생기므로 여기서는 조회와 거부만 본다.
 */
class CutsceneCollectionE2eTest {

    // 조회만 하므로 prod에서도 돌린다. 계정이 모은 컷신이 없어도 통과해야 한다.
    @Smoke
    @Test
    fun `도감을 조회하면 59편과 묶음 7개의 진행을 받는다`() {
        Given {
            spec(RequestSpecs.createAuthorizedSpec())
        } When {
            get("/api/v1/cutscene-collection")
        } Then {
            statusCode(200)
            body("keySet()", hasItems("totalCount", "collectedCount", "hasNew", "bundles", "cutscenes"))
            body("totalCount", equalTo(59))
            body(
                "bundles.bundleId",
                equalTo(listOf("EVERYDAY", "MORNING", "LUNCH", "DINNER", "LATE_NIGHT", "RARE", "WEEKDAY")),
            )
            body("bundles.totalCount", equalTo(listOf(12, 12, 8, 8, 10, 6, 3)))
            body(
                "bundles[0].keySet()",
                hasItems("bundleId", "totalCount", "collectedCount", "rewardCoinQuantity", "rewardStatus", "hasNew"),
            )
            body("cutscenes", instanceOf<Any>(List::class.java))
        }
    }

    @Test
    fun `없는 컷신이나 얻지 않은 컷신은 열람 표시를 거부한다`() {
        val collection = getCollection()
        Given { spec(RequestSpecs.createAuthorizedSpec()) } When {
            post("/api/v1/cutscene-collection/cutscenes/NOT_A_CUTSCENE/view")
        } Then {
            statusCode(404)
            body("code", equalTo("api.cutscene.notFound"))
        }

        val collectedIds = collection.getList<String>("cutscenes.cutsceneId").toSet()
        val notCollectedId = ALL_RARE_CUTSCENE_IDS.firstOrNull { it !in collectedIds }
            ?: abort("희귀 컷신을 모두 모은 계정이라 건너뜁니다")
        Given { spec(RequestSpecs.createAuthorizedSpec()) } When {
            post("/api/v1/cutscene-collection/cutscenes/$notCollectedId/view")
        } Then {
            statusCode(404)
            body("code", equalTo("api.cutscene.notCollected"))
        }
        // 거부된 요청이 도감을 바꾸지 않았는지 본다.
        assertEquals(collection.getInt("collectedCount"), getCollection().getInt("collectedCount"))
    }

    @Test
    fun `없는 묶음이나 다 모으지 않은 묶음은 보상을 거부하고 코인을 주지 않는다`() {
        Given { spec(RequestSpecs.createAuthorizedSpec()) } When {
            post("/api/v1/cutscene-collection/bundles/NOT_A_BUNDLE/reward")
        } Then {
            statusCode(404)
            body("code", equalTo("api.cutscene.bundleNotFound"))
        }

        val lockedBundleId = getCollection().getList<Map<String, Any?>>("bundles")
            .firstOrNull { it["rewardStatus"] == "LOCKED" }?.get("bundleId")
            ?: abort("모으는 중인 묶음이 없어 건너뜁니다")
        val balanceBefore = getBalance()
        Given { spec(RequestSpecs.createAuthorizedSpec()) } When {
            post("/api/v1/cutscene-collection/bundles/$lockedBundleId/reward")
        } Then {
            statusCode(409)
            body("code", equalTo("api.cutscene.bundleNotCompleted"))
        }
        assertEquals(balanceBefore, getBalance(), "거부된 보상 요청이 코인을 줬습니다")
    }

    private fun getCollection(): JsonPath = Given {
        spec(RequestSpecs.createAuthorizedSpec())
    } When {
        get("/api/v1/cutscene-collection")
    } Then {
        statusCode(200)
    } Extract {
        jsonPath()
    }

    // 잔액만 주는 API가 없어 장바구니 결제 정보의 보유 코인을 읽는다.
    private fun getBalance(): Int = Given {
        spec(RequestSpecs.createAuthorizedSpec())
    } When {
        get("/api/v1/shop/cart")
    } Then {
        statusCode(200)
    } Extract {
        path("summary.balance")
    }

    companion object {
        private val ALL_RARE_CUTSCENE_IDS = listOf(
            "COSMIC_TASTE",
            "GIANT_NYUMMY",
            "LUCKY_NYUMMY",
            "ALL_STARS",
            "ROYAL_FEAST",
            "PUDDING_DETECTIVE",
        )
    }
}
