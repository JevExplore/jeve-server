package com.jevexplore.server.global.support;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CamelCaseKeysTest {

    @Test
    void 소문자_snake_case_키만_안쪽까지_바꾼다() {
        Object converted = CamelCaseKeys.convert(Map.of(
                "task_id", 1,
                "card", Map.of(
                        "is_review_needed", true,
                        "issues", List.of(Map.of(
                                "reason_text", "판단 불가",
                                // 보기 이름이 키인 객체 (jeve-jev field_pipeline.signals)
                                "signals", Map.of("판단 불가", 1.0, "NOT_LISTED", 0.1, "목록_에 없음", 0.2))))));

        assertThat(converted).isEqualTo(Map.of(
                "taskId", 1,
                "card", Map.of(
                        "isReviewNeeded", true,
                        "issues", List.of(Map.of(
                                "reasonText", "판단 불가",
                                "signals", Map.of("판단 불가", 1.0, "NOT_LISTED", 0.1, "목록_에 없음", 0.2))))));
    }

    @Test
    void signals의_보기_이름은_snake_case여도_안_바꿔서_다른_보기와_안_합쳐진다() {
        Object converted = CamelCaseKeys.convert(Map.of("signals", Map.of("model_a", 0.3, "modelA", 0.7)));
        assertThat(converted).isEqualTo(Map.of("signals", Map.of("model_a", 0.3, "modelA", 0.7)));
    }

    @Test
    void 값과_이미_camelCase인_키는_그대로() {
        assertThat(CamelCaseKeys.convert(Map.of("type", "top_n", "personId", "V0067")))
                .isEqualTo(Map.of("type", "top_n", "personId", "V0067"));
    }
}
