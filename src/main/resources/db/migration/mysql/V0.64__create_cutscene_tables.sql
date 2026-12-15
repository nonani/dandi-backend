-- 컷신 목록: 묶음 7개와 컷신 59편. 지금까지 앱(Android MealCutscene)이 갖던 목록을 서버로 옮긴다.
--
-- 컷신 id는 숫자이고 앱 안의 그림·CDN 경로(cutscenes/{id}/...)와 맞추는 키라 한 번 정하면 바꾸지 않는다.
-- 처음 59편은 묶음 순서로 매겼고(평소 1-12, 아침 13-24, 점심 25-32, 저녁 33-40, 야식 41-50, 희귀 51-56, 요일 57-59), 새 편은 60부터 붙인다.
-- name은 관리용 한국어 이름이다. 앱에 보여 줄 이름(한·일·영)은 도감을 만들 때 따로 더한다.
--
-- 테이블 추가라 구버전은 이 테이블을 모른 채 그대로 동작하고, 롤백해도 남은 테이블이 기동을 막지 않는다.

-- cutscene_bundles: 컷신 묶음과 뽑는 조건. 시각은 Asia/Seoul의 시(0~23)이고 [start_hour, end_hour) 반개구간이다.
-- end_hour가 start_hour보다 작으면 자정을 넘는다(야식 21시 ~ 5시).
-- pick_rate가 있는 묶음은 시간대 묶음보다 먼저 0~100 퍼센트로 뽑는다(희귀 10, 요일 20). 순서는 display_order다.
-- 시각도 pick_rate도 없는 묶음(평소)은 다른 묶음이 정해지지 않을 때 쓰는 기본 묶음이고 하나만 둔다.
-- is_everyday_mixed는 그 시간대에 기본 묶음과 섞어 고르는지다(점심·저녁).
CREATE TABLE cutscene_bundles
(
    id                VARCHAR(20) PRIMARY KEY,
    display_order     INT         NOT NULL,
    name              VARCHAR(30) NOT NULL,
    start_hour        INT         NULL,
    end_hour          INT         NULL,
    pick_rate         INT         NULL,
    is_everyday_mixed BOOLEAN     NOT NULL DEFAULT FALSE,
    CONSTRAINT uk_cutscene_bundles_display_order UNIQUE (display_order)
);

-- cutscenes: 컷신 한 편. display_order는 묶음 안의 순서다.
-- days_of_week·start_hour·end_hour는 그 편만 나오는 요일(DayOfWeek 이름의 JSON 배열)과 시각이다. 비어 있으면 요일·시각을 가리지 않는다.
-- 지금은 요일 묶음 3편만 쓴다.
CREATE TABLE cutscenes
(
    id            BIGINT PRIMARY KEY,
    bundle_id     VARCHAR(20) NOT NULL,
    display_order INT         NOT NULL,
    name          VARCHAR(30) NOT NULL,
    days_of_week  JSON        NULL,
    start_hour    INT         NULL,
    end_hour      INT         NULL,
    CONSTRAINT uk_cutscenes_bundle_id_display_order UNIQUE (bundle_id, display_order),
    CONSTRAINT fk_cutscenes_cutscene_bundle FOREIGN KEY (bundle_id) REFERENCES cutscene_bundles (id)
);

INSERT INTO cutscene_bundles (id, display_order, name, start_hour, end_hour, pick_rate, is_everyday_mixed)
VALUES ('EVERYDAY', 1, '평소의 순간', NULL, NULL, NULL, FALSE),
       ('MORNING', 2, '아침의 순간', 5, 11, NULL, FALSE),
       ('LUNCH', 3, '점심의 순간', 11, 15, NULL, TRUE),
       ('DINNER', 4, '저녁의 순간', 17, 21, NULL, TRUE),
       ('LATE_NIGHT', 5, '야식의 순간', 21, 5, NULL, FALSE),
       ('RARE', 6, '희귀한 순간', NULL, NULL, 10, FALSE),
       ('WEEKDAY', 7, '요일의 순간', NULL, NULL, 20, FALSE);

INSERT INTO cutscenes (id, bundle_id, display_order, name, days_of_week, start_hour, end_hour)
VALUES
    (1, 'EVERYDAY', 1, '기본 띠욧', NULL, NULL, NULL),
    (2, 'EVERYDAY', 2, '앗뜨거', NULL, NULL, NULL),
    (3, 'EVERYDAY', 3, '길냥이 습격', NULL, NULL, NULL),
    (4, 'EVERYDAY', 4, '미식 평론가', NULL, NULL, NULL),
    (5, 'EVERYDAY', 5, '볼빵빵 햄스터', NULL, NULL, NULL),
    (6, 'EVERYDAY', 6, '시치미 뚝', NULL, NULL, NULL),
    (7, 'EVERYDAY', 7, '다이빙 캐치', NULL, NULL, NULL),
    (8, 'EVERYDAY', 8, '푸드 파이터', NULL, NULL, NULL),
    (9, 'EVERYDAY', 9, '먹스타그램', NULL, NULL, NULL),
    (10, 'EVERYDAY', 10, '젓가락 대작전', NULL, NULL, NULL),
    (11, 'EVERYDAY', 11, '매운맛', NULL, NULL, NULL),
    (12, 'EVERYDAY', 12, '끝없는 면', NULL, NULL, NULL),
    (13, 'MORNING', 1, '잠 깨는 맛', NULL, NULL, NULL),
    (14, 'MORNING', 2, '이불 밖은 위험해', NULL, NULL, NULL),
    (15, 'MORNING', 3, '지각 토스트', NULL, NULL, NULL),
    (16, 'MORNING', 4, '우유 콧수염', NULL, NULL, NULL),
    (17, 'MORNING', 5, '시리얼 대홍수', NULL, NULL, NULL),
    (18, 'MORNING', 6, '식빵 굽는 아침', NULL, NULL, NULL),
    (19, 'MORNING', 7, '쌍란', NULL, NULL, NULL),
    (20, 'MORNING', 8, '기지개', NULL, NULL, NULL),
    (21, 'MORNING', 9, '집사 깨우기', NULL, NULL, NULL),
    (22, 'MORNING', 10, '참새 손님', NULL, NULL, NULL),
    (23, 'MORNING', 11, '믹서기 깜짝', NULL, NULL, NULL),
    (24, 'MORNING', 12, '밥 먹고 가!', NULL, NULL, NULL),
    (25, 'LUNCH', 1, '메뉴 룰렛', NULL, NULL, NULL),
    (26, 'LUNCH', 2, '맛집 웨이팅', NULL, NULL, NULL),
    (27, 'LUNCH', 3, '도시락 뚜껑', NULL, NULL, NULL),
    (28, 'LUNCH', 4, '식곤증', NULL, NULL, NULL),
    (29, 'LUNCH', 5, '국물 한 방울', NULL, NULL, NULL),
    (30, 'LUNCH', 6, '김밥 꽁다리', NULL, NULL, NULL),
    (31, 'LUNCH', 7, '샐러드의 반전', NULL, NULL, NULL),
    (32, 'LUNCH', 8, '회전초밥', NULL, NULL, NULL),
    (33, 'DINNER', 1, '퇴근 마중', NULL, NULL, NULL),
    (34, 'DINNER', 2, '고기 굽는 날', NULL, NULL, NULL),
    (35, 'DINNER', 3, '치즈 쭈욱', NULL, NULL, NULL),
    (36, 'DINNER', 4, '밥친구 고르기', NULL, NULL, NULL),
    (37, 'DINNER', 5, '마지막 한 조각', NULL, NULL, NULL),
    (38, 'DINNER', 6, '간 보기', NULL, NULL, NULL),
    (39, 'DINNER', 7, '포장 봉지', NULL, NULL, NULL),
    (40, 'DINNER', 8, '비 오는 날 파전', NULL, NULL, NULL),
    (41, 'LATE_NIGHT', 1, '한밤의 공범', NULL, NULL, NULL),
    (42, 'LATE_NIGHT', 2, '3분이 제일 길다', NULL, NULL, NULL),
    (43, 'LATE_NIGHT', 3, '배달 기다리는 귀', NULL, NULL, NULL),
    (44, 'LATE_NIGHT', 4, '한밤의 ASMR', NULL, NULL, NULL),
    (45, 'LATE_NIGHT', 5, '편의점 삼각김밥', NULL, NULL, NULL),
    (46, 'LATE_NIGHT', 6, '천사와 악마', NULL, NULL, NULL),
    (47, 'LATE_NIGHT', 7, '치킨 다리', NULL, NULL, NULL),
    (48, 'LATE_NIGHT', 8, '포장마차 어묵', NULL, NULL, NULL),
    (49, 'LATE_NIGHT', 9, '달이 호떡으로 보여', NULL, NULL, NULL),
    (50, 'LATE_NIGHT', 10, '야근 메이트', NULL, NULL, NULL),
    (51, 'RARE', 1, '우주의 맛', NULL, NULL, NULL),
    (52, 'RARE', 2, '거대 냐미 출현', NULL, NULL, NULL),
    (53, 'RARE', 3, '복냐미', NULL, NULL, NULL),
    (54, 'RARE', 4, '냐미 올스타', NULL, NULL, NULL),
    (55, 'RARE', 5, '수라상 냐미', NULL, NULL, NULL),
    (56, 'RARE', 6, '명탐정 냐미', NULL, NULL, NULL),
    (57, 'WEEKDAY', 1, '월요일', '["MONDAY"]', NULL, NULL),
    (58, 'WEEKDAY', 2, '금요일', '["FRIDAY"]', NULL, NULL),
    (59, 'WEEKDAY', 3, '주말 브런치', '["SATURDAY", "SUNDAY"]', 9, 14);
