-- talent_v2 (RDS → Neo4j 적재 테스트용 사본)를 지금 정식 스키마에서 다시 복사함. ERD가 바뀌어 배포된 뒤 돌림
-- - 지금 talent_v2를 지우고 정식 테이블과 같은 이름·칼럼·타입·NULL·기본값·CHECK·PK·UNIQUE·FK로 다시 만들고 데이터를 복사
--   (예전 구조 백업 talent_v2_bak_20261201은 건드리지 않음. 실험하며 바꾼 데이터가 있으면 먼저 따로 백업)
-- - 범위: 그래프 적재에 쓰는 테이블 + FK로 이어진 것 16개, 뷰 2개. 로그인(auth, search)·사전·outbox는 안 넣음
-- - 전부 한 트랜잭션. 중간에 하나라도 실패하거나 행 수가 다르면 아무것도 안 바뀜
-- - 정식 스키마(master, final 등)는 읽기만 함. 트리거·함수는 복사 안 함 (사본은 복사 시점 값 그대로)
-- 실행: docs/next-tasks.md 0절 임시 DB 파드에서
--   kubectl --context p2-3 -n p2-3 exec -i "$pod" -- sh -c 'psql -X -q -h "$PGHOST" -d "$PGDATABASE" -U "$PGUSER"' < scripts/talent_v2/refresh.sql
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '10s';

DROP SCHEMA IF EXISTS talent_v2 CASCADE;
CREATE SCHEMA talent_v2;

CREATE TEMP TABLE refresh_tables (ord int, src_schema text, name text) ON COMMIT DROP;
INSERT INTO refresh_tables VALUES
    (1, 'master', 'domain'), (2, 'master', 'client'), (3, 'master', 'program'), (4, 'master', 'project'),
    (5, 'master', 'tech'), (6, 'master', 'role'), (7, 'identity', 'person'),
    (8, 'source', 'document'), (9, 'source', 'row'), (10, 'work', 'career'),
    (11, 'final', 'approval'), (12, 'final', 'participation'), (13, 'final', 'participation_segment'),
    (14, 'final', 'person_tech'), (15, 'final', 'segment_role'), (16, 'final', 'segment_tech');

DO $$
DECLARE
    t record;
    fk record;
    target text;
    src_count bigint;
    dst_count bigint;
BEGIN
    -- 1. 테이블: 칼럼·타입·NULL·기본값·CHECK·PK·UNIQUE·인덱스·설명까지 (FK는 LIKE로 안 따라와서 3에서)
    FOR t IN SELECT * FROM refresh_tables ORDER BY ord LOOP
        EXECUTE format('CREATE TABLE talent_v2.%I (LIKE %I.%I INCLUDING ALL)', t.name, t.src_schema, t.name);
    END LOOP;

    -- 2. 데이터 (FK 걸기 전이라 순서 상관없음)
    FOR t IN SELECT * FROM refresh_tables ORDER BY ord LOOP
        EXECUTE format('INSERT INTO talent_v2.%I SELECT * FROM %I.%I', t.name, t.src_schema, t.name);
    END LOOP;

    -- 3. FK: 정식 테이블의 FK를 그대로 옮기고 가리키는 테이블만 talent_v2 것으로 (DEFERRABLE·ON DELETE 등 그대로)
    FOR fk IN
        SELECT r.name, c.conname, c.confrelid, pg_get_constraintdef(c.oid) AS def
          FROM refresh_tables r
          JOIN pg_constraint c ON c.conrelid = format('%I.%I', r.src_schema, r.name)::regclass AND c.contype = 'f'
         ORDER BY r.ord, c.conname
    LOOP
        SELECT format('talent_v2.%I', rt.name) INTO target
          FROM refresh_tables rt
         WHERE format('%I.%I', rt.src_schema, rt.name)::regclass = fk.confrelid;
        IF target IS NULL THEN
            RAISE EXCEPTION '% 의 FK % 가 범위 밖 테이블(%)을 가리킴', fk.name, fk.conname, fk.confrelid::regclass;
        END IF;
        EXECUTE format('ALTER TABLE talent_v2.%I ADD CONSTRAINT %I %s', fk.name, fk.conname,
                       regexp_replace(fk.def, 'REFERENCES [^(]+\(', 'REFERENCES ' || target || '('));
    END LOOP;

    -- 4. 행 수 검사
    FOR t IN SELECT * FROM refresh_tables ORDER BY ord LOOP
        EXECUTE format('SELECT count(*) FROM %I.%I', t.src_schema, t.name) INTO src_count;
        EXECUTE format('SELECT count(*) FROM talent_v2.%I', t.name) INTO dst_count;
        IF src_count <> dst_count THEN
            RAISE EXCEPTION '% 행 수가 다름: 정식 %, 사본 %', t.name, src_count, dst_count;
        END IF;
        RAISE NOTICE '% %행', rpad(t.name, 22), dst_count;
    END LOOP;
END $$;

-- 5. 뷰 (V2·V7과 같은 정의, 사본 테이블을 봄)
CREATE VIEW talent_v2.participation_role AS
SELECT DISTINCT ps.participation_id, sr.role_id
FROM talent_v2.participation_segment ps
JOIN talent_v2.segment_role sr ON sr.row_id = ps.row_id;

CREATE VIEW talent_v2.participation_tech AS
SELECT DISTINCT ps.participation_id, st.tech_id
FROM talent_v2.participation_segment ps
JOIN talent_v2.segment_tech st ON st.row_id = ps.row_id;

SELECT format('COMMENT ON SCHEMA talent_v2 IS %L', 'RDS → Neo4j 적재 테스트용 사본. 정식 스키마에서 복사 '
       || to_char(now() AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI') || ' (Flyway V'
       || (SELECT max(version::int) FROM work.flyway_schema_history WHERE success AND version ~ '^[0-9]+$') || ')') \gexec

COMMIT;

-- 되돌리기: 이 스크립트는 지우고 다시 만드는 것이라 되돌리기 대신 다시 돌림. 예전 구조는 talent_v2_bak_20261201
