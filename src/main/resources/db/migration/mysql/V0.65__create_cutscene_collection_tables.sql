-- V0.65__create_cutscene_collection_tables.sql

-- 컷신 도감: 사용자가 만난 컷신, 묶음 보상 받은 기록, 앱에 보여 줄 이름·안내 글의 번역.
--
-- 테이블 추가와 nullable 컬럼 추가라 구버전은 이 변경을 모른 채 그대로 동작하고, 롤백해도 남은 것이 기동을 막지 않는다.

-- user_cutscenes: 사용자가 만난 컷신. 사용자와 컷신마다 한 행이고 처음 만났을 때만 넣는다.
-- first_meal_id는 처음 만난 식사다. 식사를 지워도 기록은 남아야 해서 FK를 두지 않는다.
-- 튜토리얼에서 만난 기본 컷신은 meals 행이 없어(튜토리얼은 식사 기록을 만들지 않는다) NULL이다.
-- viewed_at은 도감에서 상세를 처음 연 시각이다. NULL이면 NEW로 보인다.
-- 회원 탈퇴는 소프트 삭제라 users 행이 남으므로, 탈퇴 처리에서 이 사용자의 행을 직접 지운다.
CREATE TABLE user_cutscenes
(
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id       BIGINT    NOT NULL,
    cutscene_id   BIGINT    NOT NULL,
    first_met_at  TIMESTAMP NOT NULL,
    first_meal_id BIGINT    NULL,
    viewed_at     TIMESTAMP NULL,
    CONSTRAINT uk_user_cutscenes_user_id_cutscene_id UNIQUE (user_id, cutscene_id),
    CONSTRAINT fk_user_cutscenes_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_cutscenes_cutscene FOREIGN KEY (cutscene_id) REFERENCES cutscenes (id)
);

-- cutscene_bundle_rewards: 묶음을 다 모아 보상을 받은 기록. 사용자와 묶음마다 한 행이다.
-- coin_quantity는 받을 때 준 코인이다. 설정이 바뀌어도 받은 기록은 그대로 보여 준다.
CREATE TABLE cutscene_bundle_rewards
(
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id       BIGINT      NOT NULL,
    bundle_id     VARCHAR(20) NOT NULL,
    coin_quantity INT         NOT NULL,
    claimed_at    TIMESTAMP   NOT NULL,
    CONSTRAINT uk_cutscene_bundle_rewards_user_id_bundle_id UNIQUE (user_id, bundle_id),
    CONSTRAINT fk_cutscene_bundle_rewards_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_cutscene_bundle_rewards_cutscene_bundle FOREIGN KEY (bundle_id) REFERENCES cutscene_bundles (id)
);

-- 앱에 보여 줄 문구. 원본(한국어)은 원래 컬럼에 두고 번역은 언어 코드(ja·en)를 키로 JSON에 담는다(V0.57과 같은 방식).
-- 문구는 Android 도감 화면(dandi-android PR #615)의 한·일·영 문구를 그대로 옮겼다.
-- cutscenes.name은 이미 앱에 보여 줄 한국어 이름과 같아 번역만 더한다.
-- locked_description은 아직 못 만난 칸에 보여 줄 안내 글이고 묶음마다 하나다.
-- 구버전과 같이 돌도록 nullable로 더했다. 새 묶음을 넣는 마이그레이션은 이 값과 번역도 함께 채운다.
ALTER TABLE cutscenes
    ADD COLUMN name_translations JSON NULL,
    ALGORITHM = INSTANT;

ALTER TABLE cutscene_bundles
    ADD COLUMN locked_description              VARCHAR(200) NULL,
    ADD COLUMN locked_description_translations JSON         NULL,
    ALGORITHM = INSTANT;

UPDATE cutscenes c
    JOIN (
        SELECT 1 AS id, '{"ja": "いつものティヨッ", "en": "Classic Tiyot"}' AS translations
        UNION ALL SELECT 2, '{"ja": "あちちっ", "en": "Too Hot!"}'
        UNION ALL SELECT 3, '{"ja": "のらねこ襲来", "en": "Stray Cat Raid"}'
        UNION ALL SELECT 4, '{"ja": "グルメ評論家", "en": "Food Critic"}'
        UNION ALL SELECT 5, '{"ja": "ほっぺぱんぱんハムスター", "en": "Hamster Cheeks"}'
        UNION ALL SELECT 6, '{"ja": "知らんぷり", "en": "Sneaky Bite"}'
        UNION ALL SELECT 7, '{"ja": "ダイビングキャッチ", "en": "Diving Catch"}'
        UNION ALL SELECT 8, '{"ja": "フードファイター", "en": "Food Fighter"}'
        UNION ALL SELECT 9, '{"ja": "メシスタグラム", "en": "Foodstagram"}'
        UNION ALL SELECT 10, '{"ja": "おはし大作戦", "en": "Chopstick Challenge"}'
        UNION ALL SELECT 11, '{"ja": "激辛", "en": "Spicy!"}'
        UNION ALL SELECT 12, '{"ja": "終わらない麺", "en": "Endless Noodle"}'
        UNION ALL SELECT 13, '{"ja": "目が覚める味", "en": "Wake-Up Taste"}'
        UNION ALL SELECT 14, '{"ja": "おふとんの外は危険", "en": "Blanket Burrito"}'
        UNION ALL SELECT 15, '{"ja": "遅刻トースト", "en": "Late Toast"}'
        UNION ALL SELECT 16, '{"ja": "ミルクのおひげ", "en": "Milk Mustache"}'
        UNION ALL SELECT 17, '{"ja": "シリアル大洪水", "en": "Cereal Flood"}'
        UNION ALL SELECT 18, '{"ja": "香箱座りの朝", "en": "Loaf Morning"}'
        UNION ALL SELECT 19, '{"ja": "ふたご卵", "en": "Double Yolk"}'
        UNION ALL SELECT 20, '{"ja": "のびのび", "en": "Morning Stretch"}'
        UNION ALL SELECT 21, '{"ja": "飼い主おこし", "en": "Wake the Owner"}'
        UNION ALL SELECT 22, '{"ja": "スズメのお客さん", "en": "Sparrow Guest"}'
        UNION ALL SELECT 23, '{"ja": "ミキサーにびっくり", "en": "Blender Scare"}'
        UNION ALL SELECT 24, '{"ja": "食べてから行って！", "en": "Eat Before You Go!"}'
        UNION ALL SELECT 25, '{"ja": "メニュールーレット", "en": "Menu Roulette"}'
        UNION ALL SELECT 26, '{"ja": "人気店の行列", "en": "Lunch Line"}'
        UNION ALL SELECT 27, '{"ja": "お弁当のふた", "en": "Lunchbox Reveal"}'
        UNION ALL SELECT 28, '{"ja": "食後のねむけ", "en": "Food Coma"}'
        UNION ALL SELECT 29, '{"ja": "スープのひとしずく", "en": "Soup Splash"}'
        UNION ALL SELECT 30, '{"ja": "キンパのはしっこ", "en": "Gimbap End"}'
        UNION ALL SELECT 31, '{"ja": "サラダのどんでん返し", "en": "Salad Twist"}'
        UNION ALL SELECT 32, '{"ja": "回転寿司", "en": "Sushi Belt"}'
        UNION ALL SELECT 33, '{"ja": "おかえりお出迎え", "en": "Welcome Home"}'
        UNION ALL SELECT 34, '{"ja": "焼肉の日", "en": "Grill Day"}'
        UNION ALL SELECT 35, '{"ja": "チーズのびーる", "en": "Cheese Pull"}'
        UNION ALL SELECT 36, '{"ja": "ごはんのおとも選び", "en": "Meal Show"}'
        UNION ALL SELECT 37, '{"ja": "最後のひと切れ", "en": "Last Piece"}'
        UNION ALL SELECT 38, '{"ja": "味見", "en": "Taste Test"}'
        UNION ALL SELECT 39, '{"ja": "テイクアウトの袋", "en": "Takeout Bag"}'
        UNION ALL SELECT 40, '{"ja": "雨の日のチヂミ", "en": "Rainy Day Pajeon"}'
        UNION ALL SELECT 41, '{"ja": "真夜中の共犯", "en": "Midnight Accomplice"}'
        UNION ALL SELECT 42, '{"ja": "3分がいちばん長い", "en": "Ramen Countdown"}'
        UNION ALL SELECT 43, '{"ja": "出前を待つ耳", "en": "Delivery Ears"}'
        UNION ALL SELECT 44, '{"ja": "真夜中のASMR", "en": "Midnight ASMR"}'
        UNION ALL SELECT 45, '{"ja": "コンビニおにぎり", "en": "Convenience Store"}'
        UNION ALL SELECT 46, '{"ja": "天使と悪魔", "en": "Angel and Devil"}'
        UNION ALL SELECT 47, '{"ja": "チキンの足", "en": "Drumstick Share"}'
        UNION ALL SELECT 48, '{"ja": "屋台のおでん", "en": "Fish Cake Cart"}'
        UNION ALL SELECT 49, '{"ja": "月がホットクに見える", "en": "Hotteok Moon"}'
        UNION ALL SELECT 50, '{"ja": "残業メイト", "en": "Overtime Mate"}'
        UNION ALL SELECT 51, '{"ja": "宇宙の味", "en": "Cosmic Taste"}'
        UNION ALL SELECT 52, '{"ja": "巨大ニャミ出現", "en": "Giant Nyummy"}'
        UNION ALL SELECT 53, '{"ja": "招きニャミ", "en": "Lucky Nyummy"}'
        UNION ALL SELECT 54, '{"ja": "ニャミオールスター", "en": "Nyummy All-Stars"}'
        UNION ALL SELECT 55, '{"ja": "王様のごちそうニャミ", "en": "Royal Feast"}'
        UNION ALL SELECT 56, '{"ja": "名探偵ニャミ", "en": "Detective Nyummy"}'
        UNION ALL SELECT 57, '{"ja": "月曜日", "en": "Monday Blues"}'
        UNION ALL SELECT 58, '{"ja": "金曜日", "en": "Friday Party"}'
        UNION ALL SELECT 59, '{"ja": "週末ブランチ", "en": "Weekend Brunch"}'
    ) t ON t.id = c.id
SET c.name_translations = t.translations;

UPDATE cutscene_bundles SET locked_description = '식사를 기록하면 만날 수 있어요.', locked_description_translations = '{"ja": "ごはんを記録すると会えます。", "en": "Log a meal to meet this one."}' WHERE id = 'EVERYDAY';
UPDATE cutscene_bundles SET locked_description = '아침 식사를 기록하면 만날 수 있어요.', locked_description_translations = '{"ja": "朝ごはんを記録すると会えます。", "en": "Log a morning meal to meet this one."}' WHERE id = 'MORNING';
UPDATE cutscene_bundles SET locked_description = '점심 식사를 기록하면 만날 수 있어요.', locked_description_translations = '{"ja": "お昼ごはんを記録すると会えます。", "en": "Log a lunch to meet this one."}' WHERE id = 'LUNCH';
UPDATE cutscene_bundles SET locked_description = '저녁 식사를 기록하면 만날 수 있어요.', locked_description_translations = '{"ja": "夜ごはんを記録すると会えます。", "en": "Log a dinner to meet this one."}' WHERE id = 'DINNER';
UPDATE cutscene_bundles SET locked_description = '밤늦게 식사를 기록하면 만날 수 있어요.', locked_description_translations = '{"ja": "夜おそくにごはんを記録すると会えます。", "en": "Log a late-night meal to meet this one."}' WHERE id = 'LATE_NIGHT';
UPDATE cutscene_bundles SET locked_description = '식사를 기록하다 보면 아주 가끔 만나요.', locked_description_translations = '{"ja": "ごはんを記録していると、ごくたまに会えます。", "en": "Keep logging meals. This one shows up once in a while."}' WHERE id = 'RARE';
UPDATE cutscene_bundles SET locked_description = '특정 요일에 식사를 기록하면 만날 수 있어요.', locked_description_translations = '{"ja": "決まった曜日にごはんを記録すると会えます。", "en": "Log a meal on certain days to meet this one."}' WHERE id = 'WEEKDAY';
