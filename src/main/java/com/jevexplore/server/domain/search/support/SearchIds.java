package com.jevexplore.server.domain.search.support;

/** 그래프 노드 id, 사람 id, 사업 코드 형식 (예: V0067, P0768, B0012). 영문, 숫자, '_', '-' 40자까지 */
public final class SearchIds {

    public static final String PATTERN = "^[A-Za-z0-9_-]{1,40}$";
    /** 빈 문자열도 허용 (선택 쿼리 파라미터) */
    public static final String OPTIONAL_PATTERN = "^[A-Za-z0-9_-]{0,40}$";

    private SearchIds() {
    }
}
