package com.jevexplore.server.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** APP_AS_OF(app.as-of)가 Hikari 접속 설정값 jeve.as_of로 DB까지 가는지 (#139). SET LOCAL로 직접 넣지 않고 설정만으로 확인.
 * Flyway가 같은 풀을 쓰면 init-sqls로 맞춘 세션 값이 풀에 남아 가려지므로 비워서 Hikari 경로만 본다.
 * 다시 세기 작업은 끈다. 켜 두면 컨텍스트가 뜰 때 로컬 DB의 참여 중 줄 개월 수를 테스트용 기준일(2026-04-01)로 바꿔 커밋한다 */
@SpringBootTest(properties = {"app.as-of=20260401", "spring.flyway.init-sqls=", "app.duration-refresh.enabled=false"})
class AsOfWiringTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void 설정한_기준일이_접속에_전달되어_DB_함수가_읽는다() {
        assertThat(jdbc.queryForObject("SELECT work.as_of_date()", LocalDate.class))
                .isEqualTo(LocalDate.of(2026, 4, 1));
        // 오늘(서울)이 아니라 기준일까지 센 값이어야 같은 날짜 범위에서도 구분됨 (3/1 시작, 4/1 기준 = 1개월)
        assertThat(jdbc.queryForObject(
                "SELECT work.period_months(DATE '2026-03-01', DATE '2027-02-28', 'planned', work.as_of_date())",
                Integer.class)).isEqualTo(1);
    }
}
