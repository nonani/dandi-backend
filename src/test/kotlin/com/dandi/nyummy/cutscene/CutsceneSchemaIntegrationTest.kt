package com.dandi.nyummy.cutscene

import com.dandi.nyummy.cutscene.repository.CutsceneBundleRepository
import com.dandi.nyummy.cutscene.repository.CutsceneRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.dao.DataAccessException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.mysql.MySQLContainer
import java.time.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** V0.64 마이그레이션이 넣은 컷신 목록을 실제 MySQL에서 확인한다. */
@Testcontainers
@SpringBootTest
@ActiveProfiles("test")
class CutsceneSchemaIntegrationTest @Autowired constructor(
    private val jdbcTemplate: JdbcTemplate,
    private val cutsceneRepository: CutsceneRepository,
    private val cutsceneBundleRepository: CutsceneBundleRepository,
) {
    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val mysql = MySQLContainer(
            "mysql:8.4.9",
        ).withDatabaseName("nyummy_test").withUsername("test").withPassword("test")
    }

    @Test
    fun `묶음 7개와 묶음별 컷신 수가 id 표와 같다`() {
        val counts = jdbcTemplate.queryForList(
            "SELECT b.id, b.display_order, COUNT(c.id) AS cnt, MIN(c.id) AS min_id, MAX(c.id) AS max_id " +
                "FROM cutscene_bundles b JOIN cutscenes c ON c.bundle_id = b.id GROUP BY b.id, b.display_order ORDER BY b.display_order",
        ).map {
            listOf(
                it["id"],
                (it["cnt"] as Number).toInt(),
                (it["min_id"] as Number).toInt(),
                (it["max_id"] as Number).toInt(),
            )
        }
        assertEquals(
            listOf(
                listOf("EVERYDAY", 12, 1, 12),
                listOf("MORNING", 12, 13, 24),
                listOf("LUNCH", 8, 25, 32),
                listOf("DINNER", 8, 33, 40),
                listOf("LATE_NIGHT", 10, 41, 50),
                listOf("RARE", 6, 51, 56),
                listOf("WEEKDAY", 3, 57, 59),
            ),
            counts,
        )
    }

    @Test
    fun `59편의 id와 묶음, 순서, 한국어 이름이 확정한 표와 같다`() {
        val namesByBundleId = listOf(
            "EVERYDAY" to listOf(
                "기본 띠욧",
                "앗뜨거",
                "길냥이 습격",
                "미식 평론가",
                "볼빵빵 햄스터",
                "시치미 뚝",
                "다이빙 캐치",
                "푸드 파이터",
                "먹스타그램",
                "젓가락 대작전",
                "매운맛",
                "끝없는 면",
            ),
            "MORNING" to listOf(
                "잠 깨는 맛",
                "이불 밖은 위험해",
                "지각 토스트",
                "우유 콧수염",
                "시리얼 대홍수",
                "식빵 굽는 아침",
                "쌍란",
                "기지개",
                "집사 깨우기",
                "참새 손님",
                "믹서기 깜짝",
                "밥 먹고 가!",
            ),
            "LUNCH" to listOf(
                "메뉴 룰렛",
                "맛집 웨이팅",
                "도시락 뚜껑",
                "식곤증",
                "국물 한 방울",
                "김밥 꽁다리",
                "샐러드의 반전",
                "회전초밥",
            ),
            "DINNER" to listOf(
                "퇴근 마중",
                "고기 굽는 날",
                "치즈 쭈욱",
                "밥친구 고르기",
                "마지막 한 조각",
                "간 보기",
                "포장 봉지",
                "비 오는 날 파전",
            ),
            "LATE_NIGHT" to listOf(
                "한밤의 공범",
                "3분이 제일 길다",
                "배달 기다리는 귀",
                "한밤의 ASMR",
                "편의점 삼각김밥",
                "천사와 악마",
                "치킨 다리",
                "포장마차 어묵",
                "호떡 같은 달",
                "야근 메이트",
            ),
            "RARE" to listOf(
                "우주의 맛",
                "거대 냐미 출현",
                "복냐미",
                "냐미 올스타",
                "수라상 냐미",
                "명탐정 냐미",
            ),
            "WEEKDAY" to listOf(
                "월요일",
                "금요일",
                "주말 브런치",
            ),
        )
        var id = 0L
        val expected = namesByBundleId.flatMap { (bundleId, names) ->
            names.mapIndexed { index, name -> listOf(++id, bundleId, index + 1, name) }
        }

        val actual = cutsceneRepository.findAll().sortedBy { it.id }
            .map { listOf(it.id, it.bundleId, it.displayOrder, it.name) }

        assertEquals(expected, actual)
    }

    @Test
    fun `묶음 안 순서는 1부터 빈틈없이 이어진다`() {
        val gaps = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM (SELECT bundle_id, MAX(display_order) m, COUNT(*) c FROM cutscenes GROUP BY bundle_id) t WHERE m <> c",
            Int::class.java,
        )
        assertEquals(0, gaps)
    }

    @Test
    fun `요일 조건은 요일 3편에만 있고 JSON 배열로 읽힌다`() {
        val rows = jdbcTemplate.queryForList(
            "SELECT id, JSON_LENGTH(days_of_week) n, start_hour, end_hour FROM cutscenes WHERE days_of_week IS NOT NULL ORDER BY id",
        ).map {
            listOf(
                (it["id"] as Number).toInt(),
                (it["n"] as Number).toInt(),
                it["start_hour"]?.toString(),
                it["end_hour"]?.toString(),
            )
        }
        assertEquals(listOf(listOf(57, 1, null, null), listOf(58, 1, null, null), listOf(59, 2, "9", "14")), rows)
    }

    @Test
    fun `묶음 조건이 Android 규칙과 같다`() {
        val rows = jdbcTemplate.queryForList(
            "SELECT id, start_hour, end_hour, pick_rate, is_everyday_mixed FROM cutscene_bundles ORDER BY display_order",
        ).map { r ->
            listOf("id", "start_hour", "end_hour", "pick_rate", "is_everyday_mixed").map { r[it]?.toString() }
        }
        assertEquals(
            listOf(
                listOf("EVERYDAY", null, null, null, "false"),
                listOf("MORNING", "5", "11", null, "false"),
                listOf("LUNCH", "11", "15", null, "true"),
                listOf("DINNER", "17", "21", null, "true"),
                listOf("LATE_NIGHT", "21", "5", null, "false"),
                listOf("RARE", null, null, "10", "false"),
                listOf("WEEKDAY", null, null, "20", "false"),
            ),
            rows,
        )
    }

    @Test
    fun `묶음 보상 코인은 묶음마다 300이고 희귀만 1000이다`() {
        val rows = jdbcTemplate.queryForList(
            "SELECT id, reward_coin_quantity FROM cutscene_bundles ORDER BY display_order",
        ).map { it["id"] to (it["reward_coin_quantity"] as Number).toInt() }

        assertEquals(
            listOf(
                "EVERYDAY" to 300,
                "MORNING" to 300,
                "LUNCH" to 300,
                "DINNER" to 300,
                "LATE_NIGHT" to 300,
                "RARE" to 1000,
                "WEEKDAY" to 300,
            ),
            rows,
        )
        assertEquals(2800, rows.sumOf { it.second })
    }

    @Test
    fun `코인이나 안내 글, 번역을 빠뜨린 묶음과 컷신은 들어가지 않는다`() {
        val bundle = mapOf(
            "id" to "'SEASON'",
            "display_order" to "8",
            "name" to "'x'",
            "reward_coin_quantity" to "300",
            "locked_description" to "'x'",
            "locked_description_translations" to "'{}'",
        )
        listOf("reward_coin_quantity", "locked_description", "locked_description_translations").forEach { missing ->
            val columns = bundle - missing
            val e = assertFailsWith<DataAccessException> {
                jdbcTemplate.update(
                    "INSERT INTO cutscene_bundles (${columns.keys.joinToString()}) VALUES (${columns.values.joinToString()})",
                )
            }
            assertTrue("'$missing' doesn't have a default value" in e.message.orEmpty(), e.message)
        }
        val e = assertFailsWith<DataAccessException> {
            jdbcTemplate.update(
                "INSERT INTO cutscenes (id, bundle_id, display_order, name) VALUES (60, 'EVERYDAY', 13, 'x')",
            )
        }
        assertTrue("'name_translations' doesn't have a default value" in e.message.orEmpty(), e.message)
        assertEquals(7, cutsceneBundleRepository.count())
        assertEquals(59, cutsceneRepository.count())
    }

    @Test
    fun `없는 묶음과 묶음 안 같은 순서는 막힌다`() {
        assertFailsWith<DataIntegrityViolationException> {
            jdbcTemplate.update(
                "INSERT INTO cutscenes (id, bundle_id, display_order, name, name_translations) VALUES (60, 'NONE', 1, 'x', '{}')",
            )
        }
        assertFailsWith<DataIntegrityViolationException> {
            jdbcTemplate.update(
                "INSERT INTO cutscenes (id, bundle_id, display_order, name, name_translations) VALUES (60, 'EVERYDAY', 1, 'x', '{}')",
            )
        }
    }

    @Test
    fun `엔티티로 59편과 요일 조건을 읽는다`() {
        assertEquals(7, cutsceneBundleRepository.findAll().size)
        val cutscenes = cutsceneRepository.findAll().associateBy { it.id }
        assertEquals(59, cutscenes.size)
        assertEquals(listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), cutscenes.getValue(59).daysOfWeek)
        assertEquals(9, cutscenes.getValue(59).startHour)
        assertEquals(null, cutscenes.getValue(1).daysOfWeek)
        assertEquals(10, cutsceneBundleRepository.findById("RARE").get().pickRate)
    }

    @Test
    fun `보상 코인은 0 이하로 넣을 수 없다`() {
        listOf(0, -1).forEach { quantity ->
            val e = assertFailsWith<DataAccessException> {
                jdbcTemplate.update(
                    "INSERT INTO cutscene_bundles (id, display_order, name, reward_coin_quantity, " +
                        "locked_description, locked_description_translations) VALUES ('ZERO', 99, '검사', ?, 'x', '{}')",
                    quantity,
                )
            }
            assertTrue("ck_cutscene_bundles_reward_coin_quantity" in e.message.orEmpty(), e.message)
        }
    }
}
