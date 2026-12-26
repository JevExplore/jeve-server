# 후속 작업 목록

2026-12-27 기준. 무엇을 만들었고 다음에 뭘 할지는 [handover.md](handover.md)에 있고, 이 문서는 배포와 적재 명령만 다룸. 지금은 AWS 접근도 OpenAI, Jev 키도 없어서 코드만 머지해 둔 상태. 다시 배포할 수 있게 되면 위에서부터 차례로 하면 됨. 끝낸 항목은 체크하고, 다 끝나면 이 문서를 지우거나 다음 작업으로 갈아 씀.

처음 보는 사람이 알아야 할 것
- 레포: `jeve-server`(이 레포, Spring), `jeve-client`(React), `jeve-jev`(정규화 서버와 워커, FastAPI), `jeve-graphdb`(Neo4j 적재와 검색 에이전트 `agent/`), `jeve-agent`(Hybrid RAG 비교용 `jeve-rag`. 서비스 검색에는 안 씀). 이슈 번호는 따로 말 안 하면 이 레포 것
- dev 환경: EKS 클러스터(이름은 `.github/workflows/deploy.yml`의 `EKS_CLUSTER`)의 `p2-3` 네임스페이스, 공용 RDS PostgreSQL 18(팀당 DB 하나, 동시 연결 50, VPC 안에서만 접속. 접속 값은 `rds-credentials` Secret)
- 배포는 레포마다 `.github/workflows/deploy.yml` 수동 실행 (self-hosted 러너). 자동 배포는 꺼 둠. 배포 역할 `gha-p2-3`은 Secret을 못 만듦
- 작업 규칙(이슈 → 브랜치 → PR, 커밋 형식, 하지 말 것)은 `CLAUDE.md`. DB 테이블 구조와 누가 어떤 테이블을 쓰는지는 `docs/erd.md`
- 비밀번호, 토큰은 화면이나 셸 기록, 문서, 이슈에 남기지 않는다. kubectl 명령은 전부 `--context p2-3`을 붙인다 (현재 컨텍스트가 다른 클러스터여도 엉뚱한 곳에 안 만들게). `skala-admin-sa@class-2` 컨텍스트는 쓰지 않음
- `talent_v2`는 RDS → Neo4j 적재 테스트용 사본. 손으로 고치지 않고 `scripts/talent_v2/refresh.sql`로만 다시 복사. 예전 구조 `talent_v2_bak_20261201`

지금 상태
- dev에 마지막으로 배포한 건 2026-12-11. server `c8c2b7a`(Flyway V11까지), client `3b263f8`, graphdb `847791c`, jev `b4cc887`, agent `525d116`
- AWS를 못 쓰게 된 뒤로 클러스터와 RDS가 그대로 남아 있는지는 확인 못 함. 없어졌으면 0절 준비 뒤 2절 "새 클러스터면"과 3절부터
- 그 뒤에 머지했고 아직 배포 안 한 것
  - 검색: 안내 문구를 사유별로 구분, 0명일 때 조건 빼기, 조건 없는 질문 차단, 추천순 정렬과 추천 이유, 정렬 기준 바꾸기, 질문 추천, 같은 질문의 LLM 답 재사용, 단순한 질문 규칙 분해, 비슷한 인재, 여러 인물 비교
  - 검색 오류 수정: 결과가 100명을 넘으면 500이 나던 것, 기간별 결과 인물이 그래프와 카드에서 빠지던 것
  - 질문 기록: 이전 질문으로 뒤로 가기, 지난 질문에서 갈라서 이어 묻기 (server V12)
  - 인물 상세: 펼친 인물 상세보기, 3줄 요약 구성 변경, 키가 없을 때 규칙 요약, 투입 상태, 옆 사람으로 이동
  - 검토 화면: 숫자 키로 후보 선택, 키보드로 이어서 승인, 먼저 처리된 카드 넘기기
  - 모든 레포: 자동 배포 끔, CI, 버전 고정
- 키와 클러스터 없이 로컬에서 볼 수 있는 것: 이 레포는 `README.md` 실행 방법, 검색 에이전트는 `jeve-graphdb` README의 가상 데이터 + `LLM_MODE=recorded`(미리 적어 둔 질문만 답함)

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

### 임시 DB 파드 (1절, 3절에서 `"$pod"`로 씀)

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

## 1. 배포 전 확인

이미 배포된 dev RDS에 V12가 처음 도는 거라 먼저 봄. RDS가 새로 만든 빈 DB면 서버가 뜰 때 V1부터 다 도니 이 절은 건너뜀.

- [ ] dev 덤프 복구본에서 V12 확인
  - 덤프는 구조 + Flyway 이력만 받음. 계정 비밀번호 해시, 실명, 원천 프로필, 검색 기록을 로컬로 안 가져오려고. V12는 `search.query_history`에 기본값 있는 칸(`step_parents`) 하나를 더하는 거라 구조만으로 확인됨
  - 덤프는 클러스터 안 임시 파드(`postgres:18`, `rds-credentials` 주입, resources 필수)에서 돌리고 (레포에서 보이는 `rds-credentials` 키는 `SPRING_DATASOURCE_URL`, `PGUSER`, `PGPASSWORD`뿐. `PGHOST`, `PGDATABASE`가 Secret에 없으면 임시 파드 `env`에 직접 넣음. 값은 `SPRING_DATASOURCE_URL`에서 보고 이 문서엔 안 적음), 파일은 파드 `/tmp`가 아니라 `kubectl exec ... > 로컬 파일`로 바로 받음 (임시 파드가 지워지면 `/tmp`도 사라짐). 접속 대상이 비어 있으면 기본값으로 엉뚱한 곳에 붙으니 `PGHOST`, `PGDATABASE`를 필수로
    ```bash
    # "$pod": 0절 임시 DB 파드. 스키마 9개 전부 (talent_v2만 뺌. 5개만 받으면 V2가 만든 스키마가 빠져 외래 키 복구가 깨짐)
    kubectl --context p2-3 -n p2-3 exec "$pod" -- sh -ec 'pg_dump --no-password \
      --host="${PGHOST:?}" --dbname="${PGDATABASE:?}" --schema-only -Fc \
      -n auth -n search -n identity -n master -n dictionary -n source -n work -n final -n ops' > jeve-v12-schema.dump
    kubectl --context p2-3 -n p2-3 exec "$pod" -- sh -ec 'pg_dump --no-password \
      --host="${PGHOST:?}" --dbname="${PGDATABASE:?}" --data-only -Fc -t work.flyway_schema_history' > jeve-v12-history.dump
    # 호스트 pg_restore 버전과 상관없게 compose의 PostgreSQL 18 클라이언트로 읽음. 괄호 안이라 실패해도 터미널은 안 꺼짐
    (
      for dump in jeve-v12-schema.dump jeve-v12-history.dump; do
        docker compose exec -T postgres pg_restore --file=/dev/null < "$dump" || exit 1
      done && echo dump ok
    )
    ```
  - 덤프를 받은 임시 파드에서 행 수도 같이 봄 (내용은 안 보고 행 수와 크기만). 다 보면 임시 파드 지움. 남아 있으면 다음 배포가 쿼터에 걸릴 수 있음. 3절 적재 때 다시 띄움
    ```bash
    kubectl --context p2-3 -n p2-3 exec "$pod" -- sh -ec 'psql -X -w -h "${PGHOST:?}" -d "${PGDATABASE:?}" -U "${PGUSER:?}" -c "
      SELECT n_live_tup AS estimated_rows, pg_total_relation_size(relid) AS total_bytes
        FROM pg_stat_user_tables WHERE schemaname = '\''search'\'' AND relname = '\''query_history'\''"'
    ```
    ```bash
    kubectl --context p2-3 -n p2-3 delete pod "${pod:?}" --wait=true
    ```
  - 복구: 로컬 docker PostgreSQL에 확인용 DB를 따로 만들어서 (`jeve_v12_check`) 구조 → 이력 순서로. dev 역할이 로컬에 없으니 소유자·권한은 빼고, 첫 오류에서 멈춤
    ```bash
    (
      set -e
      docker compose exec -T postgres sh -ec 'exec createdb -U "$POSTGRES_USER" jeve_v12_check'
      for dump in jeve-v12-schema.dump jeve-v12-history.dump; do
        docker compose exec -T postgres sh -ec \
          'exec pg_restore --exit-on-error --no-owner --no-privileges -U "$POSTGRES_USER" -d jeve_v12_check' < "$dump"
      done
    )
    ```
  - **기동 전에** V12가 아직 안 돌았는지 보고(0행), 위 행 수가 많으면 비슷한 양의 가짜 행을 `search.query_history`에 먼저 넣음 (구조만 복구해서 `auth.app_user`가 비어 있으니 가짜 계정부터. 행 수는 dev 추정치에 맞춤). 서버를 한 번 띄우면 V12가 적용돼서 그 뒤에 행을 넣고 다시 띄워도 V12는 안 돎. 다시 재려면 확인용 DB를 지우고 새로 복구
    ```bash
    # 로컬 확인용 DB에 붙는 psql (아래 SQL은 여기서 실행)
    docker compose exec postgres sh -ec 'exec psql -X -U "$POSTGRES_USER" -d jeve_v12_check'
    ```
    ```sql
    SELECT version, success FROM work.flyway_schema_history WHERE version = '12';

    WITH test_user AS (
        INSERT INTO auth.app_user (login_id, password_hash, display_name, user_role, is_active)
        VALUES ('v12-check', 'disabled', 'V12 검증용', 'USER', false)
        RETURNING user_id
    )
    INSERT INTO search.query_history (user_id, question_text, cypher)
    SELECT test_user.user_id, '검증용 질문 ' || n, '' FROM test_user CROSS JOIN generate_series(1, 10000) AS sample(n);
    ```
  - 기동: **명령행 인자로 로컬 DB를 고정하고 셸 환경은 안 물려받게** (`env -i`). 환경변수로만 덮으면 셸에 남은 배포용 `SPRING_DATASOURCE_URL`(rds-credentials 키)이 `DB_URL`보다 먼저 쓰여서 확인 전에 실제 dev RDS에 V12가 돌 수 있고, 남은 dev `REDIS_HOST` 같은 값도 따라감. 나머지 값은 로컬 `.env`에서만 읽음 (`.env`가 로컬 값인지 먼저 확인)
    ```bash
    # 배포할 main 체크아웃에서. DB 계정은 로컬 docker 값(.env). REDIS_PASSWORD=는 비밀번호 없는 로컬 Redis용
    check_url=jdbc:postgresql://127.0.0.1:5432/jeve_v12_check
    # spring.flyway.url을 주면 Flyway가 계정도 따로 받아서 DB와 Flyway 계정을 둘 다 .env 값으로 넘김 (값은 화면에 안 나옴)
    JAVA_HOME="${JAVA_HOME:-}" bash -c '
      set -a; . ./.env; set +a
      exec env -i HOME="$HOME" PATH="$PATH" JAVA_HOME="$JAVA_HOME" REDIS_PASSWORD= \
        DB_USERNAME="$DB_USERNAME" DB_PASSWORD="$DB_PASSWORD" SPRING_FLYWAY_USER="$DB_USERNAME" SPRING_FLYWAY_PASSWORD="$DB_PASSWORD" \
        REDIS_HOST="${REDIS_HOST:-localhost}" REDIS_PORT="${REDIS_PORT:-6379}" \
        ./gradlew --no-daemon bootRun --args="--spring.profiles.active=dev \
        --spring.datasource.url=$1 --spring.flyway.url=$1 --server.address=127.0.0.1"' sh "$check_url"
    ```
  - 확인: 로그에서 V12 걸린 시간 → Hibernate validate → `curl localhost:8080/actuator/health` UP → 위 psql에서 `flyway_schema_history` 쿼리가 `success = true` 1행. 확인 끝나면 서버는 Ctrl+C로 끔. 다 보면 확인용 DB와 로컬 덤프 파일을 지움
  - 배포 이슈에 남길 것: 넣은 행 수, V12 걸린 시간, 기동부터 health UP까지 시간. 배포 제한(startupProbe 300초, rollout 300초)에 가까우면 dev에 오래 열린 트랜잭션·잠금이 없는지 보고 배포 (V12의 ALTER TABLE 잠금은 트랜잭션 끝까지 유지)
- [ ] 쿼터 여유. 서버가 롤링하는 동안 임시 파드가 하나 더 뜸
  ```bash
  kubectl --context p2-3 -n p2-3 describe resourcequota
  ```

## 2. 배포 순서

**graphdb → server → client → jev.** 하나 배포하고 끝난 걸 본 뒤 다음 것을 함. 머지는 다 돼 있어서 Actions에서 `deploy`를 `main`으로 실행만 하면 됨

- server와 client의 새 화면은 앞 레포의 새 응답을 읽음. 순서가 바뀌어도 기존 기능은 돌지만 비교, 정렬 버튼 같은 새 기능만 빠지거나 오류가 남
- graphdb가 client보다 먼저여야 하는 이유: 투입 상태를 모르는 사람을 예전 에이전트는 null로 줌. 새 화면은 null을 투입 가능으로 보여서, 화면이 먼저 나가면 모르는 사람도 투입 가능으로 보임
- jev가 마지막인 이유: 키가 없을 때 만드는 규칙 요약을 화면이 구분하려면 server(`summarySource`)와 client(안내 문구)가 먼저 나가야 함. jev가 먼저면 규칙 요약이 AI 요약이라고 나옴
- `jeve-agent`는 따로라 아무 때나 해도 됨. 안 해도 서비스에는 영향 없음

- 배포 확인은 방금 누른 수동 실행으로 봄 (누른 직후엔 목록에 이전 실행이 먼저 보일 수 있음). 각 레포 폴더에서 돌림. 배포 job은 시작할 때 main 최신을 받아서, 실행 요약의 `배포 커밋`이 그 머지를 포함하는지까지 봐야 함
  - `jeve-graphdb`는 실행 요약에 배포 커밋을 안 남김. `jeve-search-agent` Deployment의 이미지 태그에 든 커밋으로 봄
  - `배포 커밋`은 Actions 실행 요약 화면에만 나와서(`gh run view` 기본 출력엔 없음) 웹에서 읽음. 실행이 아직 목록에 없거나 실패하면 거기서 멈춤
  ```bash
  (
    set -e
    pr=190   # 그 레포에서 이번 배포에 들어가야 하는 마지막 PR 번호 (190은 server 것)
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

### 키가 있어야 뜨는 것

- 검색 에이전트: `app-secrets`에 `OPENAI_API_KEY`, `JEV_API_KEY`가 아예 없으면 컨테이너가 안 만들어지고(`CreateContainerConfigError`), 값이 비어 있으면 `/ready`가 503. 둘 다 예전 파드가 그대로 남음. 녹화 응답 모드는 정답 파일이 `tests/`에 있어서 배포 이미지로는 못 켬
- jev: API와 워커가 한 파드라 `JEV_API_KEY`가 없으면 검토 API까지 새 버전으로 안 넘어감. `OPENAI_API_KEY`는 없어도 되고 그때는 규칙 요약을 만듦. 이미 있는 AI 요약은 안 덮어씀
- 키가 없는데 먼저 배포해야 하면 server, client만 해도 됨. 새 검색 기능만 빠지고 지금 되는 것은 그대로 됨

### 배포 뒤 확인

- [ ] graphdb: `/ready` 200, 검색 결과의 `order`가 `recommended`인지. 이력을 아직 못 읽었으면 `name`으로 나오니 잠시 뒤 다시
- [ ] server: `flyway_schema_history`에 12가 `success = true`, 질문 두 개를 이어 묻고 첫 질문으로 돌아가 다른 질문을 했을 때 기록에 갈래로 남는지
- [ ] client: 결과에서 두 명을 골라 비교, 인물 상세의 비슷한 인재와 투입 상태, 검토 대기에서 `2`, `A`로 이어서 승인
- [ ] jev: 배포해도 이미 있는 요약은 안 바뀜. 이력이 바뀐 사람만 새 프롬프트(v4)로 다시 만들고, 키가 없으면 AI 요약이 있는 사람은 이력이 바뀌어도 그대로 둠. 전원을 다시 만들려면 `jeve-jev`의 `POST /normalization/profile-summaries/backfill?force=true`. 키가 있으면 인원만큼 비용이 듦. v4로 만든 AI 요약은 아직 본 적이 없으니 이력이 바뀐 사람 것부터 보고 결정
- [ ] 되돌릴 때: server를 V12 이전 이미지로 돌려도 뜨지만, 갈라서 물은 기록이 한 줄로 이어진 것처럼 보임

### 새 클러스터면

배포 역할이 Secret을 못 만들어서 아래를 먼저 만들어 둬야 함. 키 이름은 각 레포 `k8s/`에 있고 값은 이 문서에 안 적음

- [ ] Secret
  - `rds-credentials`, `app-secrets`(server, jev, graphdb가 같이 씀), `jeve-server-bootstrap-admin`(첫 관리자), `jeve-search-agent-redis`, `team-tls`(server, client ingress 인증서)
  - `jev-neo4j-auth`(키 `NEO4J_AUTH`). 없으면 `deploy-neo4j`가 적용 전에 멈춤
  - `graph-load-rds`: RDS 읽기 전용 계정을 먼저 만들어야 함. 계정 SQL은 `jeve-graphdb` `docs/graph_load_standard.md`, Secret 만드는 법은 `k8s/graph-reload-job.yaml` 맨 위
  - `jeve-agent`를 띄울 때만 `rag-openai`, `rag-rds`
- [ ] ConfigMap `s3-config`, ServiceAccount `s3-access`(server, jev, agent 파드가 씀)
- [ ] 검색 기록 Redis Secret 만들기 (없으면 server 배포가 Redis 단계에서 멈춤). 이미 있고 `password` 값이 비어 있지 않으면 건너뜀. 값은 화면에 안 내고 종료 코드로만 봄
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
- [ ] 로그인 Redis는 이 레포 `k8s/`에 없음. 따로 띄우고 접속 값을 `app-secrets`에 넣음
- [ ] Neo4j: `jeve-graphdb`에서 `deploy-neo4j`를 수동 실행
- [ ] 띄우는 순서: server(Flyway가 테이블을 만듦) → 3절 마스터·사전 적재 → jev로 프로필 정규화 → graphdb `deploy`(검색 에이전트) → Neo4j 적재 → client
  - 에이전트가 Neo4j 적재보다 먼저인 이유: 적재 Job과 CronJob이 이미지를 `jeve-search-agent` Deployment에서 가져옴
  - Neo4j 적재는 CronJob을 `suspend: true`로 적용해 두고 수동 Job으로 건수를 확인한 뒤 켬. 그냥 apply하면 바로 켜짐. 명령은 `jeve-graphdb/k8s/graph-reload-cronjob.yaml` 맨 위
- [ ] server의 `REFRESH_VERSION_ENABLED`, `ADMIN_ACCOUNT_MANAGEMENT_ENABLED`는 `CLAUDE.md` Security에 적힌 순서로 세 번에 나눠 켬

## 3. 마스터·별칭 사전 RDS 적재

RDS를 새로 만들었을 때만 함. 기존 dev RDS는 이미 차 있어서(12/01 확인: 고객사 60, 프로젝트 1,064, 기술 150, 역할 20, 별칭 781) `seed.sql`을 돌리면 첫 빈 표 검사에서 멈춤. dev 행 수(12/01): 사람 200, 원천 4,300줄, 참여 3,782, 사람 기술 3,277. RDS가 온전한지 볼 때 비교. 그 뒤 관리자가 더한 마스터·별칭은 RDS에만 있으니 JSON으로 덮지 않음.

원칙은 `api-guide.md` '마스터·별칭 사전 저장 원칙' (#90). RDS가 유일한 원본이고 처음 한 번만 JSON에서 넣음.

- [ ] 로컬에서 먼저: 마스터 JSON, 시작 사전을 넣는 `seed.sql` 만들기. 표는 Flyway가 이미 만든 것에 데이터만 넣음
  - 원본 위치: 팀 공용 `n_data` 폴더 (git에 없음. jeve-jev README의 `JEVE_DATA_DIR`). 로컬 확인과 dev 적재에 같은 파일을 쓰고, 파일별 `shasum -a 256` 값을 적재 기록(이슈 댓글)에 남김
  - **[확인 필요] 사전 버전:** 지금 `n_data/dictionary`는 0.4.0(별칭 953개), 기존 dev에 넣은 건 0.3.1(781개). 차이는 `jeve-jev` `PIPELINE.md`의 사전 표에 있음. 어느 쪽으로 시작할지 정하고 넣음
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
- [ ] dev 쪽 작업은 0절 임시 DB 파드를 새로 띄워서 (1절에서 썼으면 지웠을 테니). 아래 백업·적재 모두 그 `"$pod"`로 하고, 다 끝나면 지움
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

## 4. 남은 일

키나 클러스터가 생기면
- [ ] 검색 품질: 실제 LLM으로 `jeve-graphdb`의 평가 질문을 다시 돌려서 규칙 분해와 LLM 답이 갈리는 질문이 있는지
- [ ] 추천순: 실제 데이터로 `scripts/check_ranking.py`를 돌려 보고 `RANK_*`를 정함 (`jeve-graphdb` `docs/ranking.md`)
- [ ] 검색 시간: 같은 질문을 다시 물었을 때와 처음 물었을 때를 재서 LLM 답 재사용이 먹는지
- [ ] dev Swagger(`/api/swagger-ui.html`)가 교육장 IP에서 열리는지
- [ ] 배포 OIDC 역할 신뢰 정책의 `sub`가 `main` 브랜치로 한정돼 있는지
- [ ] dev RDS의 마스터·사전이 원본 `n_data`와 같은지 대조. 사전은 dev가 0.3.1(781개), 지금 `n_data`가 0.4.0(953개)이라 늘어난 172개를 넣을지부터 정함

데이터가 있어야 하는 것
- [ ] 투입 가능 여부: "투입 가능한 사람 먼저"는 프로젝트 종료일로 계산함. 종료일이 실제와 맞아야 쓸모가 있음
- [ ] Peer review 연결: 정성평가 데이터를 새로 만들어야 해서 안 함
