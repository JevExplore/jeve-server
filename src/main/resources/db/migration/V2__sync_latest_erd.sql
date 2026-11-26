-- 최신 JevE ERD 동기화 (정규화 DB 27개 + 로그인/채팅 DB 2개 = 29개 테이블 + 뷰 2개)
-- 대상 환경:
--   1) 신규 로컬/테스트 DB (V1 이후 실행) -> 29개 테이블 + 2개 뷰 전체 생성
--   2) 기존 RDS p2_3 (01/02/03 적재 후 Flyway V1 베이스라인) -> 기존 데이터 무손실 in-place 업그레이드 (talent_v2 미접촉)

CREATE SCHEMA IF NOT EXISTS auth;
CREATE SCHEMA IF NOT EXISTS search;
CREATE SCHEMA IF NOT EXISTS master;
CREATE SCHEMA IF NOT EXISTS dictionary;
CREATE SCHEMA IF NOT EXISTS source;
CREATE SCHEMA IF NOT EXISTS identity;
CREATE SCHEMA IF NOT EXISTS work;
CREATE SCHEMA IF NOT EXISTS final;
CREATE SCHEMA IF NOT EXISTS ops;

-- 1. 로그인 DB 논리 분리 (auth.app_user, search.query_history)
CREATE TABLE IF NOT EXISTS auth.app_user (
    user_id       uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    login_id      varchar(100) NOT NULL UNIQUE,
    password_hash varchar(100) NOT NULL,
    display_name  varchar(100) NOT NULL,
    user_role     varchar(20)  NOT NULL CHECK (user_role IN ('USER', 'ADMIN')),
    is_active     boolean      NOT NULL DEFAULT true,
    created_at    timestamptz  NOT NULL DEFAULT now(),
    updated_at    timestamptz  NOT NULL DEFAULT now()
);

DO $$
DECLARE
    rec record;
BEGIN
    IF to_regclass('identity.app_user') IS NOT NULL THEN
        INSERT INTO auth.app_user (
            user_id, login_id, password_hash, display_name,
            user_role, is_active, created_at, updated_at
        )
        SELECT user_id, login_id, password_hash, display_name,
               user_role, is_active, created_at, updated_at
        FROM identity.app_user
        ON CONFLICT (login_id) DO NOTHING;

        IF EXISTS (
            SELECT 1 FROM identity.app_user o
            WHERE NOT EXISTS (
                SELECT 1 FROM auth.app_user n WHERE n.user_id = o.user_id
            )
        ) THEN
            RAISE EXCEPTION 'identity.app_user migration conflict: user_id mismatch in auth.app_user';
        END IF;

        FOR rec IN
            SELECT n.nspname AS schema_name,
                   c.relname AS table_name,
                   con.conname AS constraint_name
            FROM pg_constraint con
            JOIN pg_class c ON c.oid = con.conrelid
            JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE con.contype = 'f'
              AND con.confrelid = 'identity.app_user'::regclass
        LOOP
            EXECUTE format(
                'ALTER TABLE %I.%I DROP CONSTRAINT IF EXISTS %I',
                rec.schema_name, rec.table_name, rec.constraint_name
            );
        END LOOP;

        DROP TABLE identity.app_user;
    END IF;
END $$;

-- 롤링 배포 중 예전 파드(identity.app_user 기준)가 계속 로그인·토큰 검증을 할 수 있게 남겨두는 호환 뷰.
-- 단순 뷰라 SELECT/INSERT/UPDATE가 auth.app_user로 그대로 간다. 롤아웃 끝나면 V3에서 지운다
CREATE OR REPLACE VIEW identity.app_user AS
SELECT user_id, login_id, password_hash, display_name,
       user_role, is_active, created_at, updated_at
FROM auth.app_user;

CREATE TABLE IF NOT EXISTS search.query_history (
    history_id    uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       uuid        NOT NULL REFERENCES auth.app_user(user_id),
    question_text text        NOT NULL,
    cypher        text        NOT NULL,
    cypher_params jsonb       NOT NULL DEFAULT '{}'::jsonb,
    followups     jsonb       NOT NULL DEFAULT '[]'::jsonb,
    last_step     int         NOT NULL DEFAULT 1 CHECK (last_step >= 1),
    is_hidden     boolean     NOT NULL DEFAULT false,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_query_history_user_recent
    ON search.query_history (user_id, updated_at);

-- 2. 06 마스터
CREATE TABLE IF NOT EXISTS master.domain (
    domain_id varchar(10)  PRIMARY KEY,
    name      varchar(100) NOT NULL
);

CREATE TABLE IF NOT EXISTS master.client (
    client_id    varchar(10)  PRIMARY KEY,
    name         varchar(200) NOT NULL,
    display_name varchar(200) NOT NULL,
    abbr         varchar(30),
    dart_code    varchar(30),
    domain_id    varchar(10)  NOT NULL REFERENCES master.domain(domain_id),
    code_note    text
);

DO $$
BEGIN
    ALTER TABLE master.client ADD COLUMN IF NOT EXISTS abbr      varchar(30);
    ALTER TABLE master.client ADD COLUMN IF NOT EXISTS domain_id varchar(10);
    ALTER TABLE master.client ADD COLUMN IF NOT EXISTS code_note text;

    IF to_regclass('talent_v2.client') IS NOT NULL THEN
        UPDATE master.client c
           SET abbr         = COALESCE(c.abbr, t.abbr),
               domain_id    = COALESCE(c.domain_id, t.domain_id),
               display_name = COALESCE(c.display_name, t.display_name, c.name)
          FROM talent_v2.client t
         WHERE t.client_id = c.client_id;
    END IF;

    UPDATE master.client SET display_name = name WHERE display_name IS NULL;
    ALTER TABLE master.client ALTER COLUMN display_name SET NOT NULL;

    IF NOT EXISTS (SELECT 1 FROM master.client WHERE domain_id IS NULL) THEN
        ALTER TABLE master.client ALTER COLUMN domain_id SET NOT NULL;
    ELSE
        RAISE EXCEPTION 'master.client.domain_id contains NULL values; cannot enforce NOT NULL';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'master.client'::regclass
          AND contype = 'f'
          AND confrelid = 'master.domain'::regclass
    ) THEN
        ALTER TABLE master.client
            ADD CONSTRAINT fk_master_client_domain
            FOREIGN KEY (domain_id) REFERENCES master.domain(domain_id);
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS master.program (
    program_id varchar(10)  PRIMARY KEY,
    name       varchar(300) NOT NULL,
    client_id  varchar(10)  NOT NULL REFERENCES master.client(client_id),
    type       varchar(20)  NOT NULL
               CHECK (type IN ('단계형', '일반', '연도별 운영', '연도별 용역', '대형'))
);

DO $$
DECLARE
    rec record;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM master.program WHERE client_id IS NULL) THEN
        ALTER TABLE master.program ALTER COLUMN client_id SET NOT NULL;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM master.program WHERE type IS NULL) THEN
        ALTER TABLE master.program ALTER COLUMN type SET NOT NULL;
    END IF;

    FOR rec IN
        SELECT conname FROM pg_constraint
        WHERE conrelid = 'master.program'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%type%'
    LOOP
        EXECUTE format('ALTER TABLE master.program DROP CONSTRAINT IF EXISTS %I', rec.conname);
    END LOOP;

    ALTER TABLE master.program
        ADD CONSTRAINT chk_master_program_type
        CHECK (type IN ('단계형', '일반', '연도별 운영', '연도별 용역', '대형'));
END $$;

CREATE TABLE IF NOT EXISTS master.project (
    project_id     varchar(10)  PRIMARY KEY,
    name           varchar(300) NOT NULL,
    client_id      varchar(10)  NOT NULL REFERENCES master.client(client_id),
    domain_id      varchar(10)  NOT NULL REFERENCES master.domain(domain_id),
    program_id     varchar(10)  REFERENCES master.program(program_id),
    contract_start date         NOT NULL,
    contract_end   date         NOT NULL,
    revision       bigint       NOT NULL DEFAULT 1,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    updated_at     timestamptz  NOT NULL DEFAULT now()
);

-- 기존 RDS는 구버전 컬럼명(contract_start_date/contract_end_date)이라 CREATE TABLE IF NOT EXISTS 로는 안 바뀜. 최신 ERD 이름으로 맞춤
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = 'master' AND table_name = 'project' AND column_name = 'contract_start_date')
       AND NOT EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = 'master' AND table_name = 'project' AND column_name = 'contract_start') THEN
        ALTER TABLE master.project RENAME COLUMN contract_start_date TO contract_start;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = 'master' AND table_name = 'project' AND column_name = 'contract_end_date')
       AND NOT EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = 'master' AND table_name = 'project' AND column_name = 'contract_end') THEN
        ALTER TABLE master.project RENAME COLUMN contract_end_date TO contract_end;
    END IF;
END $$;

ALTER TABLE master.project ADD COLUMN IF NOT EXISTS revision   bigint      NOT NULL DEFAULT 1;
ALTER TABLE master.project ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE master.project ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

CREATE TABLE IF NOT EXISTS master.role (
    role_id    varchar(10)  PRIMARY KEY,
    name       varchar(50)  NOT NULL,
    role_group varchar(10)  NOT NULL,
    full_name  varchar(100),
    ko_name    varchar(100)
);

CREATE TABLE IF NOT EXISTS master.tech (
    tech_id  varchar(10)  PRIMARY KEY,
    name     varchar(100) NOT NULL,
    category varchar(100) NOT NULL
);

CREATE TABLE IF NOT EXISTS master.change_log (
    change_id    uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    entity       varchar(30) NOT NULL,
    entity_key   varchar(10),
    change       varchar(30) NOT NULL,
    status       varchar(20) NOT NULL DEFAULT 'applied'
                 CHECK (status IN ('requested', 'applied', 'rejected')),
    task_id      uuid,
    before_value jsonb,
    after_value  jsonb,
    reason       text,
    requested_by uuid,
    changed_by   uuid,
    requested_at timestamptz,
    changed_at   timestamptz,
    CONSTRAINT chk_master_change_log_requested
        CHECK (status <> 'requested' OR requested_at IS NOT NULL),
    CONSTRAINT chk_master_change_log_applied
        CHECK (status <> 'applied' OR (entity_key IS NOT NULL AND changed_at IS NOT NULL))
);

-- 3. 01 원천
CREATE TABLE IF NOT EXISTS source.document (
    source_id     uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    bucket        varchar(100) NOT NULL,
    object_key    text         NOT NULL,
    s3_version_id text,
    content_hash  varchar(64)  NOT NULL,
    ingested_at   timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS identity.person (
    person_id     varchar(10)  PRIMARY KEY,
    person_name   varchar(100) NOT NULL,
    start_year    date         NOT NULL,
    ax_start_year date         NOT NULL,
    revision      bigint       NOT NULL DEFAULT 1,
    updated_at    timestamptz  NOT NULL DEFAULT now()
);

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'identity'
          AND table_name = 'person'
          AND column_name = 'start_year'
          AND data_type = 'integer'
    ) THEN
        ALTER TABLE identity.person
            ALTER COLUMN start_year    TYPE date USING to_date(start_year::text, 'YYYYMMDD'),
            ALTER COLUMN ax_start_year TYPE date USING to_date(ax_start_year::text, 'YYYYMMDD');
    END IF;

    IF NOT EXISTS (SELECT 1 FROM identity.person WHERE start_year IS NULL OR ax_start_year IS NULL) THEN
        ALTER TABLE identity.person
            ALTER COLUMN start_year    SET NOT NULL,
            ALTER COLUMN ax_start_year SET NOT NULL;
    ELSE
        RAISE EXCEPTION 'identity.person start_year/ax_start_year contains NULL values; cannot enforce NOT NULL';
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS source."row" (
    row_id          varchar(20) NOT NULL,
    source_revision bigint      NOT NULL,
    source_id       uuid        NOT NULL REFERENCES source.document(source_id),
    person_id       varchar(10) NOT NULL REFERENCES identity.person(person_id),
    source_locator  text,
    raw_json        jsonb       NOT NULL,
    raw_hash        varchar(64) NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (row_id, source_revision)
);

-- 4. 07 사전
CREATE TABLE IF NOT EXISTS dictionary.catalog (
    catalog_id              int          PRIMARY KEY,
    revision                bigint       NOT NULL,
    schema_version          int          NOT NULL DEFAULT 3,
    dictionary_version      varchar(20)  NOT NULL DEFAULT '0.4.0',
    baseline_cutoff         date         NOT NULL DEFAULT DATE '2022-12-31',
    auto_confirm_threshold  decimal(3,2) NOT NULL DEFAULT 0.85,
    auto_register_threshold decimal(3,2) NOT NULL DEFAULT 0.95,
    updated_at              timestamptz  NOT NULL DEFAULT now()
);

ALTER TABLE dictionary.catalog ADD COLUMN IF NOT EXISTS schema_version          int          NOT NULL DEFAULT 3;
ALTER TABLE dictionary.catalog ADD COLUMN IF NOT EXISTS dictionary_version      varchar(20)  NOT NULL DEFAULT '0.4.0';
ALTER TABLE dictionary.catalog ADD COLUMN IF NOT EXISTS baseline_cutoff         date         NOT NULL DEFAULT DATE '2022-12-31';
ALTER TABLE dictionary.catalog ADD COLUMN IF NOT EXISTS auto_confirm_threshold  decimal(3,2) NOT NULL DEFAULT 0.85;
ALTER TABLE dictionary.catalog ADD COLUMN IF NOT EXISTS auto_register_threshold decimal(3,2) NOT NULL DEFAULT 0.95;

CREATE TABLE IF NOT EXISTS dictionary.rule (
    rule_id    uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS dictionary.rule_version (
    rule_id              uuid        NOT NULL REFERENCES dictionary.rule(rule_id),
    revision             bigint      NOT NULL,
    entity_type          varchar(20) NOT NULL,
    alias_key            text        NOT NULL,
    scope_key            text,
    conditions           jsonb,
    project_id           varchar(10) REFERENCES master.project(project_id),
    client_id            varchar(10) REFERENCES master.client(client_id),
    role_id              varchar(10) REFERENCES master.role(role_id),
    tech_id              varchar(10) REFERENCES master.tech(tech_id),
    origin               varchar(20) NOT NULL,
    evidence_decision_id uuid,
    status               varchar(20) NOT NULL DEFAULT 'active',
    block_reason         varchar(30),
    created_at           timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (rule_id, revision)
);

DO $$
DECLARE
    rec record;
BEGIN
    FOR rec IN
        SELECT conname FROM pg_constraint
        WHERE conrelid = 'dictionary.rule_version'::regclass
          AND contype = 'c'
    LOOP
        EXECUTE format('ALTER TABLE dictionary.rule_version DROP CONSTRAINT IF EXISTS %I', rec.conname);
    END LOOP;

    ALTER TABLE dictionary.rule_version ADD COLUMN IF NOT EXISTS alias_key    text;
    ALTER TABLE dictionary.rule_version ADD COLUMN IF NOT EXISTS scope_key    text;
    ALTER TABLE dictionary.rule_version ADD COLUMN IF NOT EXISTS status       varchar(20) NOT NULL DEFAULT 'active';
    ALTER TABLE dictionary.rule_version ADD COLUMN IF NOT EXISTS block_reason varchar(30);
    ALTER TABLE dictionary.rule_version ALTER COLUMN conditions DROP NOT NULL;

    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'dictionary' AND table_name = 'rule' AND column_name = 'alias_key'
    ) THEN
        UPDATE dictionary.rule_version rv
           SET alias_key = COALESCE(rv.alias_key, r.alias_key),
               scope_key = COALESCE(rv.scope_key, NULLIF(r.scope_key, 'global'))
          FROM dictionary.rule r
         WHERE r.rule_id = rv.rule_id;

        -- 구버전 복합 FK(rule_id, entity_type) 및 dictionary.rule 의 구 제약 선행 제거
        FOR rec IN
            SELECT conname FROM pg_constraint
            WHERE conrelid = 'dictionary.rule_version'::regclass
              AND contype = 'f'
              AND confrelid = 'dictionary.rule'::regclass
        LOOP
            EXECUTE format('ALTER TABLE dictionary.rule_version DROP CONSTRAINT IF EXISTS %I', rec.conname);
        END LOOP;

        FOR rec IN
            SELECT conname FROM pg_constraint
            WHERE conrelid = 'dictionary.rule'::regclass
              AND contype IN ('f', 'c', 'u')
        LOOP
            EXECUTE format('ALTER TABLE dictionary.rule DROP CONSTRAINT IF EXISTS %I', rec.conname);
        END LOOP;

        ALTER TABLE dictionary.rule DROP COLUMN IF EXISTS entity_type;
        ALTER TABLE dictionary.rule DROP COLUMN IF EXISTS alias_key;
        ALTER TABLE dictionary.rule DROP COLUMN IF EXISTS scope_key;
        ALTER TABLE dictionary.rule DROP COLUMN IF EXISTS current_revision;
    END IF;

    -- 단일 열 FK(rule_id -> dictionary.rule.rule_id) 보장
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'dictionary.rule_version'::regclass
          AND contype = 'f'
          AND confrelid = 'dictionary.rule'::regclass
    ) THEN
        ALTER TABLE dictionary.rule_version
            ADD CONSTRAINT fk_rule_version_rule
            FOREIGN KEY (rule_id) REFERENCES dictionary.rule(rule_id);
    END IF;

    UPDATE dictionary.rule_version SET origin = 'baseline' WHERE origin = 'seed';

    IF NOT EXISTS (SELECT 1 FROM dictionary.rule_version WHERE alias_key IS NULL) THEN
        ALTER TABLE dictionary.rule_version ALTER COLUMN alias_key SET NOT NULL;
    ELSE
        RAISE EXCEPTION 'dictionary.rule_version.alias_key contains NULL values; cannot enforce NOT NULL';
    END IF;

    ALTER TABLE dictionary.rule_version DROP COLUMN IF EXISTS domain_id;
    ALTER TABLE dictionary.rule_version DROP COLUMN IF EXISTS created_by;

    ALTER TABLE dictionary.rule_version
        ADD CONSTRAINT chk_rule_version_entity_type
            CHECK (entity_type IN ('client', 'tech', 'role', 'project')),
        ADD CONSTRAINT chk_rule_version_origin
            CHECK (origin IN ('baseline', 'user2', 'jev')),
        ADD CONSTRAINT chk_rule_version_status
            CHECK (status IN ('active', 'blocked', 'inactive')),
        ADD CONSTRAINT chk_rule_version_block_reason
            CHECK (block_reason IS NULL OR block_reason IN ('AMBIGUOUS', 'CONFLICT')),
        ADD CONSTRAINT chk_rule_version_blocked_pair
            CHECK ((status = 'blocked') = (block_reason IS NOT NULL));
END $$;

-- 5. 02 판정과 User2
CREATE TABLE IF NOT EXISTS work.career (
    row_id                     varchar(20) NOT NULL,
    source_revision            bigint      NOT NULL,
    pre_hire                   boolean,
    performed_project_name     text,
    period_start               date,
    period_end                 date,
    duration_months            int         CHECK (duration_months > 0),
    period_end_type            varchar(20) CHECK (period_end_type IN ('recorded', 'planned')),
    load_phase                 varchar(20) CONSTRAINT chk_work_career_load_phase CHECK (load_phase IN ('baseline', 'incremental')),
    review_status              varchar(20) NOT NULL
                               CHECK (review_status IN ('auto', 'pending', 'approved', 'held')),
    pending_branches           text[],
    revision                   bigint      NOT NULL DEFAULT 1,
    evaluated_catalog_revision bigint,
    updated_at                 timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (row_id, source_revision),
    FOREIGN KEY (row_id, source_revision) REFERENCES source."row"(row_id, source_revision),
    CHECK ((period_start IS NOT NULL AND period_end IS NOT NULL) OR duration_months IS NOT NULL)
);

DO $$
BEGIN
    ALTER TABLE work.career ADD COLUMN IF NOT EXISTS load_phase varchar(20);
    ALTER TABLE work.career ALTER COLUMN pending_branches DROP NOT NULL;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'work.career'::regclass
          AND conname = 'chk_work_career_load_phase'
    ) THEN
        ALTER TABLE work.career
            ADD CONSTRAINT chk_work_career_load_phase
            CHECK (load_phase IS NULL OR load_phase IN ('baseline', 'incremental'));
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS work.norm_item (
    item_id                    uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    row_id                     varchar(20)  NOT NULL,
    source_revision            bigint       NOT NULL,
    source_locator             text,
    branch                     varchar(20)  NOT NULL
                               CHECK (branch IN ('client_project', 'tech', 'role', 'period')),
    field_name                 varchar(20)  NOT NULL
                               CHECK (field_name IN ('client', 'project', 'tech', 'role', 'period')),
    display_order              int          NOT NULL,
    raw_value                  text         NOT NULL DEFAULT '',
    alias_key                  text,
    status                     varchar(20)  NOT NULL
                               CHECK (status IN ('auto', 'pending', 'approved', 'rejected')),
    reason_code                varchar(30)
                               CHECK (reason_code IN (
                                   'LOW_PROB', 'UNSURE', 'NOT_LISTED', 'END_LOW', 'LIMIT',
                                   'NEW_CLIENT', 'NO_CANDIDATE', 'CLIENT_BLANK', 'DURATION_ONLY',
                                   'PERIOD_FORMAT', 'HIRE_DATE_UNKNOWN'
                               )),
    project_id                 varchar(10)  REFERENCES master.project(project_id),
    client_id                  varchar(10)  REFERENCES master.client(client_id),
    domain_id                  varchar(10)  REFERENCES master.domain(domain_id),
    role_id                    varchar(10)  REFERENCES master.role(role_id),
    tech_id                    varchar(10)  REFERENCES master.tech(tech_id),
    proposed_by                varchar(10)  CHECK (proposed_by IN ('dict', 'jev', 'user2')),
    confidence                 decimal(5,4),
    applied_rule_id            uuid,
    applied_rule_revision      bigint,
    evaluated_catalog_revision bigint,
    input_fingerprint          varchar(64),
    revision                   bigint       NOT NULL DEFAULT 1,
    updated_at                 timestamptz  NOT NULL DEFAULT now(),
    FOREIGN KEY (row_id, source_revision) REFERENCES work.career(row_id, source_revision),
    FOREIGN KEY (applied_rule_id, applied_rule_revision) REFERENCES dictionary.rule_version(rule_id, revision)
);

DO $$
DECLARE
    rec record;
BEGIN
    FOR rec IN
        SELECT conname FROM pg_constraint
        WHERE conrelid = 'work.norm_item'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%reason_code%'
    LOOP
        EXECUTE format('ALTER TABLE work.norm_item DROP CONSTRAINT IF EXISTS %I', rec.conname);
    END LOOP;

    ALTER TABLE work.norm_item ALTER COLUMN reason_code TYPE varchar(30);
    ALTER TABLE work.norm_item
        ADD CONSTRAINT chk_work_norm_item_reason_code
        CHECK (reason_code IS NULL OR reason_code IN (
            'LOW_PROB', 'UNSURE', 'NOT_LISTED', 'END_LOW', 'LIMIT',
            'NEW_CLIENT', 'NO_CANDIDATE', 'CLIENT_BLANK', 'DURATION_ONLY',
            'PERIOD_FORMAT', 'HIRE_DATE_UNKNOWN'
        ));
END $$;

DO $$
DECLARE
    cnt bigint;
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'work' AND table_name = 'review_task' AND column_name = 'item_id'
    ) THEN
        SELECT count(*) INTO cnt FROM work.review_task;
        IF cnt > 0 THEN
            RAISE EXCEPTION 'work.review_task has % existing rows; manual migration required', cnt;
        END IF;
        DROP TABLE work.review_task CASCADE;
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS work.review_task (
    task_id                uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    row_id                 varchar(20) NOT NULL,
    source_revision        bigint      NOT NULL,
    branch                 varchar(20) NOT NULL
                           CHECK (branch IN ('client_project', 'tech', 'role', 'period')),
    status                 varchar(20) NOT NULL
                           CHECK (status IN ('open', 'answered', 'held')),
    reason_codes           text[]      NOT NULL,
    candidates             jsonb       NOT NULL DEFAULT '[]'::jsonb,
    context                jsonb,
    assignee_id            uuid,
    answer_action          varchar(20)
                           CHECK (answer_action IN ('approve', 'change', 'hold', 'reject', 'request_master')),
    answer_value           jsonb,
    answer_comment         text,
    register_alias         boolean     NOT NULL DEFAULT false,
    answered_by            uuid,
    answered_at            timestamptz,
    opened_career_revision bigint      NOT NULL,
    revision               bigint      NOT NULL DEFAULT 1,
    lease_expires_at       timestamptz,
    created_at             timestamptz NOT NULL DEFAULT now(),
    resolved_at            timestamptz,
    UNIQUE (row_id, source_revision, branch, opened_career_revision),
    FOREIGN KEY (row_id, source_revision) REFERENCES work.career(row_id, source_revision),
    CONSTRAINT chk_review_task_action_required
        CHECK (status = 'open' OR answer_action IS NOT NULL),
    CONSTRAINT chk_review_task_held_match
        CHECK ((status = 'held') = (answer_action IS NOT DISTINCT FROM 'hold'))
);

CREATE TABLE IF NOT EXISTS work.review_task_item (
    task_id uuid NOT NULL REFERENCES work.review_task(task_id),
    item_id uuid NOT NULL REFERENCES work.norm_item(item_id),
    PRIMARY KEY (task_id, item_id)
);

CREATE TABLE IF NOT EXISTS work.decision_log (
    decision_id       uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    item_id           uuid        NOT NULL REFERENCES work.norm_item(item_id),
    item_revision     bigint      NOT NULL,
    method            varchar(10) NOT NULL CHECK (method IN ('dict', 'jev', 'user2')),
    task_id           uuid        REFERENCES work.review_task(task_id),
    actor_id          uuid,
    before_value      jsonb,
    after_value       jsonb,
    input_fingerprint varchar(64),
    rule_id           uuid,
    rule_revision     bigint,
    catalog_revision  bigint,
    model_info        jsonb,
    reason            text,
    created_at        timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (rule_id, rule_revision) REFERENCES dictionary.rule_version(rule_id, revision)
);

DO $$
BEGIN
    ALTER TABLE work.decision_log ADD COLUMN IF NOT EXISTS task_id uuid;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'work.decision_log'::regclass
          AND contype = 'f'
          AND confrelid = 'work.review_task'::regclass
    ) THEN
        ALTER TABLE work.decision_log
            ADD CONSTRAINT fk_decision_log_task
            FOREIGN KEY (task_id) REFERENCES work.review_task(task_id);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'dictionary.rule_version'::regclass
          AND contype = 'f'
          AND confrelid = 'work.decision_log'::regclass
    ) THEN
        ALTER TABLE dictionary.rule_version
            ADD CONSTRAINT fk_rule_version_evidence_decision
            FOREIGN KEY (evidence_decision_id) REFERENCES work.decision_log(decision_id);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'master.change_log'::regclass
          AND contype = 'f'
          AND confrelid = 'work.review_task'::regclass
    ) THEN
        ALTER TABLE master.change_log
            ADD CONSTRAINT fk_master_change_log_task
            FOREIGN KEY (task_id) REFERENCES work.review_task(task_id);
    END IF;
END $$;

-- 6. 03 승인과 확정 참여
CREATE TABLE IF NOT EXISTS final.approval (
    approval_id       uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    row_id            varchar(20) NOT NULL,
    source_revision   bigint      NOT NULL,
    approved_by       uuid,
    career_revision   bigint      NOT NULL,
    catalog_revision  bigint,
    approved_snapshot jsonb       NOT NULL,
    snapshot_hash     varchar(64) NOT NULL,
    approved_at       timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (row_id, source_revision) REFERENCES work.career(row_id, source_revision)
);

CREATE TABLE IF NOT EXISTS final.participation (
    participation_id varchar(20) PRIMARY KEY,
    person_id        varchar(10) NOT NULL REFERENCES identity.person(person_id),
    pre_hire         boolean     NOT NULL DEFAULT false,
    project_id       varchar(10) REFERENCES master.project(project_id),
    program_id       varchar(10) REFERENCES master.program(program_id),
    client_id        varchar(10) NOT NULL REFERENCES master.client(client_id),
    domain_id        varchar(10) NOT NULL REFERENCES master.domain(domain_id),
    period_start     date,
    period_end       date,
    duration_months  int         CHECK (duration_months > 0),
    period_end_type  varchar(20) NOT NULL CHECK (period_end_type IN ('recorded', 'planned')),
    publish_revision bigint      NOT NULL,
    published_at     timestamptz,
    CHECK (pre_hire OR project_id IS NOT NULL),
    CHECK ((period_start IS NOT NULL AND period_end IS NOT NULL) OR duration_months IS NOT NULL)
);

CREATE INDEX IF NOT EXISTS idx_participation_person
    ON final.participation (person_id);

CREATE TABLE IF NOT EXISTS final.participation_segment (
    row_id                 varchar(20) PRIMARY KEY,
    approval_id            uuid        NOT NULL UNIQUE REFERENCES final.approval(approval_id),
    participation_id       varchar(20) NOT NULL REFERENCES final.participation(participation_id),
    segment_no             int         NOT NULL CHECK (segment_no >= 1),
    performed_project_name text,
    period_start           date,
    period_end             date,
    duration_months        int,
    period_end_type        varchar(20) NOT NULL CHECK (period_end_type IN ('recorded', 'planned')),
    UNIQUE (participation_id, segment_no)
);

CREATE INDEX IF NOT EXISTS idx_segment_participation
    ON final.participation_segment (participation_id);

CREATE TABLE IF NOT EXISTS final.segment_role (
    row_id  varchar(20) NOT NULL REFERENCES final.participation_segment(row_id),
    role_id varchar(10) NOT NULL REFERENCES master.role(role_id),
    PRIMARY KEY (row_id, role_id)
);

CREATE TABLE IF NOT EXISTS final.segment_tech (
    row_id  varchar(20) NOT NULL REFERENCES final.participation_segment(row_id),
    tech_id varchar(10) NOT NULL REFERENCES master.tech(tech_id),
    PRIMARY KEY (row_id, tech_id)
);

CREATE TABLE IF NOT EXISTS final.person_tech (
    person_id        varchar(10) NOT NULL REFERENCES identity.person(person_id),
    tech_id          varchar(10) NOT NULL REFERENCES master.tech(tech_id),
    proficiency      varchar(2)  NOT NULL CHECK (proficiency IN ('상', '중', '하')),
    project_count    int         NOT NULL DEFAULT 0,
    declared         boolean     NOT NULL DEFAULT false,
    publish_revision bigint      NOT NULL,
    PRIMARY KEY (person_id, tech_id)
);

CREATE OR REPLACE VIEW final.participation_role AS
SELECT DISTINCT ps.participation_id, sr.role_id
FROM final.participation_segment ps
JOIN final.segment_role sr ON sr.row_id = ps.row_id;

CREATE OR REPLACE VIEW final.participation_tech AS
SELECT DISTINCT ps.participation_id, st.tech_id
FROM final.participation_segment ps
JOIN final.segment_tech st ON st.row_id = ps.row_id;

-- 기존 work.career 행 load_phase 백필 (2022-12-31 기준)
UPDATE work.career c
   SET load_phase = CASE
       WHEN c.period_start IS NOT NULL THEN
           CASE WHEN c.period_start <= DATE '2022-12-31' THEN 'baseline' ELSE 'incremental' END
       ELSE (
           SELECT CASE WHEN mp.contract_start <= DATE '2022-12-31' THEN 'baseline' ELSE 'incremental' END
             FROM final.participation_segment ps
             JOIN final.participation fp ON fp.participation_id = ps.participation_id
             JOIN master.project mp      ON mp.project_id = fp.project_id
            WHERE ps.row_id = c.row_id
            LIMIT 1
       )
   END
 WHERE c.load_phase IS NULL;

-- 7. 04 그래프 반영 & 05 재판정
CREATE TABLE IF NOT EXISTS ops.outbox (
    event_id               uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate              varchar(20) NOT NULL CHECK (aggregate IN ('participation', 'person_tech')),
    aggregate_id           varchar(20) NOT NULL,
    person_id              varchar(10) NOT NULL REFERENCES identity.person(person_id),
    publish_revision       bigint      NOT NULL,
    event_type             varchar(10) NOT NULL CHECK (event_type IN ('UPSERT', 'DELETE')),
    payload_schema_version int         NOT NULL,
    payload                jsonb       NOT NULL,
    payload_hash           varchar(64) NOT NULL,
    status                 varchar(20) NOT NULL,
    attempt_count          int         NOT NULL DEFAULT 0,
    next_retry_at          timestamptz,
    locked_by              varchar(100),
    lease_token            uuid,
    lease_expires_at       timestamptz,
    last_error             text,
    created_at             timestamptz NOT NULL DEFAULT now(),
    sent_at                timestamptz,
    UNIQUE (aggregate, aggregate_id, publish_revision, event_type)
);

CREATE INDEX IF NOT EXISTS idx_outbox_pending
    ON ops.outbox (status, next_retry_at);

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM ops.outbox WHERE payload IS NULL OR payload_hash IS NULL) THEN
        ALTER TABLE ops.outbox
            ALTER COLUMN payload      SET NOT NULL,
            ALTER COLUMN payload_hash SET NOT NULL;
    ELSE
        RAISE EXCEPTION 'ops.outbox payload/payload_hash contains NULL values; cannot enforce NOT NULL';
    END IF;
END $$;

DO $$
DECLARE
    cnt_job    bigint;
    cnt_target bigint;
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'ops' AND table_name = 'refresh_job'
          AND column_name = 'requested_catalog_revision'
    ) THEN
        SELECT count(*) INTO cnt_job FROM ops.refresh_job;
        SELECT count(*) INTO cnt_target FROM ops.refresh_target;
        IF cnt_job > 0 OR cnt_target > 0 THEN
            RAISE EXCEPTION 'ops.refresh_job/target has existing rows (%, %); manual migration required', cnt_job, cnt_target;
        END IF;
        DROP TABLE ops.refresh_target;
        DROP TABLE ops.refresh_job;
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS ops.refresh_job (
    job_id           uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    trigger_type     varchar(30) NOT NULL
                     CHECK (trigger_type IN ('RULE_CHANGE', 'MASTER_CHANGE', 'SOURCE_CHANGE')),
    rule_id          uuid        REFERENCES dictionary.rule(rule_id),
    change_id        uuid        REFERENCES master.change_log(change_id),
    status           varchar(20) NOT NULL,
    attempt_count    int         NOT NULL DEFAULT 0,
    lease_expires_at timestamptz,
    created_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS ops.refresh_target (
    job_id                    uuid        NOT NULL REFERENCES ops.refresh_job(job_id),
    row_id                    varchar(20) NOT NULL,
    expected_source_revision  bigint      NOT NULL,
    expected_career_revision  bigint,
    expected_catalog_revision bigint,
    status                    varchar(20) NOT NULL,
    PRIMARY KEY (job_id, row_id),
    FOREIGN KEY (row_id, expected_source_revision) REFERENCES work.career(row_id, source_revision)
);
