package com.jevexplore.server.domain.search.repository;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class PersonProfileRepositoryTest {

    private final PersonProfileRepository repository =
            new PersonProfileRepository(mock(DataSource.class), JsonMapper.builder().build(), 2, "");

    @Test
    void 자격증_JSON_객체와_문자열을_모두_정규화된_목록으로_파싱한다() {
        String json = """
                [
                  {"cert_name": "정보처리기사", "issuer": "한국산업인력공단", "acquired_date": "2018-05-01"},
                  {"name": "AWS SAA", "issuer": "AWS", "acquiredDate": "2023-10-01"},
                  "SQLD",
                  {"name": "날짜 오류", "acquired_date": "2026-02-30"},
                  {"cert_name": "   "}
                ]
                """;

        List<Map<String, String>> parsed = repository.parseCertifications(json);

        assertThat(parsed).hasSize(4);
        assertThat(parsed.get(0)).containsEntry("name", "AWS SAA");
        assertThat(parsed.get(1)).containsEntry("name", "정보처리기사")
                .containsEntry("issuer", "한국산업인력공단")
                .containsEntry("acquiredDate", "2018-05-01");
        assertThat(parsed.get(2)).containsEntry("name", "SQLD").containsEntry("issuer", null);
        assertThat(parsed.get(3)).containsEntry("name", "날짜 오류");
    }

    @Test
    void 전문활동과_포상_줄바꿈_텍스트에서_불릿과_빈줄을_정리한다() {
        List<String> lines = PersonProfileRepository.splitLines("\n- 사내 아키텍처 위원\n• 외부 기술 세미나 발표\n-\n   \n");
        assertThat(lines).containsExactly("사내 아키텍처 위원", "외부 기술 세미나 발표");
    }
}
