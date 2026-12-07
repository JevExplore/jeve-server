package com.jevexplore.server.domain.normalization.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 기간 개월 수 (#114, V8). 규칙: 다 채운 개월 수(종료일 포함) + 남은 일수 15일 이상이면 올림, 최소 1,
 * 참여 중(planned)은 기준일(jeve.as_of, 없으면 오늘 서울)까지. 테스트 행은 'ZQ' 코드로 넣고 트랜잭션 롤백
 */
@SpringBootTest
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class DurationMonthsTest {


    @Autowired
    private JdbcTemplate jdbc;

    /** DB 함수와 같은 시점(테스트 트랜잭션 시작)의 서울 날짜. 클래스가 뜬 시각으로 고정하면 자정에 걸린 실행에서 기대값이 어긋남 */
    private LocalDate today() {
        return jdbc.queryForObject("SELECT (now() AT TIME ZONE 'Asia/Seoul')::date", LocalDate.class);
    }

    @Autowired
    private PlannedDurationRefresher refresher;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO identity.person (person_id, person_name, start_year, ax_start_year) VALUES ('ZQ001', 'ZQ', DATE '2020-01-01', DATE '2020-01-01')");
        jdbc.update("INSERT INTO source.document (source_id, bucket, object_key, content_hash) VALUES ('00000000-0000-0000-0000-0000000000a1', 'zq', 'zq', 'zq')");
        for (String rowId : new String[]{"ZQ001-001", "ZQ001-002", "ZQ001-003", "ZQ001-004"}) {
            jdbc.update("""
                    INSERT INTO source."row" (row_id, source_revision, source_id, person_id, raw_json, raw_hash)
                    VALUES (?, 1, '00000000-0000-0000-0000-0000000000a1', 'ZQ001', '{}', 'zq')
                    """, rowId);
        }
    }

    @Test
    void 다_채운_개월에_15일_이상_남으면_올리고_최소_1개월() {
        assertThat(months("2026-01-01", "2026-04-14")).isEqualTo(3);  // 3개월 14일
        assertThat(months("2026-01-01", "2026-04-16")).isEqualTo(4);  // 3개월 16일
        assertThat(months("2026-01-01", "2026-01-14")).isEqualTo(1);  // 14일 → 0 → 최소 1
        assertThat(months("2026-01-01", "2026-01-18")).isEqualTo(1);  // 18일 → 올림 1
        assertThat(months("2026-01-01", "2026-02-15")).isEqualTo(2);  // 1개월 15일 (경계는 올림)
        assertThat(months("2026-01-01", "2026-02-14")).isEqualTo(1);  // 1개월 14일
        assertThat(months("2026-01-01", "2026-12-31")).isEqualTo(12); // 종료일 포함이라 꽉 찬 1년
        assertThat(months("2026-01-15", "2026-03-14")).isEqualTo(2);  // 월 중간 시작
        assertThat(jdbc.queryForObject("SELECT work.round_months(NULL, DATE '2026-01-01')", Integer.class)).isNull();
    }

    @Test
    void 참여_중이면_오늘까지_끝난_줄은_종료일까지() {
        String sql = "SELECT work.period_months(DATE '2026-03-01', DATE '2027-02-28', ?, DATE '2026-12-01')";
        assertThat(jdbc.queryForObject(sql, Integer.class, "planned")).isEqualTo(9);    // 3/1 ~ 12/1
        assertThat(jdbc.queryForObject(sql, Integer.class, "recorded")).isEqualTo(12);
        // 예정 종료일을 넘기면 종료일에서 멈춤
        assertThat(jdbc.queryForObject(
                "SELECT work.period_months(DATE '2026-03-01', DATE '2027-02-28', 'planned', DATE '2027-06-01')", Integer.class))
                .isEqualTo(12);
    }

    @Test
    void 날짜가_있으면_트리거가_채우고_날짜를_바꾸면_다시_셈() {
        insertCareer("ZQ001-001", "DATE '2026-01-01'", "DATE '2026-04-16'", null, "recorded");
        assertThat(careerMonths("ZQ001-001")).isEqualTo(4);

        jdbc.update("UPDATE work.career SET period_end = DATE '2026-04-14' WHERE row_id = 'ZQ001-001'");
        assertThat(careerMonths("ZQ001-001")).isEqualTo(3);

        // 날짜가 있으면 쓰는 쪽이 넣은 값보다 날짜가 우선
        jdbc.update("UPDATE work.career SET duration_months = 99 WHERE row_id = 'ZQ001-001'");
        assertThat(careerMonths("ZQ001-001")).isEqualTo(3);
    }

    @Test
    void 날짜_없는_N개월_줄은_그대로() {
        insertCareer("ZQ001-002", "NULL", "NULL", 14, null);
        assertThat(careerMonths("ZQ001-002")).isEqualTo(14);
    }

    @Test
    void 참여_중_줄은_매일_다시_세서_오늘까지로_맞춤() {
        jdbc.execute("SET LOCAL jeve.as_of = ''");
        // 3개월 전 시작, 1년 뒤 끝날 예정 → 오늘까지 3개월
        LocalDate today = today();
        insertCareer("ZQ001-003", "DATE '" + today.minusMonths(3) + "'", "DATE '" + today.plusYears(1) + "'", null, "planned");
        assertThat(careerMonths("ZQ001-003")).isEqualTo(3);

        // 어제 값이 남아 있는 상황을 만듦 (트리거를 잠깐 꺼서 옛 값을 넣음)
        jdbc.execute("ALTER TABLE work.career DISABLE TRIGGER trg_fill_duration_months");
        jdbc.update("UPDATE work.career SET duration_months = 1 WHERE row_id = 'ZQ001-003'");
        jdbc.execute("ALTER TABLE work.career ENABLE TRIGGER trg_fill_duration_months");

        assertThat(refresher.refresh("테스트")).isGreaterThanOrEqualTo(1);
        assertThat(careerMonths("ZQ001-003")).isEqualTo(3);
        // 다시 불러도 이 줄은 안 바뀜 (값이 같으면 안 고침)
        refresher.refresh("테스트");
        assertThat(careerMonths("ZQ001-003")).isEqualTo(3);
    }

    @Test
    void 기준일_설정값이_있으면_오늘_대신_그날까지() {
        // server는 APP_AS_OF, jev는 JEVE_AS_OF를 접속 설정값 jeve.as_of로 넘김 (#139, V9). 이 트랜잭션에서만 바꿈
        jdbc.execute("SET LOCAL jeve.as_of = '20261201'");
        assertThat(jdbc.queryForObject("SELECT work.as_of_date()", LocalDate.class)).isEqualTo(LocalDate.of(2026, 12, 1));

        // 3/1 시작, 내년 2/28 끝날 예정 → 기준일 12/1까지 9개월 (오늘이 언제든 같음)
        insertCareer("ZQ001-004", "DATE '2026-03-01'", "DATE '2027-02-28'", null, "planned");
        assertThat(careerMonths("ZQ001-004")).isEqualTo(9);

        jdbc.execute("ALTER TABLE work.career DISABLE TRIGGER trg_fill_duration_months");
        jdbc.update("UPDATE work.career SET duration_months = 1 WHERE row_id = 'ZQ001-004'");
        jdbc.execute("ALTER TABLE work.career ENABLE TRIGGER trg_fill_duration_months");
        refresher.refresh("테스트");
        assertThat(careerMonths("ZQ001-004")).isEqualTo(9);

        // 비우면 오늘(서울)
        jdbc.execute("SET LOCAL jeve.as_of = ''");
        assertThat(jdbc.queryForObject("SELECT work.as_of_date()", LocalDate.class)).isEqualTo(today());
    }

    @Test
    void 다시_세기도_기준일_설정값을_따름() {
        // 오늘(서울) 기준으로 센 값을 먼저 저장하고 기준일만 바꿔서 다시 세게 한다.
        // 다시 세기가 설정값을 무시하고 오늘로 세면 이 줄은 바뀔 이유가 없어서 6에 그대로 남는다
        jdbc.execute("SET LOCAL jeve.as_of = ''");
        LocalDate today = today();
        insertCareer("ZQ001-004", "DATE '" + today.minusMonths(6) + "'", "DATE '" + today.plusYears(1) + "'", null, "planned");
        assertThat(careerMonths("ZQ001-004")).isEqualTo(6);

        String asOf = today.minusMonths(3).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
        jdbc.queryForObject("SELECT set_config('jeve.as_of', ?, true)", String.class, asOf);
        assertThat(refresher.refresh("테스트")).isGreaterThanOrEqualTo(1);
        assertThat(careerMonths("ZQ001-004")).isEqualTo(3);
    }

    @Test
    void 다시_세기_로그에_접속_기준일과_적용_기준일이_남음(CapturedOutput output) {
        // 앱 접속에 기준일이 실제로 들어갔는지는 psql로는 못 보고(세션이 따로임) 이 로그로 확인한다
        jdbc.queryForObject("SELECT set_config('jeve.as_of', '2026-12-01', true)", String.class);
        refresher.refresh("테스트");
        assertThat(output.getOut()).contains("접속 기준일=2026-12-01 적용 기준일=2026-12-01");

        jdbc.queryForObject("SELECT set_config('jeve.as_of', '', true)", String.class);
        refresher.refresh("테스트");  // 비면 접속 기준일은 비고 적용 기준일은 오늘(서울)
        assertThat(output.getOut()).contains("접속 기준일= 적용 기준일=" + today());
    }

    @Test
    void 확정_참여에도_같은_규칙() {
        jdbc.update("INSERT INTO master.domain (domain_id, name) VALUES ('DZQ1', 'ZQ')");
        jdbc.update("INSERT INTO master.client (client_id, name, display_name, domain_id) VALUES ('CZQ1', 'ZQ', 'ZQ', 'DZQ1')");
        jdbc.update("""
                INSERT INTO final.participation (participation_id, person_id, pre_hire, client_id, domain_id,
                                                 period_start, period_end, period_end_type)
                VALUES ('ZQ001-P01', 'ZQ001', true, 'CZQ1', 'DZQ1', DATE '2026-01-01', DATE '2026-04-16', 'recorded')
                """);
        assertThat(jdbc.queryForObject("SELECT duration_months FROM final.participation WHERE participation_id = 'ZQ001-P01'",
                Integer.class)).isEqualTo(4);
    }

    private Integer months(String start, String end) {
        return jdbc.queryForObject("SELECT work.round_months(CAST(? AS date), CAST(? AS date))", Integer.class, start, end);
    }

    private void insertCareer(String rowId, String start, String end, Integer months, String endType) {
        jdbc.update("INSERT INTO work.career (row_id, source_revision, period_start, period_end, duration_months, period_end_type) "
                + "VALUES (?, 1, " + start + ", " + end + ", ?, ?)", rowId, months, endType);
    }

    private Integer careerMonths(String rowId) {
        return jdbc.queryForObject("SELECT duration_months FROM work.career WHERE row_id = ?", Integer.class, rowId);
    }
}
