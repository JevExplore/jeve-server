package com.jevexplore.server.domain.master.dto;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;
import java.util.Optional;

/** 마스터 종류 (client MasterType과 같은 소문자 값). job, skillset은 DB 테이블이 없어서 없음 */
public enum MasterType {
    CLIENT("client"),
    PROJECT("project"),
    TECH("tech"),
    ROLE("role"),
    DOMAIN("domain"),
    PROGRAM("program");

    private final String value;

    MasterType(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public static Optional<MasterType> from(String value) {
        return Arrays.stream(values()).filter(type -> type.value.equals(value)).findFirst();
    }
}
