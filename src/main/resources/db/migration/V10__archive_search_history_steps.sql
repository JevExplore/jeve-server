-- 마지막 단계는 기존 컬럼에서 읽고, 이어 묻기로 덮이기 전에 앞 단계의 결과를 보관한다.
ALTER TABLE search.query_history
    ADD COLUMN archived_steps jsonb NOT NULL DEFAULT '{}'::jsonb;

-- 롤링 배포·롤백 중 기존 애플리케이션의 UPDATE도 앞 단계를 보관한다.
CREATE FUNCTION search.archive_previous_query_step()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.archived_steps := OLD.archived_steps || jsonb_build_object(
        OLD.last_step::text, jsonb_build_object(
            'cypher', OLD.cypher,
            'cypherParams', OLD.cypher_params,
            'resultCount', OLD.result_count,
            'askedAt', OLD.updated_at));
    RETURN NEW;
END;
$$;

CREATE TRIGGER archive_previous_query_step
BEFORE UPDATE OF last_step ON search.query_history
FOR EACH ROW WHEN (NEW.last_step > OLD.last_step)
EXECUTE FUNCTION search.archive_previous_query_step();
