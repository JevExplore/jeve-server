-- V7: dev RDS 칼럼 타입을 ERD(빈 DB에 V1~V6을 돌린 결과)에 맞춤 (#110)
-- dev는 Flyway 전에 손으로 만든 스키마라 V2·V3로 칸·제약·FK는 맞췄지만 칼럼 타입 55개가 달랐음
-- (2026-12-01 dev 구조 덤프와 빈 DB 비교. ID 칸이 dev는 varchar(50)/(100), ERD는 varchar(10)/(20) 등).
-- 타입이 다른 칸만 바꿔서 빈 DB·로컬에서는 아무것도 안 함.
-- 좁히는 칸은 dev 데이터 최대 길이를 재서 모두 ERD 길이 안에 들어가는 걸 확인함 (넘는 행 0).
-- 그래도 안 맞는 값이 있으면 ALTER가 실패하고 이 마이그레이션 전체가 롤백돼서 dev는 그대로 남음 (PostgreSQL DDL은 트랜잭션)
-- 좁히는 ALTER는 테이블을 다시 써서 그 테이블에 잠금이 걸림. dev 테이블은 1만 행 남짓이라 금방 끝남

-- 칸을 쓰는 뷰는 타입을 못 바꿔서 지웠다 V2와 같은 정의로 다시 만듦
DROP VIEW IF EXISTS final.participation_role;
DROP VIEW IF EXISTS final.participation_tech;

DO $$
DECLARE
    target record;
    current_type text;
BEGIN
    FOR target IN
        SELECT * FROM (VALUES
            ('dictionary', 'rule_version', 'client_id', 'character varying(10)'),
            ('dictionary', 'rule_version', 'project_id', 'character varying(10)'),
            ('dictionary', 'rule_version', 'role_id', 'character varying(10)'),
            ('dictionary', 'rule_version', 'tech_id', 'character varying(10)'),
            ('final', 'approval', 'row_id', 'character varying(20)'),
            ('final', 'participation', 'client_id', 'character varying(10)'),
            ('final', 'participation', 'domain_id', 'character varying(10)'),
            ('final', 'participation', 'participation_id', 'character varying(20)'),
            ('final', 'participation', 'period_end_type', 'character varying(20)'),
            ('final', 'participation', 'person_id', 'character varying(10)'),
            ('final', 'participation', 'program_id', 'character varying(10)'),
            ('final', 'participation', 'project_id', 'character varying(10)'),
            ('final', 'participation_segment', 'participation_id', 'character varying(20)'),
            ('final', 'participation_segment', 'period_end_type', 'character varying(20)'),
            ('final', 'participation_segment', 'row_id', 'character varying(20)'),
            ('final', 'person_tech', 'person_id', 'character varying(10)'),
            ('final', 'person_tech', 'proficiency', 'character varying(2)'),
            ('final', 'person_tech', 'tech_id', 'character varying(10)'),
            ('final', 'segment_role', 'role_id', 'character varying(10)'),
            ('final', 'segment_role', 'row_id', 'character varying(20)'),
            ('final', 'segment_tech', 'row_id', 'character varying(20)'),
            ('final', 'segment_tech', 'tech_id', 'character varying(10)'),
            ('identity', 'person', 'person_id', 'character varying(10)'),
            ('master', 'client', 'client_id', 'character varying(10)'),
            ('master', 'domain', 'domain_id', 'character varying(10)'),
            ('master', 'program', 'client_id', 'character varying(10)'),
            ('master', 'program', 'program_id', 'character varying(10)'),
            ('master', 'program', 'type', 'character varying(20)'),
            ('master', 'project', 'client_id', 'character varying(10)'),
            ('master', 'project', 'domain_id', 'character varying(10)'),
            ('master', 'project', 'program_id', 'character varying(10)'),
            ('master', 'project', 'project_id', 'character varying(10)'),
            ('master', 'role', 'full_name', 'character varying(100)'),
            ('master', 'role', 'name', 'character varying(50)'),
            ('master', 'role', 'role_group', 'character varying(10)'),
            ('master', 'role', 'role_id', 'character varying(10)'),
            ('master', 'tech', 'tech_id', 'character varying(10)'),
            ('ops', 'outbox', 'aggregate', 'character varying(20)'),
            ('ops', 'outbox', 'aggregate_id', 'character varying(20)'),
            ('ops', 'outbox', 'event_type', 'character varying(10)'),
            ('ops', 'outbox', 'person_id', 'character varying(10)'),
            ('source', 'row', 'person_id', 'character varying(10)'),
            ('source', 'row', 'row_id', 'character varying(20)'),
            ('work', 'career', 'period_end_type', 'character varying(20)'),
            ('work', 'career', 'review_status', 'character varying(20)'),
            ('work', 'career', 'row_id', 'character varying(20)'),
            ('work', 'decision_log', 'method', 'character varying(10)'),
            ('work', 'norm_item', 'client_id', 'character varying(10)'),
            ('work', 'norm_item', 'confidence', 'numeric(5,4)'),
            ('work', 'norm_item', 'domain_id', 'character varying(10)'),
            ('work', 'norm_item', 'project_id', 'character varying(10)'),
            ('work', 'norm_item', 'proposed_by', 'character varying(10)'),
            ('work', 'norm_item', 'role_id', 'character varying(10)'),
            ('work', 'norm_item', 'row_id', 'character varying(20)'),
            ('work', 'norm_item', 'tech_id', 'character varying(10)')
        ) AS v(schema_name, table_name, column_name, erd_type)
    LOOP
        SELECT format_type(a.atttypid, a.atttypmod) INTO current_type
          FROM pg_attribute a
         WHERE a.attrelid = format('%I.%I', target.schema_name, target.table_name)::regclass
           AND a.attname = target.column_name
           AND NOT a.attisdropped;
        IF current_type IS NULL THEN
            RAISE EXCEPTION 'V7: %.%.% 칸이 없음', target.schema_name, target.table_name, target.column_name;
        END IF;
        IF current_type <> target.erd_type THEN
            EXECUTE format('ALTER TABLE %I.%I ALTER COLUMN %I TYPE %s',
                           target.schema_name, target.table_name, target.column_name, target.erd_type);
        END IF;
    END LOOP;
END $$;

CREATE VIEW final.participation_role AS
SELECT DISTINCT ps.participation_id, sr.role_id
FROM final.participation_segment ps
JOIN final.segment_role sr ON sr.row_id = ps.row_id;

CREATE VIEW final.participation_tech AS
SELECT DISTINCT ps.participation_id, st.tech_id
FROM final.participation_segment ps
JOIN final.segment_tech st ON st.row_id = ps.row_id;
