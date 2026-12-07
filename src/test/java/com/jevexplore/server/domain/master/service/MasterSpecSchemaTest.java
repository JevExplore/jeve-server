package com.jevexplore.server.domain.master.service;

import com.jevexplore.server.domain.master.dto.MasterCreateRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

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

    /**
     * 사업 묶음 유형은 서비스(MasterSpec.PROGRAM_TYPES), DB 제약, Swagger 값 세 곳에 있다.
     * 하나만 바뀌면 화면이 보내는 값이 400이 되거나(서비스) 500이 된다(DB 제약)
     */
    @Test
    void 사업묶음_유형이_서비스_DB_제약_스웨거_값과_같다() throws NoSuchMethodException {
        String definition = jdbc.queryForObject("""
                SELECT string_agg(pg_get_constraintdef(oid), ' ') FROM pg_constraint
                 WHERE conrelid = 'master.program'::regclass AND contype = 'c' AND pg_get_constraintdef(oid) LIKE '%type%'
                """, String.class);
        Set<String> inDb = new java.util.HashSet<>();
        Matcher literal = Pattern.compile("'([^']+)'").matcher(definition);
        while (literal.find()) {
            inDb.add(literal.group(1));
        }
        Schema schema = MasterCreateRequest.class.getDeclaredMethod("programType").getAnnotation(Schema.class);
        Set<String> inSwagger = Arrays.stream(schema.allowableValues()).collect(Collectors.toSet());

        assertThat(inDb).as("master.program.type CHECK").isEqualTo(MasterSpec.PROGRAM_TYPES);
        assertThat(inSwagger).as("MasterCreateRequest.programType allowableValues").isEqualTo(MasterSpec.PROGRAM_TYPES);
    }
}
