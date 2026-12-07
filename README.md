# jeve-server

엔티티 정규화 Agent와 관계형 인재 지식 그래프 백엔드

> 남은 작업과 순서는 [`docs/next-tasks.md`](docs/next-tasks.md). 처음 이어받으면 거기부터
> DB 테이블 구조와 변경 이력은 [`docs/erd.md`](docs/erd.md). 그림은 [`docs/erd.dbml`](docs/erd.dbml)을 dbdiagram.io에 붙여 넣음

## Stack
Java 21, Spring Boot 4.1, PostgreSQL 18, Redis 7, Flyway

## 로컬 실행
```bash
cp -n .env.example .env      # .env가 이미 있으면 덮어쓰지 않음
docker compose up -d --wait  # DB가 준비될 때까지 기다림
./gradlew bootRun
```

- `.env`가 없으면 DB 주소를 못 읽어서 실행이 안 됨
- `./gradlew build`도 테스트가 로컬 DB에 붙으므로 `docker compose up -d --wait` 후에 실행

헬스체크: http://localhost:8080/actuator/health

- `JAVA_HOME is set to an invalid directory` 에러가 나면 JDK 21 경로로 다시 지정

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)   # macOS
```

## Swagger
- 로컬: http://localhost:8080/api/swagger-ui.html
- dev: https://p2-3.skala-ai.com/api/swagger-ui.html (교육장 네트워크에서만)
- `SWAGGER_ENABLED=true`일 때만 열림. 로컬은 `.env`, dev는 `k8s/configmap.yaml`. 예전에 만든 `.env`면 이 줄 추가
- dev ingress가 `/api`만 server로 보내서 Swagger도 `/api` 아래에 둠 (API 문서 JSON은 `/api/v3/api-docs`)
- 로그인 API로 받은 `accessToken`을 우측 상단 Authorize에 넣으면 나머지 API도 바로 호출됨

## 로그인 (로컬)
- `.env`를 예전에 만들었다면 `.env.example`의 `JWT_*`, `REDIS_*`를 `.env`에 추가해야 실행됨. 없으면 서버가 안 뜸
- local 프로필에서는 테스트 계정이 자동으로 들어감 (`user` / `admin`, 비밀번호 둘 다 `jeve1234!`)
- `POST /api/v1/auth/login`, 토큰 없이 호출 가능. 성공하면 `result`에 `{accessToken, expiresIn, role, displayName}`, 실패하면 401 `AUTH4001`
- 로그인 응답에 `refresh_token` 쿠키(HttpOnly)가 같이 내려감. 프론트는 `/api/v1/auth/*` 호출에 `credentials: 'include'` 필요
  - 요청에 `"remember": false`면 세션 쿠키(브라우저 닫으면 사라짐), `true`거나 안 보내면 14일 쿠키. 재발급해도 처음 고른 방식 그대로
  - `app.auth.session-refresh-cookie`(`SESSION_REFRESH_COOKIE`, 기본 true)로 켜고 끔. 끄면 그 뒤 로그인은 전부 14일 쿠키. 이미 나간 세션 쿠키는 재발급해도 세션 쿠키 그대로라, 설정만 끈다고 세션 토큰이 정리되지는 않음
  - 켠 뒤에 #36 이전 버전으로 롤백하면 안 됨. 예전 버전은 `auth:refresh-session:` 키를 몰라서 로그아웃해도 세션 토큰이 Redis에 남음. 꼭 롤백해야 하면 롤백 뒤 아래로 세션 토큰을 지움 (세션 쿠키로 로그인한 사람은 다시 로그인)
    ```bash
    # dev Redis에 붙은 셸에서 (비밀번호는 -a 대신 REDISCLI_AUTH 환경변수로)
    # 조회나 삭제가 실패하면 실패로 끝나게 (pipefail, -e). 실패했으면 다시 돌림
    set -o pipefail
    redis-cli --scan --pattern 'auth:refresh-session:*' | xargs -r -n 100 redis-cli -e UNLINK
    ```
- 같은 아이디 + IP로 15분 안에 5번, IP가 달라도 같은 아이디로 20번 넘게 시도하면 429 `AUTH4291` (비밀번호가 맞아도). 처음 시도부터 15분 지나면 풀리고, 로그인에 성공하면 센 횟수는 지워짐
  - 접속 IP는 dev에서만 `X-Forwarded-For`로 봄(`application-dev.yml`). local은 직접 붙는 주소
  - 로컬에서 막혔으면 `docker exec jeve-redis redis-cli --scan --pattern 'auth:login-attempt:*' | xargs docker exec jeve-redis redis-cli del`
  - 쿠키가 Secure라 로컬 `http://localhost`에서는 Chrome으로 확인. Safari는 localhost에서 Secure 쿠키를 안 받을 수 있음
- 나머지 API는 `Authorization: Bearer <accessToken>` 헤더 필요. `/api/v1/admin/**`은 ADMIN 계정만
- access token 만료(기본 1시간)되면 `POST /api/v1/auth/refresh`로 재발급. 응답은 로그인과 같고 refresh token 쿠키도 새로 바뀜. 401 `AUTH4002`면 다시 로그인
  - 쓴 refresh token은 바로 폐기됨. 여러 탭에서 동시에 부르면 하나만 성공하고 나머지는 401이니 프론트에서 refresh 호출은 한 번만 나가게 묶어야 함
  - 폐기된 토큰이 10초 지나서 다시 오면 탈취로 보고 그 계정의 refresh token을 전부 폐기함
- `POST /api/v1/auth/logout`: refresh token 폐기, 쿠키 삭제. 200, `result`는 `null`
- `GET /api/v1/me`: 지금 로그인한 사람 `{userId, loginId, displayName, role}`. 새로고침 뒤 이름·역할 표시용. 토큰 없거나 막힌 계정이면 401 `AUTH4003`

```bash
curl -X POST localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"loginId":"admin","password":"jeve1234!"}'
```

## 계정 관리 (ADMIN)
회원가입 없이 ADMIN이 만들어요. 전부 ADMIN 토큰 필요(`/api/v1/admin/**`).

- 기본으로 켜져 있어요. 끄면(`ADMIN_ACCOUNT_MANAGEMENT_ENABLED=false`) 404. 롤링 배포 때문에 세 번에 나눠 켰어요
  1. 이 코드가 dev 전체 Pod에 배포됨 (둘 다 false) — #48로 끝남
  2. `REFRESH_VERSION_ENABLED=true` 배포(기본값) — #50으로 끝남. 토큰 재사용 감지가 Redis 삭제 대신 `refresh_version`을 올림
     - 이 배포가 도는 1~2분 동안은, 재사용 감지로 다시 로그인한 사람의 새 세션이 예전 설정 Pod의 Redis 삭제로 한 번 더 끊길 수 있음 (다시 로그인하면 됨)
     - 예전 설정 Pod가 재사용을 먼저 감지했으면 계정 버전이 안 올라가서, 배포가 끝난 뒤에도 같은 옛 토큰이 다시 오면 다시 로그인한 세션이 한 번 끊길 수 있음 (그 옛 토큰의 재사용 기록 TTL 동안)
  3. 2가 전체 Pod에 들어간 뒤 `ADMIN_ACCOUNT_MANAGEMENT_ENABLED=true` 배포(기본값). 계정 관리 API가 열림

- `GET /api/v1/admin/users`: 계정 목록 (막힌 계정 포함)
- `POST /api/v1/admin/users`: `{loginId, password, displayName, role}`. 아이디는 영문, 숫자, `.`, `_`, `-` 3~50자, 초기 비밀번호 12자 이상. 같은 아이디면 409 `ACCOUNT4091`
- `PATCH /api/v1/admin/users/{userId}/active`: `{"active": false}`면 막음. 그 전에 나간 refresh token은 재발급 안 되고, 쓰던 access token도 바로 401. 자기 계정은 400 `ACCOUNT4001`, 마지막 활성 관리자는 409 `ACCOUNT4092`
- `PUT /api/v1/admin/users/{userId}/password`: `{password}`. 그 전에 나간 refresh token은 재발급 안 됨
- 막기, 비밀번호 초기화는 `auth.app_user.refresh_version`을 +1 해요. refresh token은 발급 때 버전을 같이 저장하고 재발급 때 DB 값과 다르면 401. 예전 토큰 키는 지우지 않고 TTL로 사라져요
- 계정은 지우지 않아요(검토 이력이 가리킴). 이름, 역할 바꾸기는 아직 없음

```bash
curl -X POST localhost:8080/api/v1/admin/users \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"loginId":"teammate","password":"<12자 이상>","displayName":"팀원","role":"USER"}'
```

## 질문 기록

질문 보내기(`POST /api/v1/search/questions`)가 ready로 끝나면 자동으로 남아요. 응답의 `historyId`가 그 기록이에요. 기록 저장이 실패하면(DB 잠금 등, 쿼리 제한 `SEARCH_HISTORY_QUERY_TIMEOUT_SECONDS` 기본 2초) `historyId` 없이 결과만 와요. 그때도 결과는 보여 주세요

- 새 검색(`previousSessionId: null`)이면 새 기록. 이어 물을 때 `previousSessionId`만 보내면 서버가 그 세션의 기록을 찾아 붙여요 (프론트가 기록 ID를 따로 안 보냄)
- 세션 → 기록 연결은 Redis(`search:session-history:{sessionId}`, TTL `SEARCH_SESSION_HISTORY_TTL` 기본 24시간). 지나면 그 세션에서 이어 물어도 새 기록
  - 연결에 그 세션이 시작된 단계(`last_step`)도 같이 둠. 기록의 마지막 단계가 그 단계일 때만 이어 붙여서, 두 탭에서 같은 결과로 따로 이어 물으면 먼저 온 쪽만 기록에 남고 늦은 쪽은 `historyId` 없이 결과만. 저장에 실패한 세션도 이후 질문이 그 기록에 안 붙음
  - `SEARCH_HISTORY_REDIS_HOST`(+ `_PORT`, `_PASSWORD`, `_DATABASE`)를 주면 로그인·refresh token Redis와 따로 붙어요. 로그인용 Redis는 noeviction이라 검색 키로 메모리가 차면 로그인도 막혀서요. 비우면 같이 써요. dev는 `k8s/search-history-redis.yaml`(48mb, allkeys-lru, 저장 안 함)을 배포할 때 같이 띄워서 따로 써요
- 결과 인원: find·top_n은 `total`, count·value(Text2Cypher 인원 질문)는 `rows[0].count`, aggregate는 `rows[0].people`, group_count는 모름(null)
- `GET /api/v1/search/histories`: 내 기록 `{histories: [{historyId, title, question, pinned, resultCount, askedAt, updatedAt}]}`. 최근 순, 최대 100건
- `PATCH /api/v1/search/histories/{historyId}`: `{"title": "..."}`, `{"pinned": true}` 처럼 바꿀 칸만. title `""`이면 처음 질문으로 되돌림. 순서는 안 바뀜
- `DELETE /api/v1/search/histories/{historyId}`: 목록에서 숨김
- `GET /api/v1/search/histories/{historyId}/result?step=2`: 결과 다시 열기. 1부터 세는 단계 번호를 생략하면 마지막 단계를 열고, 응답의 `steps`에 전체 단계 메타데이터를 포함함. 선택한 단계의 저장 쿼리로 에이전트가 다시 만듦. 저장된 쿼리가 없거나 에이전트가 지금 그래프로 다시 만들 수 없으면(`NOT_REPLAYABLE`) 409 `SEARCH4091`. 409면 자동으로 다시 검색하지 말고 "다시 열 수 없음"을 보여 주고 사용자가 고를 때만 새 검색 (자동이면 열 때마다 새 기록이 쌓임)
- 없거나 남의 기록이면 404 `SEARCH4043`

## 마스터 데이터 (ADMIN)

- `GET /api/v1/admin/masters?type=&query=&page=0&size=50`: `{entries: [{type, code, name, category, aliasCount}], total, counts, page, size}`
- type: `client`, `project`, `tech`, `role`, `domain`, `program` (없으면 전체). 정렬은 이 순서 → 코드 순
- query: 코드·이름·표시 이름·약어·한글 이름에 대소문자 없이 포함. `counts`는 검색어에 맞는 종류별 개수(탭 숫자)
- category: 고객사 = 도메인, 프로젝트 = `고객사 · 2024.04 – 2025.03`, 사업 묶음 = `고객사 · 유형`, 역할 = 그룹, 기술 = 분류
- aliasCount: 고객사·기술·역할만, 현재 활성 별칭 수 (`dictionary.rule_version` 최신 revision 기준)
- `POST /api/v1/admin/masters` (#150, #155): 고객사·프로젝트·기술·사업 묶음 추가. 요청·승인 없이 바로 반영하고 같은 트랜잭션에서 `master.change_log`(`applied`, `create`, `after_value` = 넣은 행)를 남김. 응답은 201, `result`는 목록 한 줄과 같은 `{type, code, name, category, aliasCount}` + `changeId`
  - 필수 칸: project = `name`·`clientId`·`domainId`·`contractStart`·`contractEnd`(`programId` 선택), client = `name`·`displayName`·`domainId`(`abbr` 선택), tech = `name`·`category`, program = `name`·`clientId`·`programType`. 사업 묶음 유형은 단계형·일반·연도별 운영·연도별 용역·대형 중 하나. role·domain 생성은 400 `COMMON400`
  - 코드는 서버가 종류별 다음 번호로 매김 (`C`·`P`·`S`·`B` + 4자리, 꼴이 같은 코드 중 가장 큰 숫자 + 1. 9999를 넘으면 `P10000`처럼 자릿수가 늘어남). 종류별 트랜잭션 자문 잠금(`master:{type}`)으로 동시 추가가 번호·이름 확인에서 엇갈리지 않게 하고, 별칭을 읽을 때 `dict:catalog`를 공유로 잡아 커밋까지 사전 쓰기를 기다리게 함
  - 같은 종류 이름 칸(고객사 정식·표시 이름·약어 포함)과 같거나(별칭 조회 키와 같은 정규화: 대소문자·공백 무시), 별칭을 지원하는 종류에서 같은 표기가 활성 별칭이면 409 `MASTER4091`. 실패지만 `result`에 겹친 마스터 `{type, code, name, matchedBy: name | alias}`를 줌
  - 사업 묶음은 고객사에 속해서 같은 `clientId` 안에서만 이름을 비교함. 다른 고객사의 같은 이름은 201
  - 고른 고객사·도메인·사업 묶음 코드가 없거나 프로젝트에 다른 고객사의 사업 묶음 코드를 넘기면 404 `MASTER4041`, 칸이 비거나 길거나 종료일이 시작일보다 앞이면 400 `COMMON400`
  - 정규화 워커는 변경 이력과 마스터 행 수 변화를 감지해 마스터를 다시 읽음 (jeve-jev#76)
  - 처리 내역(`GET /api/v1/admin/changes`)에는 출처 `master`, 처리 유형 `master_create`로 나옴. 정규화 서버가 `master.change_log`에서 처리 내역을 조립함. 사업 묶음 이력은 JevExplore/jeve-jev#87(12/07 배포)부터 `GET /api/v1/admin/changes?source=master&action=master_create`에서 B 코드로 조회됨. 그 전 버전(기존 마스터 이력만 지원)에서는 200이지만 사업 묶음이 빠짐. `source=master` 자체를 지원하기 전 버전은 400 `REVIEW4001`을 반환함

## 별칭 사전 (ADMIN)

- `GET /api/v1/admin/dictionary?type=&query=&page=0&size=50`: `{version, entries: [{type, code, name, category, aliases}], total, counts, page, size}`
- type: `client`, `tech`, `role` (없으면 전체). 정렬은 이 순서 → 코드 순. 활성 별칭이 있는 코드만 나옴 (별칭 0개인 마스터는 위 마스터 조회의 `aliasCount`)
- 별칭 추가는 `POST /api/v1/admin/dictionary/aliases`, 비활성화는 `PATCH /api/v1/admin/dictionary/aliases/deactivate`. 요청 본문은 `{type, code, alias}`.
- aliases: 규칙마다 최신 revision이 `active`인 것만. 원래 표기(`alias_text`, V6)를 주고, 원래 표기가 없거나 공백뿐인 규칙은 정규화한 조회 키(`alias_key`, 소문자)로 줌. 매칭은 `alias_key`로만 함
- query: 코드·이름·별칭(원래 표기와 조회 키 둘 다)에 대소문자 없이 포함. version: `dictionary.catalog.dictionary_version` (행이 없으면 null)

## 마스터·별칭 사전 저장 원칙

- 원본은 RDS 하나로 함: 마스터는 `master.*`, 별칭 사전은 `dictionary.*`. S3는 원본 프로필만 두는 게 목표
  - 지금은 jeve-jev 파드가 뜰 때 init 컨테이너가 S3 `n_data/n_master`, `n_data/dictionary`에서 마스터·사전 JSON을 받아서 씀 (jeve-jev `Feat/3-fastApiServer` `k8s/deployment.yaml`). jev가 RDS를 읽게 바뀌면 이 S3 사본은 안 씀
- 처음 한 번만 지금 JSON(마스터, 시작 사전. 버전은 아래 확인 뒤 정함)을 RDS에 적재하고, 그 뒤로 JSON이나 S3에서 다시 덮지 않음
  - 원본 고정: 팀 공용 `n_data` 폴더(git에 없음, jeve-jev README의 `JEVE_DATA_DIR`)의 마스터 JSON과 사전. 로컬 확인과 dev 적재에 같은 파일을 쓰고 파일별 `shasum -a 256` 값을 적재 기록에 남김. 사전 버전(jeve-jev README에 0.3.1, 0.4.0이 같이 나옴)은 jev 담당자 확인 뒤 `seed.sql`에 확인한 버전을 명시하고 진행
  - 이 적재는 서버 기동이나 Flyway에 없는 별도 작업 (서버를 띄운다고 마스터·사전이 채워지지 않음). 표는 Flyway(서버 기동)가 먼저 만들고, `master`·`dictionary` 표가 다 비어 있을 때만 한 번 데이터를 넣음
  - 순서는 마스터 → `dictionary.rule` → `rule_version`(마스터를 외래 키로 참조) → `dictionary.catalog`. `READ COMMITTED` 트랜잭션 하나에서(`REPEATABLE READ`면 잠금을 얻기 전에 스냅샷이 고정돼서, 앞선 적재가 그사이 커밋한 걸 못 보고 빈 표로 봄) `master`·`dictionary` 표를 정해진 순서로 `SHARE ROW EXCLUSIVE` 잠근 뒤 빈 표인지 보고 적재함. 행이 있거나 실패하면 전부 롤백 (동시에 두 번 돌거나 일부만 들어가는 걸 막으려고)
  - 실행용 `seed.sql`은 이 레포에 없고 별도 운영 작업에서 준비. dev 첫 적재 절차와 JSON → 테이블 대응 초안은 `docs/next-tasks.md` 3절
  - 백업이나 스냅샷에서 복원한 RDS는 복원된 마스터·사전을 그대로 씀. JSON을 다시 넣으면 그 뒤 쌓인 변경 이력과 부딪힘
  - 초기 적재 전 시점에서 복원해서 표가 비어 있으면 그 RDS는 아직 처음 구성 상태라 위 첫 적재를 그대로 함. 반대로 복원했는데 일부 표만 비어 있으면 JSON으로 채우지 말고 복원 범위부터 확인
- 이후 변경은 전부 RDS에서. 사전은 `dictionary.rule_version`에 규칙마다 revision을 쌓아서 바뀐 이력도 RDS에 남음 (행을 고치지 않고 새 revision 추가, 규칙별 최신 revision이 지금 상태)
- 사전 버전은 `dictionary.catalog.dictionary_version`. `ops.outbox.payload_schema_version`은 Neo4j로 보내는 이벤트 형식 번호라 사전 버전과 다름
- 정규화 서버(jeve-jev)도 RDS를 읽어야 함. 지금(`Feat/3-fastApiServer`)은 S3에서 받은 `n_data` JSON과 jev 자체 SQLite `dictionary_rules`(운영 중 추가·막은 별칭)를 읽어서, 옮기기 전까지는 jev 판정 기준과 서버 조회(`aliasCount` 등)가 다를 수 있음

## 검색 필터 목록 (로그인한 사용자 누구나)

- 고객사: `GET /api/v1/masters/clients` → `result.clients: [{clientId, name}]`. name은 표시 이름(display_name), 표시 이름 순 → 같으면 clientId 순. 마스터가 비면 `[]`

## dev 초기 관리자

dev에는 테스트 계정 시드가 없어요. 활성 ADMIN이 0명이면 서버가 뜰 때 Secret 값으로 관리자 1개를 만들어요(`AdminBootstrapRunner`). 이미 있으면 아무것도 안 해요.

캠퍼스 kubectl에서 한 번만 만들면 돼요. 비밀번호는 12자 이상, 72바이트 이하이고 셸 기록에 안 남게 입력받아요.

```bash
read -r "ADMIN_ID?관리자 아이디: "; read -rs "ADMIN_PW?관리자 비밀번호: "; echo
kubectl -n p2-3 create secret generic jeve-server-bootstrap-admin \
  --from-literal=login-id="$ADMIN_ID" --from-literal=password="$ADMIN_PW"
unset ADMIN_PW
kubectl -n p2-3 rollout restart deployment/jeve-server
```

- 위 `read` 형식은 zsh 기준이에요. bash는 `read -r -p "관리자 아이디: " ADMIN_ID; read -rs -p "관리자 비밀번호: " ADMIN_PW; echo`
- 로그에 `초기 관리자 계정 생성: loginId=...`가 찍히면 끝. 그 뒤 Secret은 지워도 돼요(`kubectl -n p2-3 delete secret jeve-server-bootstrap-admin`)
- 비밀번호를 바꾸거나 다시 만들고 싶을 때 Secret만 바꿔서는 안 바뀌어요. 활성 ADMIN이 있으면 건너뛰기 때문
- 비밀번호를 빈 값이나 12자 미만으로 넣으면 파드가 뜨지 않아요. `kubectl -n p2-3 logs deploy/jeve-server`에 `BOOTSTRAP_ADMIN_PASSWORD는 12자 이상이어야 합니다`가 보이면 Secret을 다시 만들어 주세요 (롤아웃 실패라 예전 파드는 계속 떠 있어요)
- 같은 아이디의 계정(비활성 ADMIN, USER)이 이미 있으면 안 만들고 `계정이 이미 있어 ... 초기 관리자를 만들지 않음` 경고만 남겨요. 다른 아이디로 Secret을 다시 만들어 주세요

## 응답 형식
모든 API가 같은 형식으로 응답함. `result` 키는 항상 있고, 실패나 데이터 없는 성공이면 `null`. 실패 중 `MASTER4091`만 `result`에 겹친 마스터 `{type, code, name, matchedBy}`를 줌

```json
{"isSuccess": true, "code": "COMMON200", "message": "성공입니다.", "result": {"accessToken": "...", "expiresIn": 3600, "role": "ADMIN", "displayName": "테스트 관리자"}}
{"isSuccess": false, "code": "AUTH4001", "message": "아이디 또는 비밀번호가 올바르지 않습니다.", "result": null}
```

| code | HTTP | 언제 |
|---|---|---|
| `COMMON400` | 400 | 입력값 검증 실패, JSON 형식 오류 |
| `COMMON404` | 404 | 없는 경로 |
| `COMMON405` | 405 | 지원하지 않는 메서드 |
| `COMMON500` | 500 | 서버 오류 |
| `AUTH4001` | 401 | 로그인 실패 |
| `AUTH4002` | 401 | refresh token 없음·만료·폐기 (다시 로그인) |
| `AUTH4003` | 401 | access token 없음·만료·잘못됨 (refresh 시도) |
| `AUTH4004` | 403 | 권한 없음 |
| `SEARCH4001` | 400 | 이어서 검색할 수 없는 `previousSessionId` (null로 다시 보냄) |
| `SEARCH4041` | 404 | 없거나 끝난 `sessionId` (처음부터 다시) |
| `SEARCH5021` | 502 | 검색 에이전트 외부 호출 실패, 연결 실패, 타임아웃 (같은 요청 재시도) |
