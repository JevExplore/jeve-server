package com.jevexplore.server.domain.dictionary.dto;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;
import java.util.Optional;

/**
 * 별칭 사전 종류 (client DictionaryType과 같은 소문자 값).
 * rule_version.entity_type에는 project도 있지만 화면 사전(client · tech · role.json)에는 없어서 뺌
 */
public enum DictionaryType {
    CLIENT("client"),
    TECH("tech"),
    ROLE("role");

    private final String value;

    DictionaryType(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public static Optional<DictionaryType> from(String value) {
        return Arrays.stream(values()).filter(type -> type.value.equals(value)).findFirst();
    }
}
