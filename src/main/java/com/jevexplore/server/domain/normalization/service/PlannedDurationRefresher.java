package com.jevexplore.server.domain.normalization.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 참여 중(period_end_type = 'planned')인 경력·참여의 개월 수를 기준일까지로 다시 셈 (#114).
 * 기준일은 app.as-of(APP_AS_OF)가 접속 설정값 jeve.as_of로 넘어가 DB 함수 work.as_of_date()가 읽음. 비면 오늘(서울) (#139).
 * 계산은 DB 함수 work.refresh_planned_durations()가 함 (V8, 규칙도 거기). 바뀐 줄만 고쳐서 몇 번 불러도 결과가 같음.
 * Pod가 여러 개면 각자 부르지만 같은 값으로 맞추는 것이라 괜찮음.
 * 0시 5분에 Pod가 내려가 있었어도 시작할 때 한 번 더 불러서 하루 넘게 밀리지 않음
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.duration-refresh", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PlannedDurationRefresher {

    private final JdbcTemplate jdbcTemplate;

    @Scheduled(cron = "0 5 0 * * *", zone = "Asia/Seoul")
    public void refreshDaily() {
        refresh("매일");
    }

    @EventListener(ApplicationReadyEvent.class)
    public void refreshOnStartup() {
        refresh("시작");
    }

    /**
     * 바뀐 줄 수. 실패하면 -1 (검색·로그인 등 다른 기능은 막지 않고 다음 차례에 다시 함).
     * 로그에 이 접속이 받은 기준일(접속 기준일, jeve.as_of)과 실제로 쓴 기준일을 같이 남긴다. psql로 새로 연 세션은 앱 접속과 별개라서
     * 앱 접속에 기준일이 실제로 들어갔는지는 이 로그로 확인한다 (비면 접속 기준일이 비고 적용 기준일은 오늘 서울)
     */
    int refresh(String trigger) {
        try {
            Map<String, Object> row = jdbcTemplate.queryForMap("""
                    SELECT current_setting('jeve.as_of', true) AS configured,
                           work.as_of_date() AS effective,
                           work.refresh_planned_durations() AS changed
                    """);
            Number changed = (Number) row.get("changed");
            int count = changed == null ? 0 : changed.intValue();
            log.info("참여 중 개월 수 다시 셈 ({}): 접속 기준일={} 적용 기준일={} {}줄 바뀜",
                    trigger, row.get("configured"), row.get("effective"), count);
            return count;
        } catch (DataAccessException e) {
            log.warn("참여 중 개월 수 다시 세기 실패 ({}): {}", trigger, e.getClass().getSimpleName());
            return -1;
        }
    }
}
