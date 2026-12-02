package com.jevexplore.server.global.support;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 내부 Python 서버(검색 에이전트, 정규화 서버) 응답(snake_case)의 키를 화면용 camelCase로. 안쪽 객체, 배열 안 객체 키까지 바꿈.
 * 값은 안 바꿈 (top_n, PARTICIPATED 같은 값은 그대로). null 값도 그대로 둠.
 * 예외: 검색 응답 columns는 rows 칸 이름을 값으로 줘서, SearchResponse가 convertKey로 rows 키와 같게 바꿈.
 * 소문자 snake_case 키(project_name)만 바꿈. 데이터가 키인 객체(정규화 카드 signals의 {"판단 불가": 1.0},
 * 대문자 코드 키 등)는 그대로 둬서 보기 이름이 바뀌지 않게
 */
public final class CamelCaseKeys {

    /** 안쪽 키가 데이터(signals 보기 이름, evidence.paths 인물 ID 전용)인 객체. 키를 하나도 안 바꿈 (model_a, modelA 두 보기가 하나로 합쳐지지 않게) */
    private static final java.util.Set<String> DATA_KEYED = java.util.Set.of("signals", "paths");


    private CamelCaseKeys() {
    }

    @SuppressWarnings("unchecked")
    public static Object convert(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> converted = new LinkedHashMap<>();
            map.forEach((key, inner) -> {
                String name = String.valueOf(key);
                converted.put(convertKey(name), convertEntryValue(name, inner));
            });
            return converted;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(CamelCaseKeys::convert).toList();
        }
        return value;
    }

    /**
     * 키 이름 하나를 convert와 같은 규칙으로 (snake_case만 camelCase). 키 이름을 값으로 주는 칸(검색 columns)을
     * 그 행 키와 맞출 때 씀
     */
    public static String convertKey(String key) {
        return key == null || !isSnakeKey(key) ? key : toCamel(key);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> convertMap(Map<String, Object> map) {
        return map == null ? null : (Map<String, Object>) convert(map);
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> convertList(List<Map<String, Object>> list) {
        return list == null ? null : (List<Map<String, Object>>) convert(list);
    }

    /**
     * 행마다 맨 위 키는 그대로 두고 값 안쪽만 convert. 바꾼 이름이 겹쳐서(project_count_2025, project_count2025)
     * 칸 이름을 못 바꾸는 검색 표에 씀
     */
    public static List<Map<String, Object>> convertValuesOnly(List<Map<String, Object>> list) {
        if (list == null) {
            return null;
        }
        return list.stream().map(row -> {
            Map<String, Object> kept = new LinkedHashMap<>();
            row.forEach((key, inner) -> kept.put(key, convertEntryValue(key, inner)));
            return kept;
        }).toList();
    }

    /** 키 하나의 값을 바꿈. signals처럼 안쪽 키가 데이터인 칸은 안쪽 키를 안 바꿈 (convert, convertValuesOnly 같이 씀) */
    private static Object convertEntryValue(String key, Object value) {
        if (DATA_KEYED.contains(key) && value instanceof Map<?, ?> data) {
            Map<String, Object> kept = new LinkedHashMap<>();
            data.forEach((label, score) -> kept.put(String.valueOf(label), convert(score)));
            return kept;
        }
        return convert(value);
    }

    /**
     * 소문자로 시작하고 소문자·숫자 구간을 '_' 하나로 이은 키인지 (project_name, top_n_2). 정규식 반복 그룹은 구간이 아주 많으면
     * 스택을 넘칠 수 있어서 한 글자씩 봄
     */
    static boolean isSnakeKey(String key) {
        if (key.isEmpty() || key.charAt(0) < 'a' || key.charAt(0) > 'z') {
            return false;
        }
        boolean hasUnderscore = false;
        char previous = 0;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c == '_') {
                if (previous == '_') {
                    return false;
                }
                hasUnderscore = true;
            } else if (!(c >= 'a' && c <= 'z') && !(c >= '0' && c <= '9')) {
                return false;
            }
            previous = c;
        }
        return hasUnderscore && previous != '_';
    }

    static String toCamel(String snake) {
        StringBuilder camel = new StringBuilder(snake.length());
        boolean upperNext = false;
        for (char c : snake.toCharArray()) {
            if (c == '_') {
                upperNext = true;
                continue;
            }
            camel.append(upperNext ? Character.toUpperCase(c) : c);
            upperNext = false;
        }
        return camel.toString();
    }
}
