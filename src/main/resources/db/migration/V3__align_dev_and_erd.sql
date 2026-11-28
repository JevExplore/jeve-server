-- V3: dev(+V2)와 빈 DB(V1→V2) 스키마를 같은 모양으로 맞춤 (#28)
-- 기준: ERD에만 있던 NOT NULL, CHECK, 기본값은 dev에 추가. dev에만 있던 것(created_at, 기본값, UNIQUE, CASCADE FK, 인덱스)은 빈 DB에도 추가.
-- 두 쪽 어디서 돌아도 같은 결과가 나오게 전부 "없으면 추가" 또는 "지우고 다시 만들기"로 씀.
-- 2026-11-26 dev 덤프 복구본에서 새 NOT NULL, CHECK, UNIQUE 위반 0건 확인. 그 뒤 dev 데이터가 조건을 어기면 이 마이그레이션이 실패하고 롤백됨

-- 1. 롤링 배포용 호환 뷰 제거 (V2). 이 뒤로는 V2 이전 이미지로 롤백 불가
DROP VIEW IF EXISTS identity.app_user;

-- 2. 기본값 (dev에 있던 것 + ERD의 pre_hire)
ALTER TABLE dictionary.rule_version ALTER COLUMN conditions SET DEFAULT '{}'::jsonb;
ALTER TABLE final.participation ALTER COLUMN pre_hire SET DEFAULT false;
ALTER TABLE final.participation ALTER COLUMN publish_revision SET DEFAULT 1;
ALTER TABLE final.person_tech ALTER COLUMN publish_revision SET DEFAULT 1;
ALTER TABLE ops.outbox ALTER COLUMN payload_schema_version SET DEFAULT 1;
ALTER TABLE ops.outbox ALTER COLUMN status SET DEFAULT 'pending';
ALTER TABLE work.career ALTER COLUMN pending_branches SET DEFAULT '{}'::text[];
ALTER TABLE work.career ALTER COLUMN review_status SET DEFAULT 'pending';
ALTER TABLE work.norm_item ALTER COLUMN display_order SET DEFAULT 0;
ALTER TABLE work.norm_item ALTER COLUMN status SET DEFAULT 'pending';

-- 3. NOT NULL (ERD)
ALTER TABLE final.participation ALTER COLUMN client_id SET NOT NULL;
ALTER TABLE final.participation ALTER COLUMN domain_id SET NOT NULL;
ALTER TABLE final.person_tech ALTER COLUMN proficiency SET NOT NULL;
ALTER TABLE master.project ALTER COLUMN contract_start SET NOT NULL;
ALTER TABLE master.project ALTER COLUMN contract_end SET NOT NULL;
ALTER TABLE master.project ALTER COLUMN domain_id SET NOT NULL;
ALTER TABLE master.role ALTER COLUMN role_group SET NOT NULL;
ALTER TABLE master.tech ALTER COLUMN category SET NOT NULL;

-- 4. master.*.created_at (dev)
ALTER TABLE master.client ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE master.domain ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE master.program ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE master.role ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE master.tech ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now();

-- 5. CHECK, UNIQUE 없으면 추가
DO $$
DECLARE
    item record;
BEGIN
    FOR item IN
        SELECT *
        FROM (VALUES
            -- ERD
            ('final.participation', 'participation_check',
             'CHECK (pre_hire OR project_id IS NOT NULL)'),
            ('final.participation', 'participation_check1',
             'CHECK ((period_start IS NOT NULL AND period_end IS NOT NULL) OR duration_months IS NOT NULL)'),
            ('final.participation', 'participation_duration_months_check',
             'CHECK (duration_months > 0)'),
            ('final.participation_segment', 'participation_segment_segment_no_check',
             'CHECK (segment_no >= 1)'),
            ('final.participation_segment', 'participation_segment_approval_id_key',
             'UNIQUE (approval_id)'),
            ('work.career', 'career_check',
             'CHECK ((period_start IS NOT NULL AND period_end IS NOT NULL) OR duration_months IS NOT NULL)'),
            ('work.career', 'career_duration_months_check',
             'CHECK (duration_months > 0)'),
            -- dev
            ('final.approval', 'approval_approval_id_row_id_key',
             'UNIQUE (approval_id, row_id)'),
            ('ops.outbox', 'outbox_status_check',
             'CHECK (status IN (''pending'', ''sending'', ''sent'', ''failed''))'),
            ('source.document', 'document_bucket_object_key_content_hash_key',
             'UNIQUE (bucket, object_key, content_hash)')
        ) AS v(tbl, name, def)
    LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_constraint
                       WHERE conrelid = item.tbl::regclass AND conname = item.name) THEN
            EXECUTE format('ALTER TABLE %s ADD CONSTRAINT %I %s', item.tbl, item.name, item.def);
        END IF;
    END LOOP;
END $$;

-- 6. FK 이름을 PostgreSQL 기본 규칙(<테이블>_<컬럼>_fkey)으로 통일 (dev, 빈 DB가 서로 다른 이름을 씀)
DO $$
DECLARE
    item record;
BEGIN
    FOR item IN
        SELECT *
        FROM (VALUES
            ('dictionary.rule_version', 'fk_rule_version_rule', 'rule_version_rule_id_fkey'),
            ('dictionary.rule_version', 'fk_rule_version_evidence_decision', 'rule_version_evidence_decision_id_fkey'),
            ('master.client', 'fk_master_client_domain', 'client_domain_id_fkey'),
            ('work.decision_log', 'fk_decision_log_task', 'decision_log_task_id_fkey')
        ) AS v(tbl, old_name, new_name)
    LOOP
        IF EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conrelid = item.tbl::regclass AND conname = item.old_name) THEN
            EXECUTE format('ALTER TABLE %s RENAME CONSTRAINT %I TO %I', item.tbl, item.old_name, item.new_name);
        END IF;
    END LOOP;
END $$;

-- 7. 세그먼트 FK, UNIQUE는 dev 방식으로 다시 만듦
--    - 참여를 지우면 세그먼트, 세그먼트 역할·기술까지 같이 지움 (참여 재계산 때 통째로 바꿈)
--    - (participation_id, segment_no) UNIQUE와 참여 FK는 DEFERRABLE. 한 트랜잭션에서 세그먼트 번호를 다시 매길 때 중간 충돌 안 나게
--    - 승인 FK는 (approval_id, row_id) 묶음. 세그먼트의 row_id가 그 승인의 row_id와 같아야 함
ALTER TABLE final.participation_segment DROP CONSTRAINT IF EXISTS participation_segment_approval_id_fkey;
ALTER TABLE final.participation_segment DROP CONSTRAINT IF EXISTS participation_segment_approval_id_row_id_fkey;
ALTER TABLE final.participation_segment
    ADD CONSTRAINT participation_segment_approval_id_row_id_fkey
        FOREIGN KEY (approval_id, row_id) REFERENCES final.approval (approval_id, row_id);

ALTER TABLE final.participation_segment DROP CONSTRAINT IF EXISTS participation_segment_participation_id_fkey;
ALTER TABLE final.participation_segment
    ADD CONSTRAINT participation_segment_participation_id_fkey
        FOREIGN KEY (participation_id) REFERENCES final.participation (participation_id)
            ON UPDATE CASCADE ON DELETE CASCADE DEFERRABLE INITIALLY DEFERRED;

ALTER TABLE final.participation_segment DROP CONSTRAINT IF EXISTS participation_segment_participation_id_segment_no_key;
ALTER TABLE final.participation_segment
    ADD CONSTRAINT participation_segment_participation_id_segment_no_key
        UNIQUE (participation_id, segment_no) DEFERRABLE INITIALLY DEFERRED;

ALTER TABLE final.segment_role DROP CONSTRAINT IF EXISTS segment_role_row_id_fkey;
ALTER TABLE final.segment_role
    ADD CONSTRAINT segment_role_row_id_fkey
        FOREIGN KEY (row_id) REFERENCES final.participation_segment (row_id) ON DELETE CASCADE;

ALTER TABLE final.segment_tech DROP CONSTRAINT IF EXISTS segment_tech_row_id_fkey;
ALTER TABLE final.segment_tech
    ADD CONSTRAINT segment_tech_row_id_fkey
        FOREIGN KEY (row_id) REFERENCES final.participation_segment (row_id) ON DELETE CASCADE;

-- 8. 조회 인덱스 (dev)
-- dev에만 있던 두 개는 V2의 idx_participation_person, idx_outbox_pending과 같은 컬럼이라 지움 (같은 인덱스 두 벌)
DROP INDEX IF EXISTS final.participation_person_id_idx;
DROP INDEX IF EXISTS ops.outbox_status_next_retry_at_idx;
CREATE INDEX IF NOT EXISTS approval_row_id_idx ON final.approval (row_id);
CREATE INDEX IF NOT EXISTS participation_project_id_idx ON final.participation (project_id);
CREATE INDEX IF NOT EXISTS project_client_id_idx ON master.project (client_id);
CREATE INDEX IF NOT EXISTS project_program_id_idx ON master.project (program_id);
CREATE INDEX IF NOT EXISTS row_person_id_idx ON source."row" (person_id);
CREATE INDEX IF NOT EXISTS career_review_status_idx ON work.career (review_status);
CREATE INDEX IF NOT EXISTS decision_log_item_id_idx ON work.decision_log (item_id);
CREATE INDEX IF NOT EXISTS norm_item_row_id_source_revision_idx ON work.norm_item (row_id, source_revision);
CREATE INDEX IF NOT EXISTS norm_item_status_idx ON work.norm_item (status);
