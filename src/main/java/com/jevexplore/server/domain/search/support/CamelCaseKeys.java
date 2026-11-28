package com.jevexplore.server.domain.search.support;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 에이전트 응답(snake_case)의 키를 화면용 camelCase로. 안쪽 객체, 배열 안 객체 키까지 바꿈 (people, evidence, context).
 * 값은 안 바꿈 (top_n, PARTICIPATED 같은 값은 그대로). null 값도 그대로 둠
 */
public final class CamelCaseKeys {

    private CamelCaseKeys() {
    }

    @SuppressWarnings("unchecked")
    public static Object convert(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> converted = new LinkedHashMap<>();
            map.forEach((key, inner) -> converted.put(toCamel(String.valueOf(key)), convert(inner)));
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
