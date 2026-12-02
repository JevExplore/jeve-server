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
    void 구간이_아주_많은_키도_스택_오버플로_없이_바꾼다() {
        String key = "a" + "_b".repeat(50_000);
        Object converted = CamelCaseKeys.convert(Map.of(key, 1));
        assertThat(((Map<?, ?>) converted).keySet().iterator().next()).isEqualTo("a" + "B".repeat(50_000));
    }

    @Test
    void snake_case_판별() {
        assertThat(CamelCaseKeys.isSnakeKey("project_name")).isTrue();
        assertThat(CamelCaseKeys.isSnakeKey("top_n_2")).isTrue();
        assertThat(CamelCaseKeys.isSnakeKey("type")).isFalse();
        assertThat(CamelCaseKeys.isSnakeKey("a__b")).isFalse();
        assertThat(CamelCaseKeys.isSnakeKey("a_b_")).isFalse();
        assertThat(CamelCaseKeys.isSnakeKey("_a")).isFalse();
        assertThat(CamelCaseKeys.isSnakeKey("NOT_LISTED")).isFalse();
        assertThat(CamelCaseKeys.isSnakeKey("목록_없음")).isFalse();
    }

    @Test
    void 값과_이미_camelCase인_키는_그대로() {
        assertThat(CamelCaseKeys.convert(Map.of("type", "top_n", "personId", "V0067")))
                .isEqualTo(Map.of("type", "top_n", "personId", "V0067"));
    }

    @Test
    void 키_이름_하나도_같은_규칙으로_바꾼다() {
        assertThat(CamelCaseKeys.convertKey("person_name")).isEqualTo("personName");
        assertThat(CamelCaseKeys.convertKey("count")).isEqualTo("count");
        assertThat(CamelCaseKeys.convertKey("NOT_LISTED")).isEqualTo("NOT_LISTED");
        assertThat(CamelCaseKeys.convertKey(null)).isNull();
    }

    @Test
    void 값만_바꾸면_맨_위_키는_그대로_두고_안쪽_키만_바꾼다() {
        List<Map<String, Object>> converted = CamelCaseKeys.convertValuesOnly(List.of(
                Map.of("project_count_2025", 3, "project_info", Map.of("client_name", "KEPLA"))));

        assertThat(converted).isEqualTo(List.of(
                Map.of("project_count_2025", 3, "project_info", Map.of("clientName", "KEPLA"))));
        assertThat(CamelCaseKeys.convertValuesOnly(null)).isNull();
    }

    @Test
    void 값만_바꿀_때도_signals_보기_이름은_안_바꿔서_다른_보기와_안_합쳐진다() {
        List<Map<String, Object>> converted = CamelCaseKeys.convertValuesOnly(List.of(
                Map.of("signals", Map.of("model_a", 0.3, "modelA", 0.7))));

        assertThat(converted).isEqualTo(List.of(Map.of("signals", Map.of("model_a", 0.3, "modelA", 0.7))));
    }

    @Test
    void evidence의_attrs_안쪽_키는_camelCase로_바꾸고_paths의_인물_ID_키는_그대로_둔다() {
        Object converted = CamelCaseKeys.convert(Map.of(
                "nodes", List.of(Map.of(
                        "id", "V0145",
                        "kind", "person",
                        "name", "김민수",
                        "attrs", Map.of("start_ym", "2016-01", "career_years", 10, "top_skills", List.of()))),
                "edges", List.of(Map.of(
                        "id", "V0145-HAS_SKILL-S0068",
                        "type", "HAS_SKILL",
                        "source", "V0145",
                        "target", "S0068",
                        "attrs", Map.of("proficiency", "중", "project_count", 4, "declared", true))),
                "paths", Map.of(
                        "V0145", List.of("V0145-HAS_SKILL-S0068"),
                        "person_a", List.of("person_a-HAS_SKILL-S0068"))));

        assertThat(converted).isEqualTo(Map.of(
                "nodes", List.of(Map.of(
                        "id", "V0145",
                        "kind", "person",
                        "name", "김민수",
                        "attrs", Map.of("startYm", "2016-01", "careerYears", 10, "topSkills", List.of()))),
                "edges", List.of(Map.of(
                        "id", "V0145-HAS_SKILL-S0068",
                        "type", "HAS_SKILL",
                        "source", "V0145",
                        "target", "S0068",
                        "attrs", Map.of("proficiency", "중", "projectCount", 4, "declared", true))),
                "paths", Map.of(
                        "V0145", List.of("V0145-HAS_SKILL-S0068"),
                        "person_a", List.of("person_a-HAS_SKILL-S0068"))));
    }
}
