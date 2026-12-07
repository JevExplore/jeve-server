-- V9: 참여 중 개월 수의 기준일을 jeve-jev와 맞춤 (#139)
-- V8은 트리거와 work.refresh_planned_durations()가 실제 오늘(서울)을 써서, JEVE_AS_OF(jeve-jev #65)로 고정한 jev 판정과 날마다 벌어짐
-- 테이블을 새로 만들지 않고 접속 설정값 jeve.as_of로 받음 (ERD 변경 없음)
--   - server: APP_AS_OF → Hikari connection-init-sql (SET jeve.as_of)
--   - jeve-jev: JEVE_AS_OF → 접속 옵션 (-c jeve.as_of=...)
--   - 값이 없거나 비면 오늘(서울). psql로 직접 고친 줄은 오늘 기준이고, 다음 refresh 때 앱 기준일로 다시 맞춰짐
-- 형식은 PostgreSQL date가 읽는 값(20261201, 2026-12-01)

-- 기준일. 설정값이 없거나 비면 오늘(서울)
CREATE OR REPLACE FUNCTION work.as_of_date()
    RETURNS date
    LANGUAGE sql
    STABLE
AS $$
    SELECT coalesce(nullif(btrim(current_setting('jeve.as_of', true)), '')::date,
                    (now() AT TIME ZONE 'Asia/Seoul')::date)
$$;

CREATE OR REPLACE FUNCTION work.fill_duration_months()
    RETURNS trigger
    LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.period_start IS NOT NULL AND NEW.period_end IS NOT NULL THEN
        NEW.duration_months := work.period_months(NEW.period_start, NEW.period_end, NEW.period_end_type,
                                                  work.as_of_date());
    END IF;
    RETURN NEW;
END
$$;

-- 참여 중 줄을 기준일로 다시 셈. 값이 바뀐 줄 수를 돌려줌 (server가 매일, 시작할 때 부름)
CREATE OR REPLACE FUNCTION work.refresh_planned_durations()
    RETURNS integer
    LANGUAGE plpgsql
AS $$
DECLARE
    today date := work.as_of_date();
    changed integer := 0;
    n integer;
BEGIN
    UPDATE work.career
       SET duration_months = work.period_months(period_start, period_end, period_end_type, today)
     WHERE period_end_type = 'planned' AND period_start IS NOT NULL AND period_end IS NOT NULL
       AND duration_months IS DISTINCT FROM work.period_months(period_start, period_end, period_end_type, today);
    GET DIAGNOSTICS n = ROW_COUNT;
    changed := changed + n;

    UPDATE final.participation
       SET duration_months = work.period_months(period_start, period_end, period_end_type, today)
     WHERE period_end_type = 'planned' AND period_start IS NOT NULL AND period_end IS NOT NULL
       AND duration_months IS DISTINCT FROM work.period_months(period_start, period_end, period_end_type, today);
    GET DIAGNOSTICS n = ROW_COUNT;
    changed := changed + n;

    UPDATE final.participation_segment
       SET duration_months = work.period_months(period_start, period_end, period_end_type, today)
     WHERE period_end_type = 'planned' AND period_start IS NOT NULL AND period_end IS NOT NULL
       AND duration_months IS DISTINCT FROM work.period_months(period_start, period_end, period_end_type, today);
    GET DIAGNOSTICS n = ROW_COUNT;
    changed := changed + n;

    RETURN changed;
END
$$;

-- 기존 참여 중 줄을 여기서 다시 세지 않는다. 롤링 배포 동안은 jeve.as_of가 없는 기존 파드도 개월 수를 쓰고 있어서,
-- 마이그레이션이 먼저 맞춰 놓아도 그 파드가 오늘 기준으로 덮을 수 있다. 두 서비스 롤아웃이 끝난 뒤
-- 새 파드의 시작·0시 5분 작업(PlannedDurationRefresher)이나 docs/erd.md의 SQL로 맞춘다.
