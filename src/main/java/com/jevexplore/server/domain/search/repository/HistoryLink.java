package com.jevexplore.server.domain.search.repository;

import java.util.UUID;

/**
 * 검색 세션이 붙을 질문 기록과, 그 세션이 시작된 단계(query_history.last_step). 칸을 더 안 늘리려고 last_step을 버전처럼 씀.
 * 이어 묻기·되묻기 답은 기록의 마지막 단계가 이 step일 때만 반영함. 두 탭이 같은 기록에서 갈라지면 늦은 쪽은 기록에 안 섞임.
 * step이 {@link #DETACHED}면 저장에 실패했거나 갈라진 세션이라 이후 질문도 이 기록에 안 붙음 (last_step은 1부터라 안 맞음)
 */
public record HistoryLink(UUID historyId, int step) {

    public static final int DETACHED = -1;

    public HistoryLink detached() {
        return new HistoryLink(historyId, DETACHED);
    }
}
