package com.dandi.nyummy.meal.controller

import com.dandi.nyummy.auth.enum.AuthProvider
import com.dandi.nyummy.auth.repository.TokenInvalidationRepository
import com.dandi.nyummy.image.dto.UploadedImageContentResult
import com.dandi.nyummy.image.dto.UploadedImageResult
import com.dandi.nyummy.image.service.ImageService
import com.dandi.nyummy.meal.dto.MealFoodRecognitionResult
import com.dandi.nyummy.meal.dto.MealRecognitionOutcome
import com.dandi.nyummy.meal.dto.MealRecognitionResult
import com.dandi.nyummy.meal.dto.Nutrition
import com.dandi.nyummy.meal.dto.NutritionAnalysisResult
import com.dandi.nyummy.meal.entity.Icon
import com.dandi.nyummy.meal.entity.Meal
import com.dandi.nyummy.meal.entity.MealFood
import com.dandi.nyummy.meal.enum.MealAnalysisVersion
import com.dandi.nyummy.meal.enum.MealInputCategory
import com.dandi.nyummy.meal.enum.MealStatus
import com.dandi.nyummy.meal.repository.IconRepository
import com.dandi.nyummy.meal.repository.MealAnalysisJobRepository
import com.dandi.nyummy.meal.repository.MealFoodRepository
import com.dandi.nyummy.meal.repository.MealRepository
import com.dandi.nyummy.meal.service.MealRecognitionService
import com.dandi.nyummy.security.jwt.JwtProvider
import com.dandi.nyummy.user.entity.Profile
import com.dandi.nyummy.user.entity.User
import com.dandi.nyummy.user.repository.ProfileRepository
import com.dandi.nyummy.user.repository.UserRepository
import com.jayway.jsonpath.JsonPath
import io.mockk.every
import io.mockk.mockk
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.mysql.MySQLContainer
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `/api/v1/meals`와 앱이 아직 부르는 `/api/v2/meals`가 같은 동작을 하는지, 옛 식사 기록 API로 만든 V1 식사를
 * 앱이 지금 부르는 방식으로 계속 쓸 수 있는지 보안 필터부터 DB까지 거쳐 확인한다.
 * 외부 시스템(S3, Gemini, Redis)은 mock으로 막는다.
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MealControllerIntegrationTest @Autowired constructor(
    private val mockMvc: MockMvc,
    private val jwtProvider: JwtProvider,
    private val userRepository: UserRepository,
    private val profileRepository: ProfileRepository,
    private val mealRepository: MealRepository,
    private val mealFoodRepository: MealFoodRepository,
    private val mealAnalysisJobRepository: MealAnalysisJobRepository,
    private val iconRepository: IconRepository,
    @param:Qualifier("requestMappingHandlerMapping")
    private val handlerMapping: RequestMappingHandlerMapping,
) {
    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val mysql = MySQLContainer("mysql:8.4.9")
            .withDatabaseName("nyummy_test")
            .withUsername("test")
            .withPassword("test")

        private const val V1_PATH = "/api/v1/meals"
        private const val V2_PATH = "/api/v2/meals"
        private val PATHS = listOf(V1_PATH, V2_PATH)
        private val MEAL_ZONE: ZoneId = ZoneId.of("Asia/Seoul")
    }

    @TestConfiguration
    class MockConfig {
        @Bean
        @Primary
        fun mockImageService(): ImageService = mockk {
            every { createImageUrl(any()) } answers { "https://image.test/${firstArg<String>()}" }
            every { confirmUploadContent(any(), any(), any(), any()) } answers {
                UploadedImageContentResult(UploadedImageResult(thirdArg(), null), byteArrayOf(1), "image/jpeg")
            }
        }

        @Bean
        @Primary
        fun mockMealRecognitionService(): MealRecognitionService = mockk {
            every { recognizeMeal(any(), any(), any(), any()) } returns MealRecognitionOutcome.Recognized(
                MealRecognitionResult(
                    inputCategory = MealInputCategory.FOOD_PHOTO,
                    name = "불고기 백반",
                    foods = listOf(MealFoodRecognitionResult(name = "불고기"), MealFoodRecognitionResult(name = "잡곡밥")),
                    model = "gemini-recognition-test",
                    promptVersion = "v1",
                ),
            )
        }

        @Bean
        @Primary
        fun mockTokenInvalidationRepository(): TokenInvalidationRepository = mockk {
            every { findInvalidatedAt(any()) } returns null
        }
    }

    private data class Response(val status: Int, val body: String) {
        fun <T> read(path: String): T = JsonPath.read(body, path)
    }

    private fun createUserId(): Long {
        val email = "${UUID.randomUUID()}@nyummy.co.kr"
        val userId = userRepository.save(User(provider = AuthProvider.EMAIL, email = email)).id
        profileRepository.save(Profile(userId = userId))
        return userId
    }

    private fun sendRequest(
        method: HttpMethod,
        path: String,
        userId: Long?,
        body: String? = null,
        queryParams: Map<String, String> = emptyMap(),
    ): Response {
        val request = MockMvcRequestBuilders.request(method, path)
        queryParams.forEach { (name, value) -> request.queryParam(name, value) }
        userId?.let { request.header(HttpHeaders.AUTHORIZATION, "Bearer ${jwtProvider.createAccessToken(it)}") }
        body?.let { request.contentType(MediaType.APPLICATION_JSON).content(it) }
        val response = mockMvc.perform(request).andReturn().response
        return Response(response.status, response.getContentAsString(Charsets.UTF_8))
    }

    private fun assertError(status: Int, code: String, response: Response) {
        assertEquals(status, response.status, response.body)
        assertEquals(code, response.read("$.code"))
    }

    /** 옛 식사 기록 API로 만들어 분석까지 끝난 V1 식사. 그때 만든 행처럼 분석 버전이 비어 있다. */
    private fun createV1Meal(userId: Long, status: MealStatus = MealStatus.COMPLETED): Meal {
        val iconId = iconRepository.save(Icon(name = UUID.randomUUID().toString(), imageUrl = "https://cdn.test")).id
        val meal = Meal(
            status = status,
            imageKey = "meals/$userId/${UUID.randomUUID()}.jpg",
            mealAt = Instant.now(),
            userId = userId,
        )
        if (status == MealStatus.COMPLETED) {
            meal.updateAnalysisResult(
                NutritionAnalysisResult(
                    name = "김밥",
                    nutrition = Nutrition(calory = 520, carbs = 60, protein = 25, fat = 18),
                    catComment = "맛있겠다냥",
                    iconId = iconId,
                ),
            )
        }
        return mealRepository.save(meal)
    }

    private fun createCompletedV2Meal(userId: Long): Meal {
        val meal = mealRepository.save(
            Meal(
                status = MealStatus.COMPLETED,
                imageKey = "meals/$userId/${UUID.randomUUID()}.jpg",
                mealAt = Instant.now(),
                userId = userId,
                analysisVersion = MealAnalysisVersion.V2,
                isCutsceneEligible = true,
            ).apply {
                updateName("불고기 백반")
                updateNutrition(Nutrition(calory = 825, carbs = 88, protein = 44, fat = 31))
            },
        )
        mealFoodRepository.save(MealFood(meal.id, null, 1, "불고기", BigDecimal("1.5")))
        return meal
    }

    @Test
    fun `이름 수정과 영양 수정을 빼면 v1과 v2 경로가 같은 메서드로 들어간다`() {
        val handlers = handlerMapping.handlerMethods.flatMap { (mapping, handler) ->
            mapping.patternValues.flatMap { pattern ->
                mapping.methodsCondition.methods.map { method -> "$method $pattern" to handler.method }
            }
        }.toMap()
        val v1Handlers = handlers.filterKeys { V1_PATH in it }.mapKeys { it.key.replace(V1_PATH, "") }
        val v2Handlers = handlers.filterKeys { V2_PATH in it }.mapKeys { it.key.replace(V2_PATH, "") }

        assertEquals(setOf("PATCH /{mealId}/nutrition"), v1Handlers.keys - v2Handlers.keys)
        assertEquals(emptySet(), v2Handlers.keys - v1Handlers.keys)
        assertEquals(setOf("PUT /{mealId}"), v2Handlers.filter { (key, method) -> v1Handlers[key] != method }.keys)
    }

    @Test
    fun `두 경로 모두 식사를 기록하면 음식 줄을 주고 음식 목록 보내기, 상태 조회, 취소까지 이어진다`() {
        val createdKeys = PATHS.map { path ->
            val userId = createUserId()

            val created = sendRequest(HttpMethod.POST, path, userId, """{"imageKey": "meals/$userId/photo.jpg"}""")
            assertEquals(200, created.status, created.body)
            assertEquals("CONFIRMING", created.read("$.status"))
            assertEquals("불고기 백반", created.read("$.name"))
            assertEquals(listOf("불고기", "잡곡밥"), created.read("$.foods[*].name"))
            assertNotNull(created.read<String?>("$.rewardBoxCategory"))
            val mealId = created.read<Int>("$.id")
            val savedMeal = mealRepository.findById(mealId.toLong()).orElseThrow()
            assertEquals(MealAnalysisVersion.V2, savedMeal.analysisVersion)
            assertTrue(savedMeal.isCutsceneEligible)

            val duplicated = sendRequest(HttpMethod.POST, path, userId, """{"imageKey": "meals/$userId/photo.jpg"}""")
            assertError(409, "api.meal.duplicateImageKey", duplicated)

            val foods = """{"foods": [{"mealFoodId": null, "name": "제육볶음", "portion": 1.0}]}"""
            val updated = sendRequest(HttpMethod.PUT, "$path/$mealId/foods", userId, foods)
            assertEquals(200, updated.status, updated.body)
            assertEquals("WAITING", updated.read("$.status"))
            assertEquals("WAITING", sendRequest(HttpMethod.GET, "$path/$mealId/analysis", userId).read("$.status"))
            val meal = sendRequest(HttpMethod.GET, "$path/$mealId", userId)
            assertEquals(listOf("제육볶음"), meal.read("$.foods[*].name"))

            assertEquals(204, sendRequest(HttpMethod.POST, "$path/$mealId/cancel", userId).status)
            assertError(404, "api.meal.notFound", sendRequest(HttpMethod.GET, "$path/$mealId", userId))
            assertTrue(mealAnalysisJobRepository.findAll().none { it.mealId == mealId.toLong() })

            created.read<Map<String, Any?>>("$").keys
        }

        assertEquals(createdKeys.first(), createdKeys.last())
    }

    @Test
    fun `두 경로의 단건, 하루 목록, 월간 캘린더 응답이 같고 하루 목록에 V1 식사도 나온다`() {
        val userId = createUserId()
        val v1Meal = createV1Meal(userId)
        val v2Meal = createCompletedV2Meal(userId)
        val today = Instant.now().atZone(MEAL_ZONE).toLocalDate()
        val month = mapOf("year" to today.year.toString(), "month" to today.monthValue.toString())
        val requests = listOf(
            "/${v1Meal.id}" to emptyMap(),
            "/${v2Meal.id}" to emptyMap(),
            "/daily" to month + ("day" to today.dayOfMonth.toString()),
            "/monthly" to month,
        )

        requests.forEach { (path, queryParams) ->
            val (v1Response, v2Response) = PATHS.map {
                sendRequest(HttpMethod.GET, it + path, userId, queryParams = queryParams)
            }
            assertEquals(200, v1Response.status, v1Response.body)
            assertEquals(v1Response, v2Response, path)
        }

        val daily = sendRequest(HttpMethod.GET, "$V1_PATH/daily", userId, queryParams = requests[2].second)
        val versions = daily.read<List<Map<String, Any>>>("$.meals").associate { it["mealId"] to it["analysisVersion"] }
        assertEquals(mapOf<Any?, Any?>(v1Meal.id.toInt() to "V1", v2Meal.id.toInt() to "V2"), versions)
    }

    // 앱의 V1 식사 상세 화면은 조회, 이름 수정(?name=), 삭제를 모두 v1 경로로 부른다.
    @Test
    fun `V1 식사는 앱의 상세 화면이 부르는 v1 경로로 조회하고 이름을 고치고 지울 수 있다`() {
        val userId = createUserId()
        val meal = createV1Meal(userId)

        val found = sendRequest(HttpMethod.GET, "$V1_PATH/${meal.id}", userId)
        assertEquals(200, found.status, found.body)
        assertEquals("V1", found.read("$.analysisVersion"))
        assertEquals("COMPLETED", found.read("$.status"))
        assertEquals("김밥", found.read("$.name"))
        assertEquals(mapOf("calory" to 520, "carbs" to 60, "protein" to 25, "fat" to 18), found.read("$.nutrition"))
        assertEquals("맛있겠다냥", found.read("$.catComment"))
        assertEquals("https://image.test/${meal.imageKey}", found.read("$.imageUrl"))
        assertNull(found.read<Any?>("$.foods"))
        assertEquals(false, found.read("$.canClaimCutscene"))

        val renamed =
            sendRequest(HttpMethod.PUT, "$V1_PATH/${meal.id}", userId, queryParams = mapOf("name" to "참치김밥"))
        assertEquals(200, renamed.status, renamed.body)
        assertEquals("참치김밥", renamed.read("$.name"))
        assertEquals("참치김밥", mealRepository.findById(meal.id).orElseThrow().name)

        assertEquals(204, sendRequest(HttpMethod.DELETE, "$V1_PATH/${meal.id}", userId).status)
        assertError(404, "api.meal.notFound", sendRequest(HttpMethod.GET, "$V1_PATH/${meal.id}", userId))
    }

    @Test
    fun `이름 수정은 v1이 쿼리로, v2가 1~20자 본문으로 받고 응답은 같은 모양이다`() {
        val userId = createUserId()
        val meal = createCompletedV2Meal(userId)

        val byQuery = sendRequest(HttpMethod.PUT, "$V1_PATH/${meal.id}", userId, queryParams = mapOf("name" to "점심"))
        val byBody = sendRequest(HttpMethod.PUT, "$V2_PATH/${meal.id}", userId, """{"name": "저녁"}""")

        assertEquals("점심", byQuery.read("$.name"))
        assertEquals("저녁", byBody.read("$.name"))
        assertEquals(byQuery.read<Map<String, Any?>>("$").keys, byBody.read<Map<String, Any?>>("$").keys)

        // 두 방식은 서로 바꿔 쓸 수 없다. 거부된 요청은 이름을 바꾸지 않는다.
        val rejected = listOf(
            sendRequest(HttpMethod.PUT, "$V1_PATH/${meal.id}", userId, """{"name": "간식"}"""),
            sendRequest(HttpMethod.PUT, "$V2_PATH/${meal.id}", userId, queryParams = mapOf("name" to "간식")),
            sendRequest(HttpMethod.PUT, "$V2_PATH/${meal.id}", userId, """{"name": "${"가".repeat(21)}"}"""),
        )
        rejected.forEach { assertEquals(400, it.status, it.body) }
        assertEquals("저녁", mealRepository.findById(meal.id).orElseThrow().name)
    }

    @Test
    fun `두 경로 모두 실패한 V1 식사를 재분석하면 종류 없는 분석 작업을 쌓고 WAITING으로 응답한다`() {
        PATHS.forEach { path ->
            val userId = createUserId()
            val meal = createV1Meal(userId, MealStatus.FAILED)

            val response = sendRequest(HttpMethod.POST, "$path/${meal.id}/analysis", userId)

            assertEquals(200, response.status, response.body)
            assertEquals("WAITING", response.read("$.status"))
            assertNull(mealAnalysisJobRepository.findAll().single { it.mealId == meal.id }.category)
        }
    }

    @Test
    fun `어느 경로로 컷신을 받아도 한 식사에 한 번이고 다시 부르면 처음 받은 컷신을 준다`() {
        PATHS.zip(PATHS.reversed()).forEach { (firstPath, secondPath) ->
            val userId = createUserId()
            val meal = createCompletedV2Meal(userId)
            assertEquals(
                true,
                sendRequest(HttpMethod.GET, "$firstPath/${meal.id}", userId).read("$.canClaimCutscene"),
            )

            val claimed = sendRequest(HttpMethod.POST, "$firstPath/${meal.id}/cutscene", userId)
            assertEquals(200, claimed.status, claimed.body)
            assertEquals(true, claimed.read("$.isFirst"))
            val claimedAgain = sendRequest(HttpMethod.POST, "$secondPath/${meal.id}/cutscene", userId)

            assertEquals(claimed, claimedAgain)
            assertEquals(
                claimed.read<Int>("$.cutsceneId").toLong(),
                mealRepository.findById(meal.id).orElseThrow().cutsceneId,
            )
        }
    }

    @Test
    fun `V1 식사는 어느 경로로도 컷신을 받을 수 없다`() {
        val userId = createUserId()
        val meal = createV1Meal(userId)

        PATHS.forEach { path ->
            val response = sendRequest(HttpMethod.POST, "$path/${meal.id}/cutscene", userId)

            assertNotEquals(200, response.status)
            assertEquals("api.cutscene.notClaimable", response.read("$.code"))
        }
        assertNull(mealRepository.findById(meal.id).orElseThrow().cutsceneId)
    }

    @Test
    fun `두 경로 모두 로그인하지 않으면 401이고 남의 식사면 403이다`() {
        val meal = createCompletedV2Meal(createUserId())
        val otherUserId = createUserId()

        PATHS.forEach { path ->
            assertEquals(401, sendRequest(HttpMethod.GET, "$path/${meal.id}", userId = null).status)
            assertError(403, "api.auth.forbidden", sendRequest(HttpMethod.GET, "$path/${meal.id}", otherUserId))
            assertError(403, "api.auth.forbidden", sendRequest(HttpMethod.DELETE, "$path/${meal.id}", otherUserId))
        }
        assertNull(mealRepository.findById(meal.id).orElseThrow().deletedAt)
    }
}
