package com.jevexplore.server.domain.review.dto;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 처리 내역 조회 조건 (#139, jeve-server#140). 정규화 서버(jeve-jev /changes)가 조건을 먼저 걸고 그 결과 기준으로 커서를 줌.
 * 목록 값은 여러 개면 OR. qActors는 q로 이름이 맞은 관리자 userId (server가 auth.app_user에서 찾아 채움)
 */
public record ChangeFilter(
        List<String> sources,
        List<String> actions,
        List<String> actors,
        OffsetDateTime since,
        String q,
        List<String> qActors) {

    public ChangeFilter {
        sources = sources == null ? List.of() : List.copyOf(sources);
        actions = actions == null ? List.of() : List.copyOf(actions);
        actors = actors == null ? List.of() : List.copyOf(actors);
        q = q == null || q.isBlank() ? null : q.strip();
        qActors = qActors == null ? List.of() : List.copyOf(qActors);
    }

    public static ChangeFilter none() {
        return new ChangeFilter(null, null, null, null, null, null);
    }

    public ChangeFilter withQueryActors(List<String> ids) {
        return new ChangeFilter(sources, actions, actors, since, q, ids);
    }
}
