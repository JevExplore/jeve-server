package com.jevexplore.server.domain.master.service;

import com.jevexplore.server.domain.master.dto.MasterCreateRequest;
import com.jevexplore.server.domain.master.dto.MasterType;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * 추가할 수 있는 마스터 종류별 규칙 (#150). 칸 이름·길이는 master.* 테이블(V2)과 같아야 하고 MasterSpecSchemaTest가 DB와 맞춰 봄.
 * 테이블은 master.{type}, 코드 칸은 {type}_id
 */
public enum MasterSpec {

    CLIENT(MasterType.CLIENT, "C", "display_name", List.of(
            Field.text(MasterCreateRequest::name, "name", 200, true, true),
            Field.text(MasterCreateRequest::displayName, "display_name", 200, true, true),
            // 정규화 서버가 약어로도 고객사를 찾아서(jeve-jev rds_resources) 이름 칸으로 봄
            Field.text(MasterCreateRequest::abbr, "abbr", 30, false, true),
            Field.code(MasterCreateRequest::domainId, "domain_id", MasterType.DOMAIN, true)
    )),
    PROJECT(MasterType.PROJECT, "P", "name", List.of(
            Field.text(MasterCreateRequest::name, "name", 300, true, true),
            Field.code(MasterCreateRequest::clientId, "client_id", MasterType.CLIENT, true),
            Field.code(MasterCreateRequest::domainId, "domain_id", MasterType.DOMAIN, true),
            Field.code(MasterCreateRequest::programId, "program_id", MasterType.PROGRAM, false),
            Field.date(MasterCreateRequest::contractStart, "contract_start"),
            Field.date(MasterCreateRequest::contractEnd, "contract_end")
    )),
    TECH(MasterType.TECH, "S", "name", List.of(
            Field.text(MasterCreateRequest::name, "name", 100, true, true),
            Field.text(MasterCreateRequest::category, "category", 100, true, false)
    )),
    PROGRAM(MasterType.PROGRAM, "B", "name", List.of(
            Field.text(MasterCreateRequest::name, "name", 300, true, true),
            Field.code(MasterCreateRequest::clientId, "client_id", MasterType.CLIENT, true),
            Field.text(MasterCreateRequest::programType, "type", 20, true, false)
    ));

    /**
     * 사업 묶음 유형. master.program.type의 CHECK 제약(V2)과 MasterCreateRequest.programType의 Swagger 값과 같아야 함.
     * MasterSpecSchemaTest가 둘과 맞춰 봄
     */
    public static final Set<String> PROGRAM_TYPES = Set.of("단계형", "일반", "연도별 운영", "연도별 용역", "대형");

    private final MasterType type;
    private final String prefix;
    private final String displayColumn;
    private final List<Field> fields;

    MasterSpec(MasterType type, String prefix, String displayColumn, List<Field> fields) {
        this.type = type;
        this.prefix = prefix;
        this.displayColumn = displayColumn;
        this.fields = fields;
    }

    public static Optional<MasterSpec> of(MasterType type) {
        return Arrays.stream(values()).filter(spec -> spec.type == type).findFirst();
    }

    public MasterType type() {
        return type;
    }

    /** 코드 머리글자 (C0001, P0001 …) */
    public String prefix() {
        return prefix;
    }

    /** 목록에 보이는 이름 칸 (고객사는 표시 이름) */
    public String displayColumn() {
        return displayColumn;
    }

    public List<Field> fields() {
        return fields;
    }

    /** 같은 이름인지 맞춰 볼 칸들 */
    public List<String> nameColumns() {
        return fields.stream().filter(Field::nameField).map(Field::column).toList();
    }

    public enum Kind { TEXT, CODE, DATE }

    /**
     * 요청 칸 하나. value는 요청에서 값을 꺼내는 함수, column은 테이블 칸.
     * TEXT·CODE는 maxLength(varchar 길이)까지, CODE는 reference 종류에 그 코드가 있어야 함. DATE는 늘 필수
     */
    public record Field(Function<MasterCreateRequest, String> value, String column, Kind kind, int maxLength,
                        boolean required, boolean nameField, MasterType reference) {

        static Field text(Function<MasterCreateRequest, String> value, String column, int maxLength,
                          boolean required, boolean nameField) {
            return new Field(value, column, Kind.TEXT, maxLength, required, nameField, null);
        }

        static Field code(Function<MasterCreateRequest, String> value, String column, MasterType reference, boolean required) {
            return new Field(value, column, Kind.CODE, 10, required, false, reference);
        }

        static Field date(Function<MasterCreateRequest, String> value, String column) {
            return new Field(value, column, Kind.DATE, 0, true, false, null);
        }
    }
}
