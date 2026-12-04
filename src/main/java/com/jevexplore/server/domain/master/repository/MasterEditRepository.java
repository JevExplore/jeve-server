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
 * 마스터 추가 쓰기 저장소 (#150). client · project · tech · role만.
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
        Table table = Table.of(type);
        Long max = jdbc.queryForObject(
                "SELECT MAX(CAST(substring(%1$s FROM 2) AS bigint)) FROM master.%2$s WHERE %1$s ~ :pattern"
                        .formatted(table.idColumn(), table.name()),
                Map.of("pattern", "^" + prefix + "[0-9]{1,9}$"), Long.class);
        return (max == null ? 0 : max) + 1;
    }

    /** 이름 칸 (고객사: 정식·표시 이름·약어, 역할: 이름·전체 이름·한글 이름, 나머지: 이름). name은 목록에 보이는 이름 */
    public List<NamedMaster> findNames(MasterType type) {
        String sql = switch (type) {
            case CLIENT -> "SELECT client_id AS code, display_name AS name, ARRAY[name, display_name, abbr] AS fields FROM master.client";
            case PROJECT -> "SELECT project_id AS code, name, ARRAY[name] AS fields FROM master.project";
            case TECH -> "SELECT tech_id AS code, name, ARRAY[name] AS fields FROM master.tech";
            case ROLE -> "SELECT role_id AS code, name, ARRAY[name, full_name, ko_name] AS fields FROM master.role";
            default -> throw new IllegalArgumentException("추가할 수 없는 종류: " + type);
        };
        return jdbc.query(sql + " ORDER BY code", Map.of(), (rs, i) -> {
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
        Table table = Table.of(type);
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM master.%s WHERE %s = :code)".formatted(table.name(), table.idColumn()),
                Map.of("code", code), Boolean.class);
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
                        .formatted(Table.of(type).name(), names, values),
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

    /** 종류 → 테이블. SQL에 이름을 그대로 넣으니 여기 정한 값만 씀 */
    private record Table(String name, String idColumn) {
        static Table of(MasterType type) {
            return switch (type) {
                case CLIENT -> new Table("client", "client_id");
                case PROJECT -> new Table("project", "project_id");
                case TECH -> new Table("tech", "tech_id");
                case ROLE -> new Table("role", "role_id");
                case DOMAIN -> new Table("domain", "domain_id");
                case PROGRAM -> new Table("program", "program_id");
            };
        }
    }
}
