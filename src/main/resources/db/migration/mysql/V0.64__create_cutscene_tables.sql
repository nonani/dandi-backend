-- 냐미 이야기 도감: 사용자가 얻은 컷신과 묶음 보상 받은 기록.
--
-- 컷신과 묶음 목록은 코드(Cutscene·CutsceneBundle enum)에 있고, DB에는 사용자별 기록만 둔다.
-- 기존 사용자의 기록을 채우지 않는다. 모두 빈 도감에서 시작한다.
--
-- 테이블 추가라 구버전은 이 테이블을 모른 채 그대로 동작하고, 롤백해도 남은 테이블이 기동을 막지 않는다.

-- user_cutscenes: 사용자가 얻은 컷신. 같은 컷신은 한 행이고 다시 나와도 바꾸지 않는다.
-- first_meal_id는 처음 만난 식사다. 튜토리얼 식사는 식사 행이 없어 NULL이고, 식사를 지워도 행은 남기므로 FK를 두지 않는다.
-- viewed_at은 상세를 처음 연 때이고, NULL이면 NEW다.
CREATE TABLE user_cutscenes
(
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id       BIGINT       NOT NULL,
    cutscene_id   VARCHAR(30)  NOT NULL,
    first_met_at  TIMESTAMP    NOT NULL,
    first_meal_id BIGINT       NULL,
    viewed_at     TIMESTAMP    NULL,
    CONSTRAINT uk_user_cutscenes_user_id_cutscene_id UNIQUE (user_id, cutscene_id),
    CONSTRAINT fk_user_cutscenes_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

-- cutscene_bundle_rewards: 묶음 보상 받은 기록. 사용자·묶음마다 한 행이고, 유니크 제약이 중복 지급을 막는다.
-- coin_quantity는 받은 때 준 코인이다. 설정이 바뀌어도 그대로다. coin_histories.source_id가 이 행의 id를 가리킨다.
CREATE TABLE cutscene_bundle_rewards
(
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id       BIGINT      NOT NULL,
    bundle_id     VARCHAR(20) NOT NULL,
    coin_quantity INT         NOT NULL,
    claimed_at    TIMESTAMP   NOT NULL,
    CONSTRAINT uk_cutscene_bundle_rewards_user_id_bundle_id UNIQUE (user_id, bundle_id),
    CONSTRAINT fk_cutscene_bundle_rewards_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);
