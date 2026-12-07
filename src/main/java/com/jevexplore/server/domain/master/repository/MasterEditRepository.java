package com.jevexplore.server.domain.master.repository;

import com.jevexplore.server.domain.master.dto.MasterType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 마스터 추가 쓰기 저장소 (#150). client · project · tech · program만.
 * 같은 종류 추가는 트랜잭션 자문 잠금(master:{type})으로 줄 세워서 번호와 이름 확인이 겹치지 않게 함
 */
@Repository
public class MasterEditRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public MasterEditRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 트랜잭션이 끝날 때까지 같은 종류 추가를 막음. 잠금 순서는 master:{type} → dict:catalog(공유, 별칭 조회 때).
     * 사전 쓰기는 master 잠금을 안 잡아서 교착 없음
     */
    public void lockType(MasterType type) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext(:lockKey))",
                Map.of("lockKey", "master:" + type.value()), Object.class);
    }

    /**
     * 다음 번호. 머리글자 + 숫자 꼴(P0001)인 코드 중 가장 큰 숫자 + 1. 꼴이 다른 코드(테스트용 PZE1 등)는 안 봄.
     * 숫자 자릿수는 9자리까지만 봄 (varchar(10)에 머리글자 1자)
     */
    public long nextNumber(MasterType type, String prefix) {
        Long max = jdbc.queryForObject(
                "SELECT MAX(CAST(substring(%1$s FROM 2) AS bigint)) FROM master.%2$s WHERE %1$s ~ :pattern"
                        .formatted(idColumn(type), type.value()),
                Map.of("pattern", "^" + prefix + "[0-9]{1,9}$"), Long.class);
        return (max == null ? 0 : max) + 1;
    }

    /**
     * 코드 순으로 코드, 목록에 보이는 이름(displayColumn), 이름 칸들(nameColumns, NULL 뺌).
     * 칸 이름은 MasterSpec 상수에서만 와서 SQL에 그대로 넣음
     */
    public List<NamedMaster> findNames(MasterType type, String displayColumn, List<String> nameColumns,
                                       String scopeColumn, String scopeValue) {
        // scopeColumn이 있으면 그 칸이 scopeValue인 행만 (사업 묶음의 고객사). 칸 이름은 MasterSpec 상수에서만 옴
        String where = scopeColumn == null ? "" : " WHERE " + scopeColumn + " = :scope";
        String sql = "SELECT %s AS code, %s AS name, ARRAY[%s]::text[] AS fields FROM master.%s%s ORDER BY code"
                .formatted(idColumn(type), displayColumn, String.join(", ", nameColumns), type.value(), where);
        Map<String, Object> params = scopeColumn == null ? Map.of() : Map.of("scope", scopeValue);
        return jdbc.query(sql, params, (rs, i) -> {
            java.sql.Array array = rs.getArray("fields");
            try {
                List<String> fields = Arrays.stream((String[]) array.getArray()).filter(Objects::nonNull).toList();
                return new NamedMaster(rs.getString("code"), rs.getString("name"), fields);
            } finally {
                array.free();
            }
        });
    }

    public boolean exists(MasterType type, String code) {
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM master.%s WHERE %s = :code)".formatted(type.value(), idColumn(type)),
                Map.of("code", code), Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    /** 사업 묶음이 해당 고객사 소속으로 존재하는지 확인 (프로젝트에 다른 고객사 사업 묶음 연결 방지) */
    public boolean existsProgramForClient(String programId, String clientId) {
        Boolean exists = jdbc.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1 FROM master.program
                             WHERE program_id = :programId AND client_id = :clientId
                        )
                        """,
                Map.of("programId", programId, "clientId", clientId), Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    /**
     * 칸 이름(테이블 컬럼)과 값. 순서대로 INSERT 하고 DB가 채운 칸(created_at, project revision 등)까지 넣은 행 전체를 JSON으로 돌려줌
     * (change_log.after_value용)
     */
    public String insert(MasterType type, Map<String, Object> columns) {
        String names = String.join(", ", columns.keySet());
        String values = String.join(", ", columns.keySet().stream().map(column -> ":" + column).toList());
        return jdbc.queryForObject(
                "INSERT INTO master.%s AS inserted (%s) VALUES (%s) RETURNING to_jsonb(inserted)::text"
                        .formatted(type.value(), names, values),
                new MapSqlParameterSource(columns), String.class);
    }

    /**
     * 바로 반영한 추가라 status applied, change create. 처리자는 auth.app_user.user_id (FK 없음).
     * changed_at은 now()(트랜잭션 시작 시각) 말고 실제 쓰는 시각. 잠금을 기다린 만큼 앞당겨지면 처리 내역 since 조건에서 빠질 수 있음
     */
    public UUID insertCreateLog(MasterType type, String code, String afterJson, UUID changedBy) {
        return jdbc.queryForObject("""
                        INSERT INTO master.change_log (entity, entity_key, change, status, after_value, changed_by, changed_at)
                        VALUES (:entity, :code, 'create', 'applied', CAST(:after AS jsonb), :changedBy, clock_timestamp())
                        RETURNING change_id
                        """,
                new MapSqlParameterSource()
                        .addValue("entity", type.value())
                        .addValue("code", code)
                        .addValue("after", afterJson)
                        .addValue("changedBy", changedBy),
                UUID.class);
    }

    public record NamedMaster(String code, String name, List<String> fields) {
    }

    /** 테이블은 master.{type}, 코드 칸은 {type}_id (여섯 종류 모두 같은 규칙) */
    private static String idColumn(MasterType type) {
        return type.value() + "_id";
    }
}
