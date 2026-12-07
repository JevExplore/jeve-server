-- 마지막 단계는 기존 컬럼에서 읽고, 이어 묻기로 덮이기 전에 앞 단계의 결과를 보관한다.
ALTER TABLE search.query_history
    ADD COLUMN archived_steps jsonb NOT NULL DEFAULT '{}'::jsonb;
