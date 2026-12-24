package com.jevexplore.server.domain.search.repository;

import java.util.UUID;

/**
 * 검색 세션이 붙을 질문 기록과, 그 세션이 보여 준 단계 번호. 이어 묻기는 이 단계 다음으로 저장됨.
 * 그사이 다른 질문이 붙어 마지막 단계가 아니게 됐으면 갈래로 저장됨 (#184).
 * step이 {@link #DETACHED}면 저장에 실패한 세션이라 이후 질문도 이 기록에 안 붙음 (단계는 1부터라 안 맞음)
 */
public record HistoryLink(UUID historyId, int step) {

    public static final int DETACHED = -1;

    public HistoryLink detached() {
        return new HistoryLink(historyId, DETACHED);
    }
}
