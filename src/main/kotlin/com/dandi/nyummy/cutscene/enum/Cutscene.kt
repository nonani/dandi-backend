package com.dandi.nyummy.cutscene.enum

/**
 * 식사를 접수하면 재생하는 컷신 59편. 이름은 Android `MealCutscene`의 enum 이름을 대문자와 밑줄로 바꾼 것이고, 앱과 주고받는 id다.
 *
 * 순서는 Android의 묶음 목록 순서와 같다. 묶음 안의 순서가 뽑기 후보 순서이기도 하다.
 * 이름을 바꾸면 user_cutscenes에 저장한 값과 앱의 id가 어긋나므로 바꾸지 않는다.
 *
 * @property bundle 이 컷신이 속한 묶음
 */
enum class Cutscene(val bundle: CutsceneBundle) {
    /** 기본 띠욧 */
    TIYOT(CutsceneBundle.EVERYDAY),

    /** 앗뜨거 */
    HOT_FUU_FUU(CutsceneBundle.EVERYDAY),

    /** 길냥이 습격 */
    STRAY_PARTY(CutsceneBundle.EVERYDAY),

    /** 미식 평론가 */
    FOOD_CRITIC(CutsceneBundle.EVERYDAY),

    /** 볼빵빵 햄스터 */
    HAMSTER_CHEEKS(CutsceneBundle.EVERYDAY),

    /** 시치미 뚝 */
    SNEAKY_BITE(CutsceneBundle.EVERYDAY),

    /** 다이빙 캐치 */
    DIVING_CATCH(CutsceneBundle.EVERYDAY),

    /** 푸드 파이터 */
    FOOD_FIGHTER(CutsceneBundle.EVERYDAY),

    /** 먹스타그램 */
    FOODSTAGRAM(CutsceneBundle.EVERYDAY),

    /** 젓가락 대작전 */
    CHOPSTICK_CHALLENGE(CutsceneBundle.EVERYDAY),

    /** 매운맛 */
    SPICY_FIRE(CutsceneBundle.EVERYDAY),

    /** 끝없는 면 */
    ENDLESS_NOODLE(CutsceneBundle.EVERYDAY),

    /** 잠 깨는 맛 */
    MORNING_WAKE_UP(CutsceneBundle.MORNING),

    /** 이불 밖은 위험해 */
    BLANKET_BURRITO(CutsceneBundle.MORNING),

    /** 지각 토스트 */
    LATE_TOAST(CutsceneBundle.MORNING),

    /** 우유 콧수염 */
    MILK_MUSTACHE(CutsceneBundle.MORNING),

    /** 시리얼 대홍수 */
    CEREAL_FLOOD(CutsceneBundle.MORNING),

    /** 식빵 굽는 아침 */
    LOAF_MORNING(CutsceneBundle.MORNING),

    /** 쌍란 */
    DOUBLE_YOLK(CutsceneBundle.MORNING),

    /** 기지개 */
    MORNING_STRETCH(CutsceneBundle.MORNING),

    /** 집사 깨우기 */
    WAKE_OWNER(CutsceneBundle.MORNING),

    /** 참새 손님 */
    SPARROW_GUEST(CutsceneBundle.MORNING),

    /** 믹서기 깜짝 */
    BLENDER_SCARE(CutsceneBundle.MORNING),

    /** 밥 먹고 가! */
    EAT_BEFORE_YOU_GO(CutsceneBundle.MORNING),

    /** 메뉴 룰렛 */
    MENU_ROULETTE(CutsceneBundle.LUNCH),

    /** 맛집 웨이팅 */
    LUNCH_LINE(CutsceneBundle.LUNCH),

    /** 도시락 뚜껑 */
    LUNCHBOX_REVEAL(CutsceneBundle.LUNCH),

    /** 식곤증 */
    FOOD_COMA(CutsceneBundle.LUNCH),

    /** 국물 한 방울 */
    SOUP_SPLASH(CutsceneBundle.LUNCH),

    /** 김밥 꽁다리 */
    GIMBAP_END(CutsceneBundle.LUNCH),

    /** 샐러드의 반전 */
    SALAD_TWIST(CutsceneBundle.LUNCH),

    /** 회전초밥 */
    SUSHI_BELT(CutsceneBundle.LUNCH),

    /** 퇴근 마중 */
    WELCOME_HOME(CutsceneBundle.DINNER),

    /** 고기 굽는 날 */
    GRILL_DAY(CutsceneBundle.DINNER),

    /** 치즈 쭈욱 */
    CHEESE_PULL(CutsceneBundle.DINNER),

    /** 밥친구 고르기 */
    MEAL_SHOW(CutsceneBundle.DINNER),

    /** 마지막 한 조각 */
    LAST_PIECE(CutsceneBundle.DINNER),

    /** 간 보기 */
    TASTE_TEST(CutsceneBundle.DINNER),

    /** 포장 봉지 */
    TAKEOUT_BAG(CutsceneBundle.DINNER),

    /** 비 오는 날 파전 */
    RAINY_PAJEON(CutsceneBundle.DINNER),

    /** 한밤의 공범 */
    MIDNIGHT_ACCOMPLICE(CutsceneBundle.LATE_NIGHT),

    /** 3분이 제일 길다 */
    RAMEN_COUNTDOWN(CutsceneBundle.LATE_NIGHT),

    /** 배달 기다리는 귀 */
    DELIVERY_EARS(CutsceneBundle.LATE_NIGHT),

    /** 한밤의 ASMR */
    MIDNIGHT_ASMR(CutsceneBundle.LATE_NIGHT),

    /** 편의점 삼각김밥 */
    CONVENIENCE_STORE(CutsceneBundle.LATE_NIGHT),

    /** 천사와 악마 */
    ANGEL_DEVIL(CutsceneBundle.LATE_NIGHT),

    /** 치킨 다리 */
    DRUMSTICK_SHARE(CutsceneBundle.LATE_NIGHT),

    /** 포장마차 어묵 */
    FISH_CAKE_CART(CutsceneBundle.LATE_NIGHT),

    /** 달이 호떡으로 보여 */
    HOTTEOK_MOON(CutsceneBundle.LATE_NIGHT),

    /** 야근 메이트 */
    OVERTIME_MATE(CutsceneBundle.LATE_NIGHT),

    /** 우주의 맛 */
    COSMIC_TASTE(CutsceneBundle.RARE),

    /** 거대 냐미 출현 */
    GIANT_NYUMMY(CutsceneBundle.RARE),

    /** 복냐미 */
    LUCKY_NYUMMY(CutsceneBundle.RARE),

    /** 냐미 올스타 */
    ALL_STARS(CutsceneBundle.RARE),

    /** 수라상 냐미 */
    ROYAL_FEAST(CutsceneBundle.RARE),

    /** 명탐정 냐미 */
    PUDDING_DETECTIVE(CutsceneBundle.RARE),

    /** 월요일 */
    MONDAY_BLUES(CutsceneBundle.WEEKDAY),

    /** 금요일 */
    FRIDAY_PARTY(CutsceneBundle.WEEKDAY),

    /** 주말 브런치 */
    WEEKEND_BRUNCH(CutsceneBundle.WEEKDAY),
    ;

    companion object {
        /** 묶음별 컷신. 묶음 안의 순서는 선언 순서다. */
        val BY_BUNDLE: Map<CutsceneBundle, List<Cutscene>> = entries.groupBy { it.bundle }

        fun getCutscenes(bundle: CutsceneBundle): List<Cutscene> = BY_BUNDLE.getValue(bundle)
    }
}
