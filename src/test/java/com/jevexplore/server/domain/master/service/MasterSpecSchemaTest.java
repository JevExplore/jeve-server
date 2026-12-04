package com.jevexplore.server.domain.master.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MasterSpec에 적은 칸이 master.* 테이블(Flyway 결과)과 같은지 (#150).
 * 마이그레이션으로 칸 길이·NULL 허용을 바꾸고 MasterSpec을 안 고치면 여기서 깨짐
 */
@SpringBootTest
class MasterSpecSchemaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void 종류별_칸이_테이블_칸_길이_NULL_허용과_같다() {
        for (MasterSpec spec : MasterSpec.values()) {
            String table = spec.type().value();
            for (MasterSpec.Field field : spec.fields()) {
                List<Map<String, Object>> rows = jdbc.queryForList("""
                        SELECT data_type, character_maximum_length, is_nullable
                          FROM information_schema.columns
                         WHERE table_schema = 'master' AND table_name = ? AND column_name = ?
                        """, table, field.column());
                String where = table + "." + field.column();
                assertThat(rows).as(where).hasSize(1);
                Map<String, Object> column = rows.getFirst();

                if (field.kind() == MasterSpec.Kind.DATE) {
                    assertThat(column.get("data_type")).as(where).isEqualTo("date");
                } else {
                    assertThat(column.get("data_type")).as(where).isEqualTo("character varying");
                    assertThat(((Number) column.get("character_maximum_length")).intValue()).as(where)
                            .isEqualTo(field.maxLength());
                }
                assertThat(column.get("is_nullable")).as(where).isEqualTo(field.required() ? "NO" : "YES");
            }
            assertThat(spec.nameColumns()).as(table).isNotEmpty();
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.columns
                     WHERE table_schema = 'master' AND table_name = ? AND column_name IN (?, ?)
                    """, Integer.class, table, table + "_id", spec.displayColumn())).as(table).isEqualTo(2);
        }
    }
}
