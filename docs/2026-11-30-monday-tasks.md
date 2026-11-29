# 월요일(11/30) 작업 목록

주말에 클러스터 접근이 안 돼서(로컬 AWS 자격 증명 만료) 못 한 것과, 머지·적재 순서. 위에서부터 차례로.
비밀번호, 토큰은 화면이나 셸 기록에 남기지 않는다. kubectl 명령은 전부 `--context p2-3`을 붙인다 (현재 컨텍스트가 다른 클러스터여도 엉뚱한 곳에 안 만들게).

## 0. 준비

- [ ] AWS 자격 증명 갱신 후 `kubectl --context p2-3 -n p2-3 get pods`가 되는지
- [ ] 로컬 `docker compose up -d --wait`

## 1. 머지 전 확인 (#87)

#82(질문 기록)는 dev에 Redis 파드를 하나 더 띄우고 V5 마이그레이션이 돌아서 이것부터.

- [ ] 검색 기록 Redis Secret 만들기 (gha-p2-3이 Secret을 못 만듦. 없으면 배포가 Redis 단계에서 멈춤)
  - 비밀번호는 명령 인자(`--from-literal`)로 안 넘기고 표준 입력으로. 셸 추적도 끔
  ```bash
  (
    set +x
    set -o pipefail
    password=$(openssl rand -hex 32) || exit 1
    printf '%s' "$password" | kubectl --context p2-3 -n p2-3 \
      create secret generic jeve-search-history-redis --from-file=password=/dev/stdin
  )
  ```
- [ ] 쿼터 여유: Redis 요청 50m CPU / 64Mi, 제한 200m / 128Mi + 서버 롤링 임시 파드 1개 (합쳐서 파드 2개, 요청 350m / 832Mi, 제한 1200m / 1152Mi)
  ```bash
  kubectl --context p2-3 -n p2-3 describe resourcequota
  ```
- [ ] 배포 역할(gha-p2-3) 권한: 내 계정이 아니라 배포 역할로 확인해야 의미 있음. 먼저 `kubectl --context p2-3 -n p2-3 auth whoami`로 지금 누구로 보는지 확인. 배포 역할로 못 돌리면 첫 배포가 실패했을 때 deploy.yml 진단 로그(#82에서 추가)로 원인 확인
  ```bash
  (
    for resource in deployments.apps services; do
      for verb in create get patch; do
        kubectl --context p2-3 -n p2-3 auth can-i "$verb" "$resource" || exit 1
      done
    done
    for verb in list watch; do
      kubectl --context p2-3 -n p2-3 auth can-i "$verb" deployments.apps || exit 1
    done
    # #82 브랜치 체크아웃에서
    kubectl --context p2-3 -n p2-3 apply --dry-run=server -f k8s/search-history-redis.yaml
  )
  ```
- [ ] dev 덤프 복구본에서 V5 확인
  - 덤프는 구조 + Flyway 이력만 받음. 계정 비밀번호 해시, 실명, 원천 프로필, 검색 기록을 로컬로 안 가져오려고. V5는 칸·CHECK·인덱스 추가라 구조만으로 확인됨
  - 덤프는 클러스터 안 임시 파드(`postgres:18`, `rds-credentials` 주입, resources 필수)에서 돌리고 (레포에서 보이는 `rds-credentials` 키는 `SPRING_DATASOURCE_URL`, `PGUSER`, `PGPASSWORD`뿐. `PGHOST`, `PGDATABASE`가 Secret에 없으면 임시 파드 `env`에 직접 넣음. 값은 `SPRING_DATASOURCE_URL`에서 보고 이 문서엔 안 적음), 파일은 파드 `/tmp`가 아니라 `kubectl exec ... > 로컬 파일`로 바로 받음 (임시 파드가 지워지면 `/tmp`도 사라짐). 접속 대상이 비어 있으면 기본값으로 엉뚱한 곳에 붙으니 `PGHOST`, `PGDATABASE`를 필수로
    ```bash
    # <pod>: 띄운 임시 파드 이름. 스키마 9개 전부 (talent_v2만 뺌. 5개만 받으면 V2가 만든 스키마가 빠져 외래 키 복구가 깨짐)
    kubectl --context p2-3 -n p2-3 exec <pod> -- sh -ec 'pg_dump --no-password \
      --host="${PGHOST:?}" --dbname="${PGDATABASE:?}" --schema-only -Fc \
      -n auth -n search -n identity -n master -n dictionary -n source -n work -n final -n ops' > jeve-v5-schema.dump
    kubectl --context p2-3 -n p2-3 exec <pod> -- sh -ec 'pg_dump --no-password \
      --host="${PGHOST:?}" --dbname="${PGDATABASE:?}" --data-only -Fc -t work.flyway_schema_history' > jeve-v5-history.dump
    # 호스트 pg_restore 버전과 상관없게 compose의 PostgreSQL 18 클라이언트로 읽음
    for dump in jeve-v5-schema.dump jeve-v5-history.dump; do
      docker compose exec -T postgres pg_restore --file=/dev/null < "$dump" || exit 1
    done && echo dump ok
    ```
  - 덤프를 받은 임시 파드에서 행 수도 같이 봄 (내용은 안 보고 행 수와 크기만). 다 보면 임시 파드 지움. 남아 있으면 #82 배포가 쿼터에 걸릴 수 있음. 3절 적재 때 다시 띄움
    ```sql
    SELECT n_live_tup AS estimated_rows, pg_total_relation_size(relid) AS total_bytes
      FROM pg_stat_user_tables WHERE schemaname = 'search' AND relname = 'query_history';
    ```
    ```bash
    kubectl --context p2-3 -n p2-3 delete pod <pod> --wait=true
    ```
  - 복구: 로컬 docker PostgreSQL에 확인용 DB를 따로 만들어서 (`jeve_v5_check`) 구조 → 이력 순서로. dev 역할이 로컬에 없으니 소유자·권한은 빼고, 첫 오류에서 멈춤
    ```bash
    (
      set -e
      docker compose exec -T postgres sh -ec 'exec createdb -U "$POSTGRES_USER" jeve_v5_check'
      for dump in jeve-v5-schema.dump jeve-v5-history.dump; do
        docker compose exec -T postgres sh -ec \
          'exec pg_restore --exit-on-error --no-owner --no-privileges -U "$POSTGRES_USER" -d jeve_v5_check' < "$dump"
      done
    )
    ```
  - **기동 전에** V5가 아직 안 돌았는지 보고(0행), 위 행 수가 많으면 비슷한 양의 가짜 행을 `search.query_history`에 먼저 넣음 (구조만 복구해서 `auth.app_user`가 비어 있으니 가짜 계정부터. 행 수는 dev 추정치에 맞춤). 서버를 한 번 띄우면 V5가 적용돼서 그 뒤에 행을 넣고 다시 띄워도 V5는 안 돎. 다시 재려면 확인용 DB를 지우고 새로 복구
    ```sql
    SELECT version, success FROM work.flyway_schema_history WHERE version = '5';

    WITH test_user AS (
        INSERT INTO auth.app_user (login_id, password_hash, display_name, user_role, is_active)
        VALUES ('v5-check', 'disabled', 'V5 검증용', 'USER', false)
        RETURNING user_id
    )
    INSERT INTO search.query_history (user_id, question_text, cypher)
    SELECT test_user.user_id, '검증용 질문 ' || n, '' FROM test_user CROSS JOIN generate_series(1, 10000) AS sample(n);
    ```
  - 기동: **명령행 인자로 로컬 DB를 고정하고 셸 환경은 안 물려받게** (`env -i`). 환경변수로만 덮으면 셸에 남은 배포용 `SPRING_DATASOURCE_URL`(rds-credentials 키)이 `DB_URL`보다 먼저 쓰여서 머지 전에 실제 dev RDS에 V5가 돌 수 있고, 남은 dev `REDIS_HOST` 같은 값도 따라감. 나머지 값은 로컬 `.env`에서만 읽음 (`.env`가 로컬 값인지 먼저 확인)
    ```bash
    # #82 브랜치 체크아웃에서. DB 계정은 로컬 docker 값(.env). REDIS_PASSWORD=는 비밀번호 없는 로컬 Redis용
    check_url=jdbc:postgresql://127.0.0.1:5432/jeve_v5_check
    env -i HOME="$HOME" PATH="$PATH" JAVA_HOME="${JAVA_HOME:-}" REDIS_PASSWORD= \
      ./gradlew --no-daemon bootRun --args="--spring.profiles.active=dev \
      --spring.datasource.url=$check_url --spring.flyway.url=$check_url \
      --server.address=127.0.0.1"
    ```
  - 확인: 로그에서 V5 걸린 시간 → Hibernate validate → `curl localhost:8080/actuator/health` UP → 위 쿼리가 `success = true` 1행. 다 보면 로컬 덤프 파일 지우고 결과를 #87에 남기고 닫기
  - #87에 남길 것: 넣은 행 수, V5 걸린 시간, 기동부터 health UP까지 시간. 배포 제한(startupProbe 300초, rollout 300초)에 가까우면 dev에 오래 열린 트랜잭션·잠금이 없는지 보고 머지 (V5의 ALTER TABLE 잠금은 트랜잭션 끝까지 유지)

## 2. 머지 (하나 머지하고 배포 끝난 걸 본 뒤 다음)

main 머지가 곧 배포.

1. [ ] #86 Swagger 문서 (충돌 없음)
2. [ ] #89 고객사 필터 목록
3. [ ] #91 마스터·사전 RDS 원칙 문서. #89 머지 뒤엔 README 마스터 절이 충돌함 → #91에 main을 merge해서 고객사 필터 목록 안내와 저장 원칙 둘 다 남기고 머지 (다른 PR끼리는 충돌 없음)
4. [ ] #82 질문 기록 (1번 확인 끝난 뒤). #95(5절)보다 먼저. 배포 뒤
   - `jeve-search-history-redis` 파드 Running, 새 서버 Pod 두 개 다 `SEARCH_HISTORY_REDIS_HOST=jeve-search-history-redis`
   - 테스트 계정으로 검색 → 응답 `sessionId`를 `previousSessionId`로 이어 묻기 → 두 응답의 `historyId`가 같은지. Redis 주소·비밀번호가 틀려도 검색 결과는 나와서 이렇게 해야 드러남
   - 서버 로그에 세션 연결 저장·조회 실패 경고 없는지

## 3. 마스터·별칭 사전 RDS 적재

원칙은 README '마스터·별칭 사전 저장 원칙' (#90). RDS가 유일한 원본이고 처음 한 번만 JSON에서 넣음.

- [ ] 로컬에서 먼저: `n_data`의 마스터 JSON, 시작 사전 0.4.0을 넣는 `seed.sql` 만들기. 표는 Flyway가 이미 만든 것에 데이터만 넣음
  - 순서: `master.*`(도메인 → 고객사 → 사업 묶음 → 프로젝트 → 기술·역할) → `dictionary.rule`·`rule_version`(origin `baseline`, 마스터를 외래 키로 참조) → `dictionary.catalog`
  - `seed.sql` 첫 부분에 빈 표 검사를 넣음. `master`, `dictionary`에 한 행이라도 있으면 바로 실패해서 아무것도 안 들어감 (다시 돌리거나 복원한 RDS에 돌려도 기존 이력과 안 섞이게)
    ```sql
    -- READ COMMITTED여야 잠금을 얻은 뒤 앞선 적재의 커밋이 보임 (REPEATABLE READ면 잠금 전에 잡은 스냅샷 때문에 빈 표로 봄)
    BEGIN ISOLATION LEVEL READ COMMITTED;
    SET LOCAL lock_timeout = '5s';
    DO $$
    DECLARE
        target record;
        has_rows boolean;
    BEGIN
        -- 검사하는 동안 다른 세션이 못 넣게 잠그고 봄. 순서를 고정해서 서로 기다리다 막히지 않게
        FOR target IN
            SELECT schemaname, tablename FROM pg_tables WHERE schemaname IN ('master', 'dictionary')
             ORDER BY schemaname, tablename
        LOOP
            EXECUTE format('LOCK TABLE %I.%I IN SHARE ROW EXCLUSIVE MODE', target.schemaname, target.tablename);
            EXECUTE format('SELECT EXISTS (SELECT 1 FROM %I.%I)', target.schemaname, target.tablename) INTO has_rows;
            IF has_rows THEN
                RAISE EXCEPTION '기존 데이터가 있어 초기 적재 중단 (%.%)', target.schemaname, target.tablename;
            END IF;
        END LOOP;
    END $$;
    -- 여기부터 INSERT (마스터 → 사전 → catalog)
    -- ...
    -- COMMIT 전에 표별 건수를 원본 JSON에서 센 값과 비교. 다르면 전부 롤백 (커밋 뒤 비교하면 빠진 채로 들어가고 재실행은 빈 표 검사에 막힘)
    DO $$
    BEGIN
        IF (SELECT count(*) FROM master.client) <> 120 THEN  -- 120은 예시. seed.sql 만들 때 표마다 원본 건수를 넣음
            RAISE EXCEPTION 'master.client 건수가 원본과 다름';
        END IF;
        -- 다른 표도 같은 식으로
    END $$;
    COMMIT;
    ```
  - 로컬 DB에서 돌려 count 확인, 한 번 더 돌려서 빈 표 검사로 멈추는지도 확인
- [ ] dev가 이미 차 있으면(위 검사로 멈춤) 덮어쓰지 말고 무엇이 들어 있는지부터 확인
- [ ] dev 적재 전 백업: 임시 파드 `/tmp`에 두면 파드와 같이 사라지니 로컬로 바로 받음. 실행마다 새 폴더에 받아서 다시 해도 앞 백업이 안 지워지게, 본문까지 끝까지 읽어서 확인
  ```bash
  (
    umask 077
    backup_dir=$(mktemp -d "$HOME/.jeve-backup.XXXXXXXX") || exit 1
    backup="$backup_dir/master-dictionary-before.dump"
    kubectl --context p2-3 -n p2-3 exec <pod> -- sh -ec 'exec pg_dump --no-password \
      --host="${PGHOST:?}" --dbname="${PGDATABASE:?}" -n master -n dictionary --data-only -Fc' > "$backup" &&
      docker compose exec -T postgres pg_restore --file=/dev/null < "$backup" &&
      printf 'backup ok (%s)\n' "$backup"
  )
  ```
  - 이 파일은 적재가 문제없이 끝난 걸 확인할 때까지 보관, 끝나면 폴더째 지움
- [ ] dev 적재: 테이블 구조 변경(ALTER, CREATE, DROP) 없이 데이터만. `seed.sql`이 스스로 `BEGIN`으로 시작해서 맨 끝 `COMMIT`으로 끝나게 만들고 `-1`은 안 씀 (`-1`은 입력이 중간에 잘려도 거기까지 커밋함. 직접 쓴 `COMMIT`이 없으면 다 롤백)
  ```bash
  kubectl --context p2-3 -n p2-3 exec -i <pod> -- sh -ec 'exec psql -X --no-password \
    -h "${PGHOST:?}" -d "${PGDATABASE:?}" -U "${PGUSER:?}" -v ON_ERROR_STOP=1 -f -' < seed.sql
  ```
- [ ] 커밋 전 검사는 건수만으로는 부족함 (별칭이 엉뚱한 마스터에 붙어도 건수는 맞음). `seed.sql`의 `COMMIT` 앞 검사에 원본과 대조를 넣음: 고객사 코드·표시 이름, 별칭별 대상 코드·revision, `dictionary_version`. 다르면 `RAISE EXCEPTION`
- [ ] 적재 직전 시각을 기록 (RDS 시점 복구 기준). 커밋 뒤 검증이 실패하면
  - 아직 다른 데이터(검토 결정, final, 별칭 추가)가 이 마스터·사전을 참조하기 전이면: 한 트랜잭션에서 `dictionary` → `master` 순으로 이번에 넣은 행만 지우고(전부 이번 적재분이라 표를 비우는 것과 같음) 고친 `seed.sql`을 다시 돌림. 지우기 전에 다른 표가 참조하는지 확인
  - 이미 참조가 생겼으면 지우지 말고 멈춤. 기록한 시각으로 별도 인스턴스에 복구해서 범위를 보고 정함 (공용 RDS라 시점 복구는 운영 쪽에 요청해야 할 수 있음)
- [ ] count를 로컬 결과와 비교
- [ ] `GET /api/v1/admin/masters`에서 종류별 개수, `aliasCount`가 나오는지
- [ ] 별칭 개수 쿼리 `EXPLAIN ANALYZE`. 느리면 `rule_version` 인덱스는 따로 이슈 (#84에서 미룬 것)
- [ ] jeve-jev가 RDS를 읽게 옮기는 일정 확인. 그 전까지는 RDS에서 바꾼 별칭이 정규화 판정에 안 먹음 (jev는 이미지 안 JSON + SQLite를 읽음). 옮긴 뒤 대표 별칭 몇 개로 정규화 결과와 관리자 조회가 같은지 확인

## 4. 별칭 사전 API

- [ ] 3번 적재 뒤 시작 사전이 `rule_version`에 들어갔는지 확인하고 `GET /api/v1/admin/dictionary` 만들기 (이슈부터)
  - 규칙별 최신 revision 중 `active`만, `(type, code)`별로 표기 묶음 (코드는 종류 안에서만 고유라 코드만으로 묶으면 섞일 수 있음. `aliasCount`도 종류+코드로 묶음). `version`은 `dictionary.catalog.dictionary_version`
  - client `MOCK_DICTIONARY` 모양 `{type, code, name, category, aliases}`
- [ ] 관리자 홈 요약, 처리 내역은 jev #38 답 오면

## 5. access token 버전 확인 켜기 (#78 → #76)

- [ ] dev 서버 Pod 이미지가 전부 ver 발급 코드 이후인지 확인
- [ ] #82가 먼저 머지·배포된 뒤에 #95. 둘 다 `k8s/configmap.yaml`의 같은 자리를 고쳐서 충돌함 (merge-tree로 확인). #95에 main을 merge하면서 두 줄 다 남김. #95 쪽만 남기면 질문 기록이 전용 Redis 주소를 잃고 로그인용 Redis를 씀
  ```yaml
  ACCESS_VERSION_CHECK_ENABLED: "true"
  SEARCH_HISTORY_REDIS_HOST: "jeve-search-history-redis"
  ```
- [ ] PR #95 머지 (`ACCESS_VERSION_CHECK_ENABLED` `"false"` → `"true"`)
- [ ] 롤아웃이 끝난 뒤 새 서버 Pod 두 개 다 `ACCESS_VERSION_CHECK_ENABLED=true`를 받았는지 (롤링 중엔 예전 Pod가 섞여서 결과가 왔다 갔다 함)
- [ ] 테스트 계정으로 막 로그인한 토큰으로 `GET /api/v1/me` 200 확인 → 관리자 화면에서 비밀번호 초기화 → 같은 토큰으로 401 AUTH4003 → 새로 로그인한 토큰으로 다시 200 (만료된 토큰으로 401이 나는 걸 착각하지 않게)
- [ ] 확인되면 #76 닫기

## 6. 그 밖에

- [ ] dev Swagger(`/api/swagger-ui.html`) 교육장 IP에서 열리는지, 새 API(질문 기록, 고객사 필터, 내 정보) 보이는지
- [ ] 배포 OIDC 역할 신뢰 정책의 `sub`가 `main` 브랜치로 한정돼 있는지
- [ ] #92 질문 기록 DB 커넥션 대기 시간 (공용 풀 줄일지, 전용 풀 둘지)
- [ ] jeve-agent에 결과 다시 열기 명세 전달 (`docs/search-agent-api.md` 2절 cypher·cypher_params, 8절 `/search/replay`). 이슈 없이 문서 보고 만들기로 함
