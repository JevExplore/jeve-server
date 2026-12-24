-- 지난 단계에서 이어 물은 질문의 앞 단계 번호. {"5": 2}면 5단계는 2단계에서 갈라진 질문.
-- 바로 앞 단계에서 이어 물었으면 안 적는다. 그래서 기존 기록과 롤링 배포 중 이전 애플리케이션이 붙인 단계는 비어 있어도 맞다.
ALTER TABLE search.query_history
    ADD COLUMN step_parents jsonb NOT NULL DEFAULT '{}'::jsonb;
