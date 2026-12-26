package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.client.SearchAgentClient;
import com.jevexplore.server.domain.search.repository.PersonProfileRepository;
import com.jevexplore.server.domain.search.repository.PersonProfileRepository.PersonProfileData;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SearchGraphServiceTest {

    @Mock
    private SearchAgentClient searchAgentClient;

    @Mock
    private PersonProfileRepository personProfileRepository;

    @InjectMocks
    private SearchGraphService service;

    @Test
    void 인물_상세에_RDS_프로필과_AI_3줄_요약이_합쳐진다() {
        when(searchAgentClient.personProjects("V0001", "", "", "u1")).thenReturn(Map.of(
                "person_id", "V0001",
                "clients", List.of("SK텔레콤"),
                "skills", List.of("Java", "Spring"),
                "program_projects", List.of(),
                "history", List.of()
        ));
        when(personProfileRepository.findByPersonId("V0001")).thenReturn(Optional.of(new PersonProfileData(
                "김희동",
                List.of("Java", "Spring"),
                List.of("Spring", "Java"),
                List.of(),
                null,
                "2012-01-01",
                "2015-03-01",
                14,
                true,
                "14년 경력의 공공·통신 분야 PM입니다.\n대규모 클라우드 전환 프로젝트를 다수 수행했습니다.\n정보처리기사 및 AWS 자격과 사내 수상 이력을 보유하고 있습니다.",
                "rule",
                "2026-12-08T03:00:00Z",
                List.of(Map.of("name", "정보처리기사", "issuer", "한국산업인력공단", "acquiredDate", "2018-05-01")),
                List.of("사내 아키텍처 위원회 위원"),
                List.of("2023 Pride Awards Best PM")
        )));

        Map<String, Object> result = service.personProjects("u1", "V0001", "", "");

        assertThat(result.get("personId")).isEqualTo("V0001");
        assertThat(result.get("personName")).isEqualTo("김희동");
        assertThat(result.get("startYear")).isEqualTo("2012-01-01");
        assertThat(result.get("axStartYear")).isEqualTo("2015-03-01");
        assertThat(result.get("careerYears")).isEqualTo(14);
        assertThat(result.get("profileAvailable")).isEqualTo(true);
        assertThat(result.get("summary")).asString().contains("공공·통신 분야 PM");
        assertThat(result.get("summarySource")).isEqualTo("rule");
        assertThat(result.get("summaryGeneratedAt")).isEqualTo("2026-12-08T03:00:00Z");
        assertThat(result.get("certifications")).isEqualTo(
                List.of(Map.of("name", "정보처리기사", "issuer", "한국산업인력공단", "acquiredDate", "2018-05-01")));
        assertThat(result.get("expertActivities")).isEqualTo(List.of("사내 아키텍처 위원회 위원"));
        assertThat(result.get("awards")).isEqualTo(List.of("2023 Pride Awards Best PM"));
        assertThat(result.get("skills")).isEqualTo(List.of("Spring", "Java"));
    }

    @Test
    void RDS_프로필_조회가_실패해도_기본_그래프_이력은_정상_반환된다() {
        when(searchAgentClient.personProjects("V0002", "", "", "u1")).thenReturn(Map.of(
                "person_id", "V0002",
                "clients", List.of(),
                "skills", List.of("Python"),
                "program_projects", List.of(),
                "history", List.of()
        ));
        when(personProfileRepository.findByPersonId("V0002")).thenThrow(new DataAccessResourceFailureException("timeout"));

        Map<String, Object> result = service.personProjects("u1", "V0002", "", "");

        assertThat(result.get("personId")).isEqualTo("V0002");
        assertThat(result.get("skills")).isEqualTo(List.of("Python"));
        assertThat(result.get("summary")).isNull();
        assertThat(result.get("careerYears")).isNull();
        assertThat(result.get("profileAvailable")).isEqualTo(false);
        assertThat(result.get("certifications")).isEqualTo(List.of());
        assertThat(result.get("expertActivities")).isEqualTo(List.of());
        assertThat(result.get("awards")).isEqualTo(List.of());
    }

    @Test
    void 투입_중이_아닌_것과_아직_모르는_것을_구분해서_넘긴다() {
        Map<String, Object> free = new HashMap<>(Map.of("person_id", "V0003", "current_projects", List.of()));
        free.put("busy", null);
        when(searchAgentClient.personProjects("V0003", "", "", "u1")).thenReturn(free);
        when(searchAgentClient.personProjects("V0004", "", "", "u1")).thenReturn(Map.of("person_id", "V0004"));

        assertThat(service.personProjects("u1", "V0003", "", ""))
                .containsEntry("busy", null).containsEntry("currentProjects", List.of());
        assertThat(service.personProjects("u1", "V0004", "", "")).doesNotContainKeys("busy", "currentProjects", "nextStart");
    }
}
