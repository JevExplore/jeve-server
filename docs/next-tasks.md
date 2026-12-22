# 후속 작업 목록

2026-12-03 기준. 클러스터 접근이 필요해서 남은 일과 머지·적재 순서. 위에서부터 차례로. 끝낸 항목은 체크하고, 다 끝나면 이 문서를 지우거나 다음 작업으로 갈아 씀.

처음 보는 사람이 알아야 할 것
- 레포: `jeve-server`(이 레포, Spring), `jeve-client`(React), `jeve-jev`(정규화 서버, FastAPI), `jeve-agent`(검색 에이전트 배포용, 실제 에이전트 코드는 `jeve-graphdb/agent/`), `jeve-graphdb`(Neo4j·검색 에이전트). 이슈 번호는 따로 말 안 하면 이 레포 것
- dev 환경: EKS 클러스터(이름은 `.github/workflows/deploy.yml`의 `EKS_CLUSTER`)의 `p2-3` 네임스페이스, 공용 RDS PostgreSQL 18(팀당 DB 하나, 동시 연결 50, VPC 안에서만 접속. 접속 값은 `rds-credentials` Secret)
- dev 배포는 `.github/workflows/deploy.yml` 수동 실행 (self-hosted 러너). 자동 배포는 꺼 둠. 배포 역할 `gha-p2-3`은 Secret을 못 만듦
- 작업 규칙(이슈 → 브랜치 → PR, 커밋 형식, 하지 말 것)은 `CLAUDE.md`. DB 테이블 구조와 누가 어떤 테이블을 쓰는지는 `docs/erd.md`
- 비밀번호, 토큰은 화면이나 셸 기록, 문서, 이슈에 남기지 않는다. kubectl 명령은 전부 `--context p2-3`을 붙인다 (현재 컨텍스트가 다른 클러스터여도 엉뚱한 곳에 안 만들게). `skala-admin-sa@class-2` 컨텍스트는 쓰지 않음
- `talent_v2`는 RDS → Neo4j 적재 테스트용 사본. 손으로 고치지 않고 `scripts/talent_v2/refresh.sql`로만 다시 복사. 예전 구조 `talent_v2_bak_20261201`

지금 상태
- 머지·배포 끝남:
  - `jeve-server`: 내 정보, 마스터 조회, 고객사 필터, Swagger 정리, 마스터·사전 원칙 문서, 이 문서. 12/01에 #82 질문 기록(V5), #107 별칭 사전 조회(V6), #111 dev 칼럼 타입을 ERD에 맞춤(V7), #95 access token 버전 확인 켜기, #115 기간 개월 수 채우기(V8), #116 검토 카드 보낸 사람 이름(#108), #118 검색 되묻기 제거(#117), #120 Swagger 보강(#119), #92 질문 기록 전용 풀 분리(6+2=8), #109 검토 목록 전체 건수(`totalCount`), #123 그래프 명세·`programCode` ERD 통일, #125 관리자 홈 요약·처리 내역 중계 API, #127 별칭 사전 편집 API(추가·끄기)
  - `jeve-jev`: #46(#47·#48 RDS 전환·`main` 배포 통일), #49(#50 `X-Total-Count`), #51(#52 갈래별 대시보드·`alias_deactivate`·전체 revision 이력·`dict:catalog` 선잠금 교착 방지), 12/02에 #56 초기 200명 적재 후 `JEVE_SYNC_FINAL_RDS` 켬, #59 `final.person_tech` 재계산·`ops.outbox` 발행, #61 `ops.refresh_job`(`RULE_CHANGE`) 재판정 워커, #63 S3 `n_raw` 자동 감지·수동 스캔 API, #65 S3 스캔 켬·`JEVE_AS_OF=20261201` 기준일 고정 (전부 PR 번호)
  - `jeve-client`: #91(#105 관리자 홈·처리 내역 실서버 연동), #106(#107 내 정보·별칭 사전 조회/편집·질문 기록 실서버 연동), #116(#117 미사용 대시보드·변경 이력 목업 제거)
- dev RDS: Flyway V8까지 성공. 구조(칸·타입·NULL·기본값·PK·UNIQUE·FK)가 `docs/erd.md`(빈 DB V1~V8)와 같음. 기간 개월 수 빈 줄 0. 기존 별칭 781건 `dictionary.rule_version.alias_text` 백필 완료(12/02, `781/781` 매칭, `NULL` 0건)
- dev 파드: server 2, client 2, 검색 기록 Redis(`jeve-search-history-redis`), 로그인 Redis, Neo4j(`jev-neo4j`, 테스트용 `jev-neo4j-test`). server 두 개 다 `ACCESS_VERSION_CHECK_ENABLED=true`, `SEARCH_HISTORY_REDIS_HOST=jeve-search-history-redis`, `SEARCH_AGENT_BASE_URL=http://jeve-search-agent:8000`(#135). `jeve-jev`는 `main`(#65 포함) 배포(`JEVE_SYNC_FINAL_RDS="true"`, S3 주기 스캔·재판정 워커 동작). 검색 에이전트 파드는 아직 없음(`jeve-graphdb#55` 진행 중, graphdb에서 `jeve-search-agent` 이름으로 배포. `jeve-agent` 레포 deploy와 이름이 겹치지 않게)
- 적재 테스트 사본 `talent_v2`: 12/01 V8 기준으로 정식 스키마에서 복사 (`scripts/talent_v2/refresh.sql`, 테이블 16개 + 뷰 2개). 예전 구조는 `talent_v2_bak_20261201`
- 남은 것: 서버 기간 계산 기준일을 `jeve-jev` `JEVE_AS_OF`와 맞추기(#139), 검색 에이전트 배포(`jeve-graphdb#55`, `#72`는 12/01 머지 완료) 및 그래프·재열기 API 구현(`jeve-graphdb#77`, 백엔드 연동 조건 코멘트 공유 완료) → `jeve-client#91` 마지막 검색·그래프 연동, Neo4j 적재(`jeve-graphdb#31`), 3절 마스터·사전 원본 `n_data` 대조 및 6절 확인 항목

## 0. 준비

- [ ] 클러스터 접속은 **토큰 kubeconfig** (2026-12-01부터. AWS 키·`aws eks get-token`은 안 씀). 서버 담당자에게 kubeconfig 파일을 받아 `~/.kube/p2-3.yaml`에 둠. 파일 안에 ServiceAccount 토큰이 들어 있어서 레포·채팅·이슈에 올리지 않고 권한은 본인만 (`chmod 600`)
  - 예전 `~/.kube/config`의 `p2-3` 컨텍스트는 AWS 키(`aws eks get-token`) 방식이고 **예전 클러스터(`skala-2026`)를 가리켜서** 키가 있어도 지금 클러스터(`skala-pg`)에 안 붙음. 그래서 아래처럼 기본 파일의 `p2-3`을 토큰 파일 것으로 바꿈
  ```bash
  # 한 번만. 기본 파일을 백업하고, 토큰 파일을 앞에 둬서 같은 이름(p2-3)은 토큰 파일 것이 남게 합침 (토큰은 화면에 안 나옴)
  (
    # 이 터미널에 export KUBECONFIG=~/.kube/p2-3.yaml이 남아 있으면 아래 delete/use-context가 토큰 파일을 고쳐서 먼저 비움
    unset KUBECONFIG
    set -e; cd ~/.kube
    chmod 600 p2-3.yaml
    [ -f config ] && cp -p config "config.bak-$(date +%Y%m%d)"
    KUBECONFIG="$HOME/.kube/p2-3.yaml:$HOME/.kube/config" kubectl config view --flatten > config.new
    chmod 600 config.new && mv config.new config
    # 예전 AWS 방식 계정·클러스터 항목 정리 (이름이 arn:aws:eks: 로 시작하는 것만)
    for u in $(kubectl config view -o jsonpath='{range .users[*]}{.name}{"\n"}{end}' | grep '^arn:aws:eks:' || true); do kubectl config delete-user "$u"; done
    for c in $(kubectl config view -o jsonpath='{range .clusters[*]}{.name}{"\n"}{end}' | grep '^arn:aws:eks:' || true); do kubectl config delete-cluster "$c"; done
    kubectl config use-context p2-3
  )
  kubectl config get-contexts                     # p2-3 의 CLUSTER가 skala-pg 인지
  kubectl --context p2-3 -n p2-3 auth whoami     # system:serviceaccount:p2-3:team-kubectl 이면 맞음
  kubectl --context p2-3 -n p2-3 get pods
  ```
  - 합치기 싫으면 터미널마다 `export KUBECONFIG=~/.kube/p2-3.yaml`로 써도 됨 (새 터미널에서는 다시 해야 함). 되돌리기는 `cp ~/.kube/config.bak-<날짜> ~/.kube/config`
  - 기본 파일의 다른 컨텍스트(`skala-admin-sa@class-2` 등)는 그대로 남고, 이 프로젝트에서는 쓰지 않음
  - 이 계정으로 되는 것 (2026-12-01 확인): 파드 만들기·`exec`·지우기(임시 DB 파드), Secret 만들기, Deployment 수정, ConfigMap·Secret 키 이름 보기. 배포는 여전히 GitHub Actions(`deploy.yml`, OIDC 역할)로 하고 손으로 `kubectl apply`하지 않음
  - 토큰이 만료·폐기되면 `Unauthorized`가 남. 그때는 담당자에게 새 파일을 받아 위를 다시 함
- [ ] 로컬 준비 (이 레포 루트에서). 새로 받은 환경이면 `.env`가 없고, 표는 서버가 뜰 때 Flyway가 만들어서 한 번 띄워야 함
  ```bash
  cp -n .env.example .env          # 이미 있으면 안 덮음. 값은 로컬 docker용 그대로
  docker compose up -d --wait
  export JAVA_HOME=$(/usr/libexec/java_home -v 21)   # macOS
  # 셸에 남은 SPRING_DATASOURCE_URL 같은 배포 값이 먼저 쓰이면 local 시드(테스트 계정 admin/user)가 dev RDS에 들어갈 수 있어서
  # 셸 환경을 비우고(env -i) DB 주소를 명령행으로 로컬에 고정
  (
    set -e
    local_db=$(docker compose exec -T postgres printenv POSTGRES_DB)
    local_url="jdbc:postgresql://127.0.0.1:5432/${local_db:?}"
    env -i HOME="$HOME" PATH="$PATH" JAVA_HOME="${JAVA_HOME:-}" \
      ./gradlew --no-daemon bootRun --args="--spring.profiles.active=local \
      --spring.datasource.url=$local_url --spring.flyway.url=$local_url"
  )
  # 다른 터미널에서 curl localhost:8080/actuator/health 가 UP이면 Ctrl+C로 끄고 1절로 (3절 로컬 적재가 이 DB의 표에 들어감)
  ```

### 임시 DB 파드 (1절·3절에서 `"$pod"`로 씀)

RDS가 VPC 안에서만 열려서 덤프·적재는 클러스터 안 임시 파드에서 함. 네임스페이스 쿼터 때문에 resources가 꼭 있어야 뜸. 다 쓰면 바로 지움 (남아 있으면 배포가 쿼터에 걸릴 수 있음)

이름은 작업마다 새로 만들어서 같은 셸에서 덤프·적재·지우기에 같은 `"$pod"`를 씀 (고정 이름이면 팀원이 먼저 만든 파드에 붙거나 그걸 지울 수 있음). 셸을 새로 열었으면 위 출력의 `pod=...`로 다시 넣음

```bash
pod_overrides='{
  "spec": {"containers": [{
    "name": "pg", "image": "postgres:18", "command": ["sleep", "3600"],
    "envFrom": [{"secretRef": {"name": "rds-credentials"}}],
    "env": [{"name": "PGSSLMODE", "value": "require"}],
    "resources": {"requests": {"cpu": "50m", "memory": "64Mi"}, "limits": {"cpu": "200m", "memory": "256Mi"}}
  }]}}'
# 검사까지 통과한 이름만 pod에 넣음. 만들기에 실패하면 pod는 비어 있어서 지우기가 남의 파드를 안 건드리고,
# 만든 뒤 Ready·DB 접속이 실패하면 방금 만든 파드만 지움. Ready는 DB 접속까지 보장 안 해서 SELECT 1로 확인
unset pod
candidate="pg-tmp-$(openssl rand -hex 4)" &&
kubectl --context p2-3 -n p2-3 run "$candidate" --image=postgres:18 --restart=Never --overrides="$pod_overrides" &&
{
  if kubectl --context p2-3 -n p2-3 wait --for=condition=Ready "pod/$candidate" --timeout=120s &&
     kubectl --context p2-3 -n p2-3 exec "$candidate" -- sh -ec \
       'psql -X -w -h "${PGHOST:?}" -d "${PGDATABASE:?}" -U "${PGUSER:?}" -c "SELECT 1"'
  then
    pod=$candidate && echo "pod=$pod"
  else
    kubectl --context p2-3 -n p2-3 delete pod "$candidate" --wait=true
    false
  fi
}
```

- `PGHOST`, `PGDATABASE`가 없다고 멈추면(레포에서 보이는 `rds-credentials` 키는 `SPRING_DATASOURCE_URL`, `PGUSER`, `PGPASSWORD`뿐) 파드를 지우고 `pod_overrides`의 `env`에 두 값을 넣어 다시 띄움. 값은 `SPRING_DATASOURCE_URL`(`jdbc:postgresql://<호스트>:5432/<DB>`)에서 보고 이 문서엔 안 적음
- 지우기는 그 절 작업이 다 끝난 뒤 따로:
  ```bash
  kubectl --context p2-3 -n p2-3 delete pod "${pod:?}" --wait=true
  ```

### 확인용 계정

- dev 관리자: 서버 담당자가 `jeve-server-bootstrap-admin` Secret으로 만든 ADMIN 계정 (`api-guide.md` 'dev 초기 관리자'). 아이디·비밀번호는 담당자에게 직접 받음. 문서·이슈에 안 적음
- 테스트 USER: 관리자로 로그인해서 `POST /api/v1/admin/users` `{loginId, password(12자 이상), displayName, role: "USER"}`로 만듦 (Swagger에서 해도 됨). 확인 끝나면 `PATCH /api/v1/admin/users/{userId}/active` `{active: false}`로 막아 둠

## 1. 머지 전 확인 (#87, 12/01 끝남)

#82(질문 기록)는 dev에 Redis 파드를 하나 더 띄우고 V5 마이그레이션이 돌아서 이것부터.

- [x] 검색 기록 Redis Secret 만들기 (gha-p2-3이 Secret을 못 만듦. 없으면 배포가 Redis 단계에서 멈춤). 이미 있고 `password` 값이 비어 있지 않으면 건너뜀. 값은 화면에 안 내고 종료 코드로만 봄
  ```bash
  ( set -o pipefail
    kubectl --context p2-3 -n p2-3 get secret jeve-search-history-redis -o jsonpath='{.data.password}' | grep -q . ) \
    && echo "있음, 건너뜀" || echo "없거나 비어 있음 → 아래로 만들기 (있는데 비어 있으면 지우고 다시)"
  ```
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
- [x] 쿼터 여유: Redis 요청 50m CPU / 64Mi, 제한 200m / 128Mi + 서버 롤링 임시 파드 1개 (합쳐서 파드 2개, 요청 350m / 832Mi, 제한 1200m / 1152Mi)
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
- [x] dev 덤프 복구본에서 V5 확인 (#107의 V6도 같은 복구본으로: #107 브랜치 체크아웃에서 같은 기동을 한 번 더 하면 V6만 돎. 기본값 없는 NULL 칸 추가라 테이블을 다시 쓰지 않아서 바로 끝나야 정상)
  - 덤프는 구조 + Flyway 이력만 받음. 계정 비밀번호 해시, 실명, 원천 프로필, 검색 기록을 로컬로 안 가져오려고. V5는 칸·CHECK·인덱스 추가라 구조만으로 확인됨
  - 덤프는 클러스터 안 임시 파드(`postgres:18`, `rds-credentials` 주입, resources 필수)에서 돌리고 (레포에서 보이는 `rds-credentials` 키는 `SPRING_DATASOURCE_URL`, `PGUSER`, `PGPASSWORD`뿐. `PGHOST`, `PGDATABASE`가 Secret에 없으면 임시 파드 `env`에 직접 넣음. 값은 `SPRING_DATASOURCE_URL`에서 보고 이 문서엔 안 적음), 파일은 파드 `/tmp`가 아니라 `kubectl exec ... > 로컬 파일`로 바로 받음 (임시 파드가 지워지면 `/tmp`도 사라짐). 접속 대상이 비어 있으면 기본값으로 엉뚱한 곳에 붙으니 `PGHOST`, `PGDATABASE`를 필수로
    ```bash
    # "$pod": 0절 임시 DB 파드. 스키마 9개 전부 (talent_v2만 뺌. 5개만 받으면 V2가 만든 스키마가 빠져 외래 키 복구가 깨짐)
    kubectl --context p2-3 -n p2-3 exec "$pod" -- sh -ec 'pg_dump --no-password \
      --host="${PGHOST:?}" --dbname="${PGDATABASE:?}" --schema-only -Fc \
      -n auth -n search -n identity -n master -n dictionary -n source -n work -n final -n ops' > jeve-v5-schema.dump
    kubectl --context p2-3 -n p2-3 exec "$pod" -- sh -ec 'pg_dump --no-password \
      --host="${PGHOST:?}" --dbname="${PGDATABASE:?}" --data-only -Fc -t work.flyway_schema_history' > jeve-v5-history.dump
    # 호스트 pg_restore 버전과 상관없게 compose의 PostgreSQL 18 클라이언트로 읽음. 괄호 안이라 실패해도 터미널은 안 꺼짐
    (
      for dump in jeve-v5-schema.dump jeve-v5-history.dump; do
        docker compose exec -T postgres pg_restore --file=/dev/null < "$dump" || exit 1
      done && echo dump ok
    )
    ```
  - 덤프를 받은 임시 파드에서 행 수도 같이 봄 (내용은 안 보고 행 수와 크기만). 다 보면 임시 파드 지움. 남아 있으면 #82 배포가 쿼터에 걸릴 수 있음. 3절 적재 때 다시 띄움
    ```bash
    kubectl --context p2-3 -n p2-3 exec "$pod" -- sh -ec 'psql -X -w -h "${PGHOST:?}" -d "${PGDATABASE:?}" -U "${PGUSER:?}" -c "
      SELECT n_live_tup AS estimated_rows, pg_total_relation_size(relid) AS total_bytes
        FROM pg_stat_user_tables WHERE schemaname = '\''search'\'' AND relname = '\''query_history'\''"'
    ```
    ```bash
    kubectl --context p2-3 -n p2-3 delete pod "${pod:?}" --wait=true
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
    ```bash
    # 로컬 확인용 DB에 붙는 psql (아래 SQL은 여기서 실행)
    docker compose exec postgres sh -ec 'exec psql -X -U "$POSTGRES_USER" -d jeve_v5_check'
    ```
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
    # dev 프로필은 .env를 안 읽고, spring.flyway.url을 주면 Flyway가 계정도 따로 받아서 둘 다 .env 값으로 넘김 (값은 화면에 안 나옴)
    JAVA_HOME="${JAVA_HOME:-}" bash -c '
      set -a; . ./.env; set +a
      exec env -i HOME="$HOME" PATH="$PATH" JAVA_HOME="$JAVA_HOME" REDIS_PASSWORD= \
        DB_USERNAME="$DB_USERNAME" DB_PASSWORD="$DB_PASSWORD" SPRING_FLYWAY_USER="$DB_USERNAME" SPRING_FLYWAY_PASSWORD="$DB_PASSWORD" \
        REDIS_HOST="${REDIS_HOST:-localhost}" REDIS_PORT="${REDIS_PORT:-6379}" \
        ./gradlew --no-daemon bootRun --args="--spring.profiles.active=dev \
        --spring.datasource.url=$1 --spring.flyway.url=$1 --server.address=127.0.0.1"' sh "$check_url"
    ```
  - 확인: 로그에서 V5 걸린 시간 → Hibernate validate → `curl localhost:8080/actuator/health` UP → 위 psql에서 `flyway_schema_history` 쿼리가 `success = true` 1행. 확인 끝나면 서버는 Ctrl+C로 끔. 다 보면 로컬 덤프 파일 지우고 결과를 #87에 남기고 닫기
  - #87에 남길 것: 넣은 행 수, V5 걸린 시간, 기동부터 health UP까지 시간. 배포 제한(startupProbe 300초, rollout 300초)에 가까우면 dev에 오래 열린 트랜잭션·잠금이 없는지 보고 머지 (V5의 ALTER TABLE 잠금은 트랜잭션 끝까지 유지)

## 2. 머지 (하나 머지하고 배포 끝난 걸 본 뒤 다음, 12/01 #82 → #107 → #111 → #95 끝남)

지금은 자동 배포를 꺼 둬서 머지만으로는 배포가 안 됨. 머지한 뒤 Actions에서 `deploy`를 `main`으로 수동 실행함. #86, #89, #91, #94는 11/29에 머지·배포 끝남
- 배포 확인은 머지한 뒤에 누른 수동 실행으로 봄 (누른 직후엔 목록에 이전 실행이 먼저 보일 수 있음). 배포 job은 시작할 때 main 최신을 받아서, 실행 요약의 `배포 커밋`이 그 머지를 포함하는지까지 봐야 함
  - `배포 커밋`은 Actions 실행 요약 화면에만 나와서(`gh run view` 기본 출력엔 없음) 웹에서 읽음. 실행이 아직 목록에 없거나 실패하면 거기서 멈춤
  ```bash
  (
    set -e
    pr=82   # 확인할 PR 번호
    merge_sha=$(gh pr view "$pr" --json mergeCommit -q '.mergeCommit.oid // empty')
    : "${merge_sha:?머지 커밋 확인}"
    run_id=$(gh run list -w deploy -b main -e workflow_dispatch -L 1 \
      --json databaseId -q '.[0].databaseId // empty')
    gh run watch "${run_id:?실행이 목록에 나타난 뒤 다시}" --exit-status
    gh run view "$run_id" --web
    read -r -p '실행 요약의 배포 커밋 SHA: ' deployed_sha
    git fetch -q origin main
    git merge-base --is-ancestor "$merge_sha" "${deployed_sha:?}" && echo deployed
  )
  ```
  - 그 실행이 cancelled면: 같은 배포 그룹에서 뒤에 들어온 실행이 대기 중인 실행을 밀어낸 것. 그 뒤 성공한 실행(`gh run list -w deploy -b main -s success`)의 요약에서 배포 커밋을 읽어서 같은 `merge-base` 검사를 함

- [x] #82 질문 기록 (1절 확인 끝난 뒤). #95(5절)보다 먼저. 머지 방식은 Merge commit. 배포 뒤
   - `jeve-search-history-redis` 파드 Running, 새 서버 Pod 두 개 다 `SEARCH_HISTORY_REDIS_HOST=jeve-search-history-redis`
   - 테스트 계정으로 검색 → 응답 `sessionId`를 `previousSessionId`로 이어 묻기 → 두 응답의 `historyId`가 같은지. Redis 주소·비밀번호가 틀려도 검색 결과는 나와서 이렇게 해야 드러남
   - 서버 로그에 세션 연결 저장·조회 실패 경고 없는지
- [x] #107 별칭 사전 조회 + V6 (`dictionary.rule_version.alias_text`). **꼭 #82 다음.** V6 번호가 V5 뒤라서, #107이 먼저 들어가면 dev에 V6가 먼저 돌고 나중에 온 V5가 Flyway 검증에 걸려 서버가 안 뜸. #107 브랜치에 #82를 merge해 둬서, #82가 머지되기 전엔 #107 diff에 #82 변경도 같이 보임. 배포 뒤 `flyway_schema_history`에 6이 `success = true`, `GET /api/v1/admin/dictionary`가 200 (배포 당시 dev는 사전 781개의 `alias_text`가 비어 있어 소문자 키로 보였으나, 12/02 781건 백필 완료로 현재는 원래 표기로 보임)
- [x] #111 dev 칼럼 타입을 ERD에 맞춤 (V7). **#107 다음.** 배포 뒤 `flyway_schema_history` 7 success, 서버 Pod 두 개 Running, dev 구조를 다시 덤프해서 빈 DB V1~V7 결과와 `scripts/erd/compare.sql`로 비교 (같아야 함)

## 3. 마스터·별칭 사전 RDS 적재

> **dev는 이미 차 있음 (12/01 확인, 통계 행 수).** Flyway 전에 넣은 데이터: `master` 고객사 60·도메인 10·사업 묶음 51·프로젝트 1,064·기술 150·역할 20, `dictionary.rule`·`rule_version` 781·`catalog` 1, `identity.person` 200, `source.document` 200·`row` 4,300, `work.career` 4,300, `final.participation` 3,782·`participation_segment` 4,300·`person_tech` 3,277·`segment_role` 4,762·`segment_tech` 10,315. 그래서 아래 `seed.sql`은 dev에 그대로 돌리면 첫 빈 표 검사에서 멈춤 (그게 맞음). **`alias_text`(V6) 781건 백필은 12/02 완료**(S3 `n_data/dictionary/{client,tech,role}.json` 기준 `781/781` 매칭, `NULL` 0건). dev에 남은 일은 "들어 있는 마스터·사전이 원본 `n_data`와 같은지 대조"

원칙은 `api-guide.md` '마스터·별칭 사전 저장 원칙' (#90). RDS가 유일한 원본이고 처음 한 번만 JSON에서 넣음.

- [ ] 로컬에서 먼저: 마스터 JSON, 시작 사전을 넣는 `seed.sql` 만들기. 표는 Flyway가 이미 만든 것에 데이터만 넣음
  - 원본 위치: 팀 공용 `n_data` 폴더 (git에 없음. jeve-jev README의 `JEVE_DATA_DIR`). dev jev 파드는 S3 `n_data/n_master`, `n_data/dictionary`에서 받아 씀 (jeve-jev `Feat/3-fastApiServer` `k8s/deployment.yaml` init 컨테이너). 로컬 확인과 dev 적재에 같은 파일을 쓰고, 파일별 `shasum -a 256` 값을 적재 기록(이슈 댓글)에 남김
  - **[확인 필요] 사전 버전:** jeve-jev README에 `dictionary/`가 "팀 사전 0.3.1"이라는 줄과 "시작 사전 0.4.0"이라는 줄이 같이 있음. 어느 쪽을 넣을지 jev 담당자 확인
  - **[확인 필요] JSON → 테이블 대응 초안.** jev 코드(`jev_loop/data.py`, `normalizer/master.py`)와 ERD(V2)를 보고 짐작한 것이라 칸 이름을 실제 파일과 맞춰 봐야 함
    | 원본 | 테이블 | 대응 (초안) |
    |---|---|---|
    | `n_master/domain.json` | `master.domain` | `id` → `domain_id`, `name` |
    | `n_master/client.json` | `master.client` | `id` → `client_id`, `name`, `display_name`, `abbr`, `dart_code`, 도메인 → `domain_id` |
    | `n_master/program.json` | `master.program` | `id` → `program_id`, `name`, 고객사 → `client_id`, `type` |
    | `n_master/project.json` | `master.project` | `id` → `project_id`, `name`, `client_id`, `domain_id`, `program_id`, 계약 기간 → `contract_start`, `contract_end`. V2 기준 `domain_id`, `contract_start`, `contract_end`는 필수, `program_id`는 비워도 됨 (dev는 V3로 맞춘 뒤라 `\d master.project`로 실제 NULL 허용 확인). 필수값 빠진 행은 적재 전에 확인 |
    | `n_master/tech.json` | `master.tech` | `id` → `tech_id`, `name`, `category` |
    | `n_master/role.json` | `master.role` | `id` → `role_id`, `name`, `role_group`, `full_name`, `ko_name` |
    | `dictionary/{client,tech,role}.json` 항목 | `dictionary.rule` + `rule_version` | 항목(`id`)의 `aliases` 표기 하나마다 규칙 하나. `rule_version`: `revision` 1, `entity_type` = 파일 종류, `alias_key` = 표기(jev `lookup_key`와 같은 정규화를 쓸지 확인), `alias_text` = 파일에 적힌 원래 표기 그대로(V6, 관리자 화면 표시용), 종류에 맞는 `client_id`/`tech_id`/`role_id` 하나만, `origin` `baseline`, `status` `active` |
    | `dictionary/*.json`의 `context_required` | ? | 문맥이 있어야 정하는 표기. jev는 확정에 안 씀. 정해질 때까지는 `status`를 `active`로 넣지 않음 (`aliasCount`와 별칭 사전 API가 `status = 'active'`만 세서, active로 넣으면 확정 별칭처럼 보임). `inactive`로 두고 `conditions`에 표시할지 jev 담당자와 정함 |
    | 사전 버전, 기준값 | `dictionary.catalog` | 행 하나. `catalog_id`(기본값 없는 기본 키, 1로), `revision` 1, `dictionary_version`(seed.sql을 만들 때 확인한 원본 버전을 SQL에 직접 고정: `INSERT INTO dictionary.catalog (catalog_id, revision, dictionary_version) VALUES (1, 1, '<확인한 버전>');`. 실행 때 넘기는 `-v dictionary_version=...`은 대조에만 씀. 둘 다 같은 인자로 쓰면 잘못 입력해도 그대로 저장되고 검사도 통과함), 확신도 기준값(기본값 0.85, 0.95를 그대로 쓸지 확인) |
  - 마스터 파일 이름이 위와 다르거나(`n_master`에 어떤 파일이 있는지) 칸이 없으면 이 표부터 고치고 진행
  - 순서: `master.*`(도메인 → 고객사 → 사업 묶음 → 프로젝트 → 기술·역할) → `dictionary.rule`·`rule_version`(마스터를 외래 키로 참조) → `dictionary.catalog`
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
  - 로컬 DB에서 돌려 count 확인, 한 번 더 돌려서 빈 표 검사로 멈추는지도 확인. 로컬도 dev와 같이 버전 변수를 넘김
    ```bash
    docker compose exec -T postgres sh -ec 'exec psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
      -v ON_ERROR_STOP=1 -v dictionary_version="$1" -f -' sh "${dictionary_version:?}" < seed.sql
    ```
- [ ] dev 쪽 작업은 0절 임시 DB 파드를 새로 띄워서 (1절 끝에 지웠으니). 아래 백업·적재 모두 그 `"$pod"`로 하고, 다 끝나면 지움
- [ ] dev가 이미 차 있으면(위 검사로 멈춤) 덮어쓰지 말고 무엇이 들어 있는지부터 확인
- [ ] dev 적재 전 백업: 임시 파드 `/tmp`에 두면 파드와 같이 사라지니 로컬로 바로 받음. 실행마다 새 폴더에 받아서 다시 해도 앞 백업이 안 지워지게, 본문까지 끝까지 읽어서 확인
  ```bash
  (
    umask 077
    backup_dir=$(mktemp -d "$HOME/.jeve-backup.XXXXXXXX") || exit 1
    backup="$backup_dir/master-dictionary-before.dump"
    kubectl --context p2-3 -n p2-3 exec "$pod" -- sh -ec 'exec pg_dump --no-password \
      --host="${PGHOST:?}" --dbname="${PGDATABASE:?}" -n master -n dictionary --data-only -Fc' > "$backup" &&
      docker compose exec -T postgres pg_restore --file=/dev/null < "$backup" &&
      printf 'backup ok (%s)\n' "$backup"
  )
  ```
  - 이 파일은 적재가 문제없이 끝난 걸 확인할 때까지 보관, 끝나면 폴더째 지움
- [ ] dev 적재: 테이블 구조 변경(ALTER, CREATE, DROP) 없이 데이터만. `seed.sql`이 스스로 `BEGIN`으로 시작해서 맨 끝 `COMMIT`으로 끝나게 만들고 `-1`은 안 씀 (`-1`은 입력이 중간에 잘려도 거기까지 커밋함. 직접 쓴 `COMMIT`이 없으면 다 롤백)
  ```bash
  kubectl --context p2-3 -n p2-3 exec -i "$pod" -- sh -ec 'exec psql -X --no-password \
    -h "${PGHOST:?}" -d "${PGDATABASE:?}" -U "${PGUSER:?}" -v ON_ERROR_STOP=1 -v dictionary_version="$1" -f -' sh "${dictionary_version:?확인한 사전 버전}" < seed.sql
  ```
- [ ] 커밋 전 검사는 건수만으로는 부족함 (별칭이 엉뚱한 마스터에 붙어도 건수는 맞음). `seed.sql`의 `COMMIT` 앞 검사에 원본과 대조를 넣음: 고객사 코드·표시 이름, 별칭별 대상 코드·revision, `dictionary_version`. 다르면 `RAISE EXCEPTION`
  - psql 변수(`:'dictionary_version'`)는 `DO $$ ... $$` 안에서는 안 바뀜. 버전 대조는 DO 밖에서 `\gset`으로 받아 `\if`로 가르고, 다르면 오류를 냄 (`\quit`은 종료 코드가 0이라 실패를 못 알아챔. 오류면 ON_ERROR_STOP으로 종료 코드 3, COMMIT 전이라 롤백. 로컬 docker로 확인함)
    ```sql
    SELECT dictionary_version = :'dictionary_version' AS version_ok FROM dictionary.catalog WHERE catalog_id = 1 \gset
    \if :version_ok
    \else
    DO $$ BEGIN RAISE EXCEPTION '사전 버전이 원본과 다름'; END $$;
    \endif
    ```
- [ ] 적재 직전 시각을 기록 (RDS 시점 복구 기준). 커밋 뒤 검증이 실패하면
  - 아직 다른 데이터(검토 결정, final, 별칭 추가)가 이 마스터·사전을 참조하기 전이면: 한 트랜잭션에서 `dictionary` → `master` 순으로 이번에 넣은 행만 지우고(전부 이번 적재분이라 표를 비우는 것과 같음) 고친 `seed.sql`을 다시 돌림. 지우기 전에 다른 표가 참조하는지 확인
  - 이미 참조가 생겼으면 지우지 말고 멈춤. 기록한 시각으로 별도 인스턴스에 복구해서 범위를 보고 정함 (공용 RDS라 시점 복구는 운영 쪽에 요청해야 할 수 있음)
- [ ] count를 로컬 결과와 비교
- [ ] `GET /api/v1/admin/masters`에서 종류별 개수, `aliasCount`가 나오는지
- [ ] 별칭 개수 쿼리 `EXPLAIN ANALYZE`. 느리면 `rule_version` 인덱스는 따로 이슈 (#84에서 미룬 것)
- [x] `jeve-jev`가 RDS(`master.*`, `dictionary.rule_version`)를 직접 읽도록 전환·배포 완료 (`jeve-jev#46` / PR `#47`·`#48`, 12/01). 초기 200명 재접수 → `JEVE_SYNC_FINAL_RDS="true"` 전환(`jeve-jev` PR #56), `ops.refresh_job` 재판정 워커(PR #61)까지 12/02 완료

## 4. 별칭 사전 API

- [x] `GET /api/v1/admin/dictionary` 조회 (#106·#107). dev `rule_version` 781건 + `alias_text` 백필 완료(12/02), `jeve-client#107`에서 실서버 조회·편집 연동 및 미사용 목업(`src/mocks/dictionary.ts`, `dictionary-pending.ts`) 제거 완료
  - 참고할 기존 코드: 마스터 조회 `domain/master` (`MasterQueryRepository`의 별칭 수 쿼리가 같은 "규칙별 최신 revision" 방식)
  - 쿼리: `type`(client | tech | role, 없으면 전체), `query`(표기·코드·이름 포함), `page`, `size` — 마스터 조회와 같은 규칙
  - 응답: 다른 API처럼 `ApiResponse`로 감싸고 `result`에 `{version, entries: [{type, code, name, category, aliases: [..]}], total, counts, page, size}`. `version`은 `dictionary.catalog.dictionary_version`, `name`·`category`는 마스터에서
  - 묶는 기준: 규칙별 최신 revision 중 `status = 'active'`만, `(type, code)`별로 표기 묶음 (코드는 종류 안에서만 고유라 코드만으로 묶으면 섞일 수 있음)
  - 검토 대기 별칭은 이 표에 없을 수 있어서 범위 밖
- [x] 사전 편집 API (#127 — `POST /api/v1/admin/dictionary/aliases`, `PATCH /api/v1/admin/dictionary/aliases/deactivate`. 지우지 않고 새 revision 적재, `alias_text`·`alias_key` 저장, `dictionary.catalog.revision + 1`, `ops.refresh_job` `RULE_CHANGE` 생성. 신규 행은 즉시 최신 규칙 반영, 기존 판정 행 재판정은 `jeve-jev`가 `refresh_job`을 처리하기 시작한 뒤 적용)
- [x] 마스터 추가 API (#150 — `POST /api/v1/admin/masters`. client·project·tech·role, 코드는 서버가 매김, 이름·활성 별칭이 겹치면 409 `MASTER4091`, `master.change_log` applied/create). 남은 것: 정규화 서버 워커 재로드(jeve-jev#76), 처리 내역에 `master` 출처 추가(정규화 서버), 프론트(jeve-client#184)
- [x] 관리자 홈 요약, 처리 내역 중계 API (#125 — `GET /api/v1/admin/dashboard/summary`, `GET /api/v1/admin/changes`, `jeve-jev` #38·#52 연동) 및 프론트 실서버 연동 (`jeve-client` #105·#107·#117)

## 5. access token 버전 확인 켜기 (#78 → #76)

- [x] dev 서버 Pod 이미지가 전부 ver 발급 코드(#77, 머지 커밋 `539d0e0`) 이후인지 확인. 이미지 태그가 `server-<커밋>-<실행번호>-<시도>`라 커밋을 보고 `git merge-base --is-ancestor 539d0e0 <커밋>`이 성공하면 됨
  ```bash
  kubectl --context p2-3 -n p2-3 get pods -l app=jeve-server -o jsonpath='{range .items[*]}{.spec.containers[0].image}{"\n"}{end}'
  ```
- [x] #82가 먼저 머지·배포된 뒤에 #95. 둘 다 `k8s/configmap.yaml`의 같은 자리를 고쳐서 충돌함 (merge-tree로 확인). #95에 main을 merge하면서 두 줄 다 남김. #95 쪽만 남기면 질문 기록이 전용 Redis 주소를 잃고 로그인용 Redis를 씀
  ```yaml
  ACCESS_VERSION_CHECK_ENABLED: "true"
  SEARCH_HISTORY_REDIS_HOST: "jeve-search-history-redis"
  ```
- [x] PR #95 머지 (`ACCESS_VERSION_CHECK_ENABLED` `"false"` → `"true"`). 배포 확인은 2절 방법 그대로 (`pr=95`)
- [x] 롤아웃이 끝난 뒤 새 서버 Pod 두 개 다 `ACCESS_VERSION_CHECK_ENABLED=true`를 받았는지 (롤링 중엔 예전 Pod가 섞여서 결과가 왔다 갔다 함)
- [x] 테스트 계정으로 막 로그인한 토큰으로 `GET /api/v1/me` 200 확인 → 관리자 토큰으로 `PUT /api/v1/admin/users/{userId}/password` `{password}`로 그 계정 비밀번호 초기화 → 같은 토큰으로 401 AUTH4003 → 새 비밀번호로 로그인한 토큰으로 다시 200 (12/01 확인 완료)
- [x] 확인되면 #76 닫기 (12/01 닫음)

## 6. 그 밖에

- [ ] dev Swagger(`/api/swagger-ui.html`) 교육장 IP에서 열리는지, 새 API(질문 기록, 고객사 필터, 내 정보, 별칭 사전 편집, 대시보드·처리 내역) 보이는지
- [ ] 배포 OIDC 역할 신뢰 정책의 `sub`가 `main` 브랜치로 한정돼 있는지
- [x] #92 질문 기록 DB 커넥션 대기 시간 (공용 6 + 질문 기록 전용 2 = Pod당 8, 대기 1.5초로 분리)
- [x] 검색 에이전트 연동 조건 및 결과 다시 열기 명세 전달 (`jeve-graphdb#77` 코멘트로 `http://jeve-agent:8000`, `X-Internal-Token`, 5개 경로·오류 키 매핑, `attrs`·`total` 호환, `neighbors` `offset` 확인 사항 공유 완료, 12/02)
- [x] `jeve-jev` 초기 200명 재접수(`jev_api.row_results` 적재) → 기존 `final` 건수 대조 → `JEVE_SYNC_FINAL_RDS="true"` 전환 (`jeve-jev` PR #56, 12/02)
- [x] `jeve-jev` `ops.refresh_job`(`RULE_CHANGE`) 소비 재판정 구현 (`jeve-jev` PR #61, 12/02)
- [ ] 검색 에이전트 배포(`jeve-graphdb#55`) 및 그래프·재열기 API 구현(`jeve-graphdb#77`) 완료 후 `jeve-client#91` 마지막 검색·그래프 실서버 연동 (`neighbors` `offset` 확정 시 `SearchGraphController`·`docs/search-agent-api.md` 동기화)
- [ ] Neo4j 정규화 결과 적재 (`jeve-graphdb#31`, `talent_v2` 테스트 사본 준비 완료)
