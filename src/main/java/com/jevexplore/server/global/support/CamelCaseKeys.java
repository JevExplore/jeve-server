package com.jevexplore.server.global.support;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 내부 Python 서버(검색 에이전트, 정규화 서버) 응답(snake_case)의 키를 화면용 camelCase로. 안쪽 객체, 배열 안 객체 키까지 바꿈.
 * 값은 안 바꿈 (top_n, PARTICIPATED 같은 값은 그대로). null 값도 그대로 둠.
 * 소문자 snake_case 키(project_name)만 바꿈. 데이터가 키인 객체(정규화 카드 signals의 {"판단 불가": 1.0},
 * 대문자 코드 키 등)는 그대로 둬서 보기 이름이 바뀌지 않게
 */
public final class CamelCaseKeys {

    /** 안쪽 키가 데이터(보기 이름)인 객체. 키를 하나도 안 바꿈 (model_a, modelA 두 보기가 하나로 합쳐지지 않게) */
    private static final java.util.Set<String> DATA_KEYED = java.util.Set.of("signals");

    private static final java.util.regex.Pattern SNAKE_KEY = java.util.regex.Pattern.compile("^[a-z][a-z0-9]*(_[a-z0-9]+)+$");

    private CamelCaseKeys() {
    }

    @SuppressWarnings("unchecked")
    public static Object convert(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> converted = new LinkedHashMap<>();
            map.forEach((key, inner) -> {
                String name = String.valueOf(key);
                String camel = SNAKE_KEY.matcher(name).matches() ? toCamel(name) : name;
                if (DATA_KEYED.contains(name) && inner instanceof Map<?, ?> data) {
                    Map<String, Object> kept = new LinkedHashMap<>();
                    data.forEach((label, value) -> kept.put(String.valueOf(label), convert(value)));
                    converted.put(camel, kept);
                    return;
                }
                converted.put(camel, convert(inner));
            });
            return converted;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(CamelCaseKeys::convert).toList();
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> convertMap(Map<String, Object> map) {
        return map == null ? null : (Map<String, Object>) convert(map);
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> convertList(List<Map<String, Object>> list) {
        return list == null ? null : (List<Map<String, Object>>) convert(list);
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
