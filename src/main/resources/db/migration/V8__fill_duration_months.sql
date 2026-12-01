-- V8: 날짜가 있는 기간도 개월 수(duration_months)를 채움 (#114)
-- 지금은 날짜 없이 "N개월"로만 적힌 줄만 값이 있고, 날짜가 있는 줄(dev 4,042줄)은 비어 있었음.
-- 규칙 (팀 결정 2026-12-01)
--   - 다 채운 개월 수(종료일 포함. jeve-jev months_between과 같은 셈법) + 남은 일수가 15일 이상이면 1개월 올림, 0이면 1개월
--     예: 1/1~4/14 → 3, 1/1~4/16 → 4, 1/1~1/14 → 1, 1/1~1/18 → 1, 1/1~2/15 → 2
--   - 끝난 줄(period_end_type = 'recorded')은 종료일까지, 참여 중(planned)은 오늘(서울)까지. 예정 종료일을 넘기면 종료일에서 멈춤
--   - 여러 줄을 묶은 참여(final.participation)도 참여 시작일~끝일로 셈
--   - 날짜가 없는 "N개월" 줄은 손대지 않음
-- 새로 들어오거나 날짜가 바뀌는 줄은 트리거가 채우고, 참여 중 줄은 server가 매일 work.refresh_planned_durations()로 다시 셈

-- 두 날짜 사이 개월 수 (위 반올림 규칙). 날짜가 하나라도 없으면 NULL
CREATE OR REPLACE FUNCTION work.round_months(start_date date, end_date date)
    RETURNS integer
    LANGUAGE sql
    IMMUTABLE
AS $$
    SELECT CASE
               WHEN start_date IS NULL OR end_date IS NULL THEN NULL
               ELSE greatest(1, (extract(year FROM span) * 12 + extract(month FROM span))::integer
                                + CASE WHEN extract(day FROM span) >= 15 THEN 1 ELSE 0 END)
           END
      FROM (SELECT age(end_date + 1, start_date) AS span) s
$$;

-- 그 줄의 개월 수. 참여 중이면 as_of(오늘)까지만 셈
CREATE OR REPLACE FUNCTION work.period_months(start_date date, end_date date, end_type text, as_of date)
    RETURNS integer
    LANGUAGE sql
    IMMUTABLE
AS $$
    SELECT work.round_months(start_date,
                             CASE WHEN end_type = 'planned' THEN least(end_date, as_of) ELSE end_date END)
$$;

-- 날짜가 있으면 개월 수를 늘 계산값으로 맞춤 (쓰는 쪽이 넣은 값보다 날짜가 우선)
CREATE OR REPLACE FUNCTION work.fill_duration_months()
    RETURNS trigger
    LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.period_start IS NOT NULL AND NEW.period_end IS NOT NULL THEN
        NEW.duration_months := work.period_months(NEW.period_start, NEW.period_end, NEW.period_end_type,
                                                  (now() AT TIME ZONE 'Asia/Seoul')::date);
    END IF;
    RETURN NEW;
END
$$;

DROP TRIGGER IF EXISTS trg_fill_duration_months ON work.career;
CREATE TRIGGER trg_fill_duration_months
    BEFORE INSERT OR UPDATE OF period_start, period_end, period_end_type, duration_months ON work.career
    FOR EACH ROW EXECUTE FUNCTION work.fill_duration_months();

DROP TRIGGER IF EXISTS trg_fill_duration_months ON final.participation;
CREATE TRIGGER trg_fill_duration_months
    BEFORE INSERT OR UPDATE OF period_start, period_end, period_end_type, duration_months ON final.participation
    FOR EACH ROW EXECUTE FUNCTION work.fill_duration_months();

DROP TRIGGER IF EXISTS trg_fill_duration_months ON final.participation_segment;
CREATE TRIGGER trg_fill_duration_months
    BEFORE INSERT OR UPDATE OF period_start, period_end, period_end_type, duration_months ON final.participation_segment
    FOR EACH ROW EXECUTE FUNCTION work.fill_duration_months();

-- 참여 중 줄을 오늘 기준으로 다시 셈. 값이 바뀐 줄 수를 돌려줌 (server가 매일, 시작할 때 부름)
CREATE OR REPLACE FUNCTION work.refresh_planned_durations()
    RETURNS integer
    LANGUAGE plpgsql
AS $$
DECLARE
    today date := (now() AT TIME ZONE 'Asia/Seoul')::date;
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

-- 기존 줄 채우기 (날짜가 있는 줄만. 트리거가 같은 값으로 계산)
UPDATE work.career
   SET duration_months = work.period_months(period_start, period_end, period_end_type, (now() AT TIME ZONE 'Asia/Seoul')::date)
 WHERE period_start IS NOT NULL AND period_end IS NOT NULL;
UPDATE final.participation
   SET duration_months = work.period_months(period_start, period_end, period_end_type, (now() AT TIME ZONE 'Asia/Seoul')::date)
 WHERE period_start IS NOT NULL AND period_end IS NOT NULL;
UPDATE final.participation_segment
   SET duration_months = work.period_months(period_start, period_end, period_end_type, (now() AT TIME ZONE 'Asia/Seoul')::date)
 WHERE period_start IS NOT NULL AND period_end IS NOT NULL;

COMMENT ON COLUMN work.career.duration_months IS
    '개월 수. 날짜가 있으면 트리거가 계산(다 채운 개월 + 15일 이상 남으면 올림, 최소 1, 참여 중이면 오늘까지). 날짜 없으면 원천의 N개월';
COMMENT ON COLUMN final.participation.duration_months IS
    '개월 수. 날짜가 있으면 트리거가 계산(다 채운 개월 + 15일 이상 남으면 올림, 최소 1, 참여 중이면 오늘까지). 날짜 없으면 원천의 N개월';
COMMENT ON COLUMN final.participation_segment.duration_months IS
    '개월 수. 날짜가 있으면 트리거가 계산(다 채운 개월 + 15일 이상 남으면 올림, 최소 1, 참여 중이면 오늘까지). 날짜 없으면 원천의 N개월';
