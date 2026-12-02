# jeve-server 작업 지침

Jev 결정 모델로 엔티티를 정규화하고, 그 결과로 인재 지식 그래프를 만드는 서비스의 백엔드 레포.


## 프로젝트 정보

- Java 21 / Spring Boot 4.1 / Gradle
- PostgreSQL 18 (AWS RDS): `auth`(로그인 계정), `search`(채팅 이력), `identity`(인재), `master`/`dictionary`/`source`/`work`/`final`/`ops`(정규화) 스키마
- Neo4j: 사람-프로젝트-고객사-기술 관계
- Redis: refresh token, 로그인 시도 횟수
- S3: 원본 프로필. 마스터·별칭 사전은 S3에 안 두고 RDS(`master`, `dictionary`)가 유일한 원본 (README '마스터·별칭 사전 저장 원칙')
- 배포: EKS
- 정규화 파이프라인(jev_loop)은 Python API(FastAPI)로 따로 뜨고, 이 서버는 HTTP로 호출만 한다
- 흐름: S3 원본 → 원천 적재 → Python 정규화 API → 확신도 구간별 분기(자동 확정 / 검토 카드) → User2 검토 → final 승격 → Neo4j 적재 → User1 관계 검색
- 대규모 처리 성능, 사내 플랫폼 연동은 범위 밖


## 프로젝트 기초 세팅 기준

레포를 처음 세팅하거나 세팅을 고칠 때는 이 기준을 따른다. API는 이 단계에서 만들지 않는다.

### 완료 기준
- `docker compose up -d --wait` → `./gradlew clean build` → `./gradlew bootRun` 이 순서로 에러 없이 뜬다
- `curl localhost:8080/actuator/health` 가 `{"status":"UP"}`
- PostgreSQL에 `auth`, `search`, `identity`, `master`, `dictionary`, `source`, `work`, `final`, `ops` 스키마가 생겨 있다

### 프로젝트 생성 값
| 항목 | 값 |
|---|---|
| Build | Gradle - Groovy |
| Spring Boot | 4.1.x 최신 패치 (SNAPSHOT, M, RC 금지) |
| Group / Artifact | `com.jevexplore` / `jeve-server` |
| Package | `com.jevexplore.server` |
| Java | 21 (toolchain) |
| Config | YAML |

### 의존성
Spring Web, Validation, Spring Data JPA, PostgreSQL Driver, Flyway Migration(+ `flyway-database-postgresql`),
Spring Data Neo4j, Spring Security, Spring Boot Actuator, Lombok.
그 외(springdoc, S3 SDK, HTTP 클라이언트 등)는 필요한 이슈에서 추가한다. 세팅 단계에서 미리 넣지 않는다.

### 패키지 구조
```
com.jevexplore.server
├── global
│   ├── config        설정 클래스
│   ├── exception     에러 코드, 전역 예외 처리
│   ├── response      공통 응답
│   └── security      Security 설정, JWT 발급·검증
└── domain
    ├── auth            계정·로그인 (3.6)
    ├── master          master·사전 (WBS 3.4, 3.10)
    ├── ingest          원천 적재 (3.5)
    ├── review          User2 검토 (3.7~3.9)
    ├── search          User1 검색 (3.11)
    ├── normalization   Python 정규화 API 호출
    └── graph           Neo4j
```
빈 패키지는 `.gitkeep`으로 유지한다.

### 도메인 내부 구조
기능을 만들 때 필요한 것만 아래 이름으로 만든다. 쓰지 않을 빈 폴더를 미리 만들지 않는다.
폴더에 실제 파일이 생기면 그 도메인의 `.gitkeep`은 지운다.

| 폴더 | 내용 | 이름 규칙 |
|---|---|---|
| `controller` | API 진입점 | `ReviewController` |
| `service` | 비즈니스 로직, 트랜잭션 | `ReviewService` |
| `repository` | DB 접근. JPA는 `JpaRepository`, Neo4j는 `Neo4jRepository` | `ReviewCardRepository` |
| `entity` | JPA 엔티티. Neo4j는 `node` 폴더에 `@Node` 클래스 | `ReviewCard` |
| `dto` | 요청/응답 객체. record 사용 | `ReviewCardResponse`, `ReviewProcessRequest` |
| `client` | 외부 API 호출 (Python 정규화 API 등) | `NormalizationClient` |

- controller는 entity를 직접 반환하지 않고 dto로 바꿔서 반환한다
- 다른 도메인의 repository를 직접 부르지 않고 그 도메인의 service를 통한다
- 여러 도메인이 같이 쓰는 것(공통 응답, 예외, 설정)만 `global`에 둔다

### 설정 파일
- `application.yml`: 공통. `spring.profiles.active: ${SPRING_PROFILES_ACTIVE:local}`, `spring.config.import: optional:file:.env[.properties]`
- `application-local.yml`: 로컬 docker DB
- `application-dev.yml`: EKS + RDS. 값은 전부 환경변수(Secret)로만
- JPA `ddl-auto: validate`, `open-in-view: false`
- Flyway `schemas: work,final,identity,auth,search`, `create-schemas: true`. 테이블은 `src/main/resources/db/migration/V{n}__설명.sql`
- Actuator는 `health`, `info`만 노출, `health.probes.enabled: true`
- 값이 바뀌는 건 전부 `${ENV_NAME}`으로. 하드코딩 금지

### 로컬 실행 환경
- `docker-compose.yml`: `postgres:18`(볼륨은 `/var/lib/postgresql`), `neo4j:5.26-community`, `redis:7.2`
- 포트는 `127.0.0.1:5432:5432`처럼 **반드시 127.0.0.1에만 연다.** 호스트 IP를 빼면 0.0.0.0으로 열려서 같은 네트워크의 다른 사람이 접속할 수 있다
- 각 서비스에 `healthcheck`를 넣고, 실행은 `docker compose up -d --wait`로 DB가 준비될 때까지 기다린다. 그냥 `up -d`는 DB가 뜨기 전에 끝나서 Flyway가 먼저 붙다가 실패할 수 있다
- `.env.example`은 커밋, `.env`는 커밋 금지. 새 설정값이 생기면 `.env.example`에 키 이름 추가
- `.env`를 만드는 안내는 덮어쓰지 않게 `cp -n .env.example .env`로 쓴다
- `.gitignore`에 `.env`, `.env.*`(`!.env.example`), `logs/`, `*.log`, `.DS_Store`, `.idea`, `HELP.md`
- `.gitignore`는 이미 커밋된 파일에는 적용되지 않는다. 프로젝트를 만들면 **첫 커밋 전에** `.gitignore`부터 채운다. 이미 올라갔으면 `git rm -r --cached <경로>`로 추적만 끊는다

### README
- 명령어는 반드시 ```bash 코드 블록으로 감싼다. 일반 문단으로 쓰면 한 줄로 합쳐져서 복사가 안 된다

### Security
- csrf, formLogin, httpBasic 끄고 세션은 STATELESS
- CORS 허용 origin은 `app.cors.allowed-origins`(환경변수 `CORS_ALLOWED_ORIGINS`)
- 인증은 JWT(HS256) access token. `Authorization: Bearer <token>`으로 받고 `oauth2ResourceServer().jwt()`가 검증한다
  - 서명키 `JWT_SECRET`(32바이트 이상), 유효 시간 `JWT_ACCESS_TOKEN_VALIDITY`(기본 `PT1H`). dev는 Secret으로 주입
  - 서명·만료가 맞아도 요청마다 계정을 DB에서 다시 본다(`JwtUserAuthenticationConverter` → auth 도메인의 `TokenUserLookup` 구현). 비활성 계정이면 401, 권한은 토큰 클레임이 아니라 DB의 현재 `user_role`로 `ROLE_USER`/`ROLE_ADMIN`을 준다. 비활성화·역할 변경이 토큰 만료를 기다리지 않고 바로 먹게 하려는 것. USER = User1(검색), ADMIN = User2(검토·관리)
  - access token에 `ver`(발급 때 `refresh_version`) 클레임이 있고 DB 값과 다르면 401(#76). 막기·비밀번호 초기화로 버전이 오르면 다시 열어도 그 전 access token은 안 통함. `ver` 없는 예전 토큰은 0으로 봄. `app.auth.access-version-check-enabled`(`ACCESS_VERSION_CHECK_ENABLED`, 기본 true)로 끌 수 있음
  - global은 domain을 import하지 않는다. global에서 계정 정보가 필요하면 `TokenUserLookup`처럼 global에 인터페이스를 두고 domain에서 구현한다
  - 로그인·재발급·로그아웃 요청(`POST /api/v1/auth/login`, `/refresh`, `/logout`)에 붙은 Bearer 헤더는 읽지 않는다. 만료 토큰을 가진 채 부를 때 401이 나지 않게
- refresh token
  - JWT가 아니라 랜덤 문자열. Redis에 SHA-256 해시로만 저장하고 TTL = `JWT_REFRESH_TOKEN_VALIDITY`(기본 `P14D`)
  - dev Redis는 p2-3 Namespace 단일 인스턴스, `noeviction`(maxmemory 200mb). 메모리가 차면 쓰기가 실패해서 로그인도 막히니 Redis 키에는 예외 없이 TTL을 건다
  - `refresh_token` 쿠키로만 준다. HttpOnly, Secure, SameSite=Strict, Path=`/api/v1/auth`. body에는 넣지 않는다
  - `SESSION_REFRESH_COOKIE=true`(기본)이고 로그인 요청 `remember`가 false면 세션 쿠키(Max-Age 없음), 그 밖에는 `JWT_REFRESH_TOKEN_VALIDITY`(기본 14일)를 Max-Age로 씀(#36, #44). 재발급해도 처음 고른 방식을 이어간다. 상태 유지 토큰은 `auth:refresh:{hash}`, 세션 토큰은 `auth:refresh-session:{hash}`에 저장한다
  - 재발급마다 새 토큰으로 바꾸고 쓴 토큰은 폐기한다. 폐기된 토큰이 다시 오면 탈취로 보고 그 계정의 refresh token을 전부 폐기한다
  - 단, 교체 후 10초 안에 다시 온 건 401만 준다. 응답이 유실돼서 프론트가 같은 토큰으로 다시 부르는 경우까지 전체 폐기하지 않게
  - 재발급 때도 계정을 DB에서 다시 본다. 비활성 계정이면 401
  - 토큰마다 발급 때 계정의 `auth.app_user.refresh_version`을 같이 저장하고(`auth:refresh-version:{hash}`), 재발급 때 DB 값과 다르면 401(#47). 막기·비밀번호 초기화는 Redis 키를 지우지 않고 버전을 올려서 끊는다. Redis 쓰기 실패나 동시에 진행 중이던 로그인과 엇갈려도 예전 토큰이 살아나지 않게
  - 유예 뒤 재사용 감지: `REFRESH_VERSION_ENABLED=true`(기본)면 재사용된 토큰이 지금 버전일 때만 조건부 UPDATE로 버전 +1 (지난 버전 토큰이면 아무것도 안 해서 초기화 뒤 세션은 유지). false면 예전처럼 Redis의 그 계정 토큰을 전부 지움
  - 로그아웃은 그 요청의 refresh token만 폐기하고 쿠키를 지운다
  - 실패 code: 로그인 `AUTH4001`(아이디 없음·비번 틀림·비활성 모두 같음), 재발급 `AUTH4002`, 토큰 없음·만료·서명 오류·비활성 `AUTH4003`, 권한 없음 `AUTH4004`. 프론트는 `AUTH4003`이면 refresh 한 번 시도, `AUTH4002`면 로그아웃
- 경로 규칙은 `SecurityConfig` 한 곳에서 관리한다
  - 토큰 없이 허용: `POST /api/v1/auth/login`, `POST /api/v1/auth/refresh`, `POST /api/v1/auth/logout`, `/actuator/health/**`, `/actuator/info`, `/error`
  - Swagger(`/api/swagger-ui.html`, `/api/swagger-ui/**`, `/api/v3/api-docs/**`)도 토큰 없이 허용. `SWAGGER_ENABLED=true`일 때만 열리고 아니면 404. local은 `.env.example`, dev는 `k8s/configmap.yaml`에서 켬. dev ingress가 `/api`만 server로 보내서 `/api` 아래에 둠
  - `/api/v1/admin/**`은 ADMIN만. User2 전용 API는 이 경로 아래에 만든다
  - 그 외 전부 토큰 필요
- 계정은 `auth.app_user`. 회원가입 없이 관리자가 발급한다(`/api/v1/admin/users`, #47). 비밀번호는 BCrypt(`password_hash`)로만 저장
  - 자기 계정은 못 막고, 마지막 활성 ADMIN은 못 막는다. 막을 때는 활성 ADMIN 행을 `user_id` 순서로 먼저 잠그고(`SELECT ... FOR UPDATE`) 대상 행을 잠가서 두 관리자가 서로를 동시에 막아도 한 명은 남는다
- 계정을 지우지 않고 `is_active = false`로 막는다. 검토 이력(`assignee_id`, `actor_id`, `approved_by`)이 계정을 가리키기 때문
- 로그인 실패는 아이디 없음 / 비밀번호 틀림 / 비활성 모두 같은 401. 어느 쪽이 틀렸는지 응답에 넣지 않는다
  - 응답 시간도 맞춘다. 아이디가 없어도 더미 해시로 BCrypt 비교를 한 번 돌린다
  - BCrypt는 72바이트까지만 쓴다. 비밀번호는 바이트 기준으로 72를 넘으면 401, 글자 수 100을 넘으면 400
- 비밀번호, 토큰이 들어가는 DTO는 `toString()`을 재정의해서 마스킹한다
- 로그인 시도 제한(#36): 각 키의 첫 시도부터 15분 동안 같은 아이디 + IP 5번, 같은 아이디 20번(`LOGIN_ATTEMPT_*`). 한도를 다 썼으면 비밀번호 비교 전에 429 `AUTH4291`(비밀번호가 맞아도). Redis Lua 한 번으로 두 한도를 보고 통과한 요청만 센다. 로그인에 성공하면 두 횟수를 지운다. 키는 `auth:login-attempt:{sha256}`이라 아이디, IP 원문이 안 남는다
  - IP만으로는 막지 않는다. dev ingress가 교육장 IP 몇 개만 받아서 IP 하나에 사용자가 여럿이다
  - 접속 IP는 dev에서만 `X-Forwarded-For`로 본다(`application-dev.yml`의 `server.forward-headers-strategy: native`). local은 직접 붙는 주소
- 롤링 배포(파드 2개) 중에는 예전 버전과 새 버전이 같이 돈다. Redis 키 형식, 토큰 폐기 방식처럼 예전 버전이 읽어야 하는 걸 바꿀 때는 읽기를 먼저 배포하고 쓰기는 설정으로 꺼 둔 채 다음 배포에서 켠다(#41 → #45, #48 → #50 → #52)
  - 계정 관리 API(`ADMIN_ACCOUNT_MANAGEMENT_ENABLED`)는 따로 안 주면 `REFRESH_VERSION_ENABLED`를 따라간다. 처음부터 다시 켜는 환경(새 클러스터, 롤백 뒤)이면 세 번에 나눈다: 둘 다 false로 배포 → `REFRESH_VERSION_ENABLED=true`, `ADMIN_ACCOUNT_MANAGEMENT_ENABLED=false`를 명시해서 배포 → 다 바뀐 뒤 `ADMIN_ACCOUNT_MANAGEMENT_ENABLED=true`. 한 번에 켜면 꺼진 Pod의 Redis 삭제가 비밀번호 초기화 뒤 새 세션까지 지울 수 있음
- local 테스트 계정은 `db/seed/local`(repeatable 마이그레이션, local 프로필에서만)에 둔다. 실제 계정이나 dev 계정은 여기에 넣지 않는다
- dev 초기 관리자는 `AdminBootstrapRunner`가 만든다(#29). 활성 ADMIN이 0명일 때만 1개 생성하고, 있으면 재시작해도 안 건드린다(비밀번호 덮어쓰기 없음). 값은 `jeve-server-bootstrap-admin` Secret(`optional`)에서만 받고 `app-secrets`에 넣지 않는다

### 나중에 따로 이슈로 하는 것
JPA/Neo4j 트랜잭션 매니저 분리(Neo4j repository를 처음 만들 때), S3 클라이언트, CI
- 테스트 설정은 `src/test/resources/config/application.yml`: Redis DB 15(로컬 서버 키를 안 지우게), 커넥션 풀 3(설정이 다른 `@SpringBootTest`마다 컨텍스트가 따로 떠서 PostgreSQL 연결 수를 안 넘게)
- CI를 붙일 때: 테스트(`@SpringBootTest`)가 실제 PostgreSQL과 `.env` 값에 붙는다. CI에는 `.env`가 없으니 `JWT_SECRET`(32바이트 이상), `DB_*`, `NEO4J_*`, `REDIS_*`를 환경변수로 주입하고 PostgreSQL·Neo4j·Redis 서비스 컨테이너를 띄워야 테스트가 뜬다. 시드 계정 로그인 테스트는 `db/seed/local`이 돌아야 통과하니 CI도 `SPRING_PROFILES_ACTIVE=local`로 돌리거나 그 테스트에 프로필 조건을 건다


## 코드 규칙

- API 경로는 `/api/v1/{도메인}`으로 시작한다 (`/api/v1/auth/login`). ADMIN 전용은 `/api/v1/admin/**`
- 컨트롤러에는 Swagger용 `@Tag(name = "한글 이름")`, API마다 `@Operation(summary = "한글 요약")`을 붙인다. 실패 code는 `description`에 적는다
- API 응답은 `ApiResponse`(`global/response`)로 감싼다. `{isSuccess, code, message, result}` 네 필드, `result` 키는 항상 넣는다
  - 성공: `ApiResponse.onSuccess(dto)`, code `COMMON200`. 돌려줄 데이터가 없으면 `onSuccess(null)` → `"result": null` (204 대신 200)
  - 목록은 `result`에 배열을 바로 넣지 않고 DTO로 감싼다 (`{"documents": [...]}`). 비어 있으면 `null` 말고 `[]`
  - 응답 필드명은 도메인을 붙인다 (`userId`, `documentId`). `id`만 쓰지 않는다
- 에러는 `ApiException(ErrorStatus.XXX)`으로 던지고 `GlobalExceptionHandler`가 `ApiResponse.onFailure`로 바꾼다. `ResponseStatusException`은 쓰지 않는다
  - 에러 코드는 `global/exception/ErrorStatus`에 HTTP 상태, code(도메인 + 4자리, 예: `AUTH4001`), 메시지로 추가한다
  - Spring MVC 기본 예외(@Valid 실패, 없는 경로, 메서드 불일치)는 `COMMON400`/`COMMON404`/`COMMON405`, 처리 못 한 예외는 로그 남기고 `COMMON500`
  - Security 필터에서 막힌 401/403은 `GlobalExceptionHandler`까지 안 오고 `ApiSecurityErrorHandler`가 `AUTH4003`/`AUTH4004`로 응답한다
- 설정값은 `application-{local,dev}.yml` + 환경변수. 하드코딩 금지
- 스키마 변경은 Flyway(`db/migration/V{n}__설명.sql`)로만
  - dev RDS도 손으로 바꾸지 않는다. 손으로 바꾸면 Flyway 기록과 어긋나서 다음 배포가 막힌다
  - `talent_v2`는 팀원 실험 스키마라 마이그레이션에서도 건드리지 않는다
  - dev는 Flyway 없이 먼저 만들어진 스키마라 빈 DB와 다르다. 빈 DB 테스트만 통과한 마이그레이션이 dev에서 막힐 수 있으니(#24 → #27), PR 전에 dev 덤프 복구본 위에서 `dev` 프로필로 앱 기동(마이그레이션 → Hibernate validate → health UP)까지 확인한다
- Jev 호출은 `JudgeClient` 인터페이스 뒤에 둔다. Jev 접근이 늦어지면 대체 구현으로 먼저 잇고 나중에 바꾼다
- 내부 Python 서버 호출: 검색 에이전트(`search/client/SearchAgentClient`, `SEARCH_AGENT_BASE_URL`), 정규화 서버 검토 API(`review/client/NormalizationApiClient`, `NORMALIZATION_API_BASE_URL`)
  - 주소가 비어 있어도 서버는 뜨고 그 API만 `COMMON500`. 내부 토큰은 `X-Internal-Token`(`INTERNAL_API_TOKEN`)
  - 요청은 snake_case로 보내고 응답은 `CamelCaseKeys`(`global/support`)로 소문자 snake_case 키만 camelCase로 바꾼다. 데이터가 키인 객체(`signals`)는 안 바꾼다
  - 연결 실패, 타임아웃, 3xx, 성공 응답의 본문 없음·읽기 실패는 502(`SEARCH5021`, `REVIEW5021`)
  - 검색 에이전트 4xx·5xx: 본문이 비면 `SEARCH5021`. 있으면 `error` 키로 매핑. 키가 없거나 못 읽는데 상태가 502·503·504면 `SEARCH5021`, 모르는 키는 `COMMON500`
  - 정규화 서버 4xx·5xx: 오류 키가 없어서 상태로 매핑. 404 `REVIEW4041`, 409 `REVIEW4091`, 422 `REVIEW4001`, 502·503·504 `REVIEW5021`, 그 밖에는 `COMMON500`
  - 쿼리 값은 URI 변수로 바인딩한다(`{sessionId}`). 값의 `{`를 템플릿으로 읽지 않게
  - 요청, 응답 본문에 실명이 있어서 로그에 안 남긴다. 연결 실패 로그도 예외 메시지(요청 경로, 쿼리) 대신 원인 종류만
  - 사람을 기록하는 값(검토 결정의 `actor`)은 요청 본문이 아니라 로그인한 계정의 userId를 넣는다
- 확신도 기준값은 코드에 박지 않고 설정으로
- 새 기능에는 테스트를 최소 하나 붙인다


## 레포 정보 (협업)

- 남은 작업, 머지·적재 순서, 클러스터 작업 명령은 `docs/next-tasks.md`. 이어받으면 먼저 읽는다
- 테이블 구조, 관계, 마이그레이션 변경 이력은 `docs/erd.md`. 스키마를 바꾸는 PR은 이 문서와 `docs/erd-dbdiagram.sql`을 같이 고치고 `scripts/erd/build.sh`로 `docs/erd.dbml`을 다시 만든다 (SQL 파일이 마이그레이션 결과와 다르면 스크립트가 멈춤)

- 커밋 전 검사: `./gradlew build` (테스트가 로컬 PostgreSQL, Neo4j, Redis에 붙으니 `docker compose up -d --wait` 먼저). macOS에서 `JAVA_HOME`이 깨져 있으면 `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`
- `git status`에 `.idea/`, `*.iml`, `HELP.md`, `build/`가 섞여 있으면 빼고 커밋한다. 개인 계정 정보가 들어가고 팀원끼리 계속 충돌한다
- `main`에 push되면 `deploy.yml`이 돌아 바로 배포된다. 머지가 곧 배포
  - 배포 job은 self-hosted 러너(`runs-on: self-hosted`)에서 돈다. 배포가 queued로 멈춰 있으면 러너가 꺼져 있는지부터 확인한다
- `develop`은 더 쓰지 않는다. 브랜치는 `main`에서 따고 PR base도 `main`

## 협업 규칙 (JevE 레포 공통)

팀원 여러 명이 같이 쓰는 레포라 이슈, 브랜치, PR, 커밋이 그대로 협업 이력으로 남는다.
코드는 Claude가 같이 짜더라도 이슈, PR, 커밋은 팀원이 직접 템플릿을 채워 쓴 글처럼 보여야 한다.
이 섹션은 JevE 레포(jeve-server, jeve-client, jeve-jev, jeve-graphdb, jeve-agent)에 똑같이 들어 있다. 고칠 때는 다른 레포도 같이 맞춘다.

### 작업 순서

작업을 받으면 아래 순서대로 한다. 중간을 건너뛰지 않는다.

1. **이슈.** `gh issue list`로 관련 이슈가 있는지 본다. 없으면 템플릿대로 이슈부터 만든다
   - 라벨은 대응표대로, assignee는 `@me`
   - 큰 작업을 나눈 이슈면 상위 이슈의 sub-issue로 건다. 앞 이슈가 끝나야 할 수 있으면 blocked by로 건다
   - 오타, 문서 한 줄 같은 작은 수정도 이슈를 만든다. Chore나 Docs로 짧게 쓰면 된다
2. **브랜치.** `main`을 최신으로 받고 그 위에서 판다
   ```bash
   git switch main && git pull origin main
   git switch -c feat/#12-profile-extraction
   ```
3. **커밋.** 작게 나눠 커밋한다. 커밋 전에 이 레포의 검사 명령이 통과하는지, `git status`에 `.env`, IDE 설정, 빌드 결과물이 섞여 있지 않은지 본다. `git add .` 대신 파일을 지정해서 add한다
4. **PR.** push하고 base `main`으로 연다
   - 제목은 이슈 제목과 같게(`[타입] 핵심 변경 요약`), 라벨은 이슈와 같게, assignee는 `@me`
   - PR 제목이 곧 머지 커밋 제목이 되므로 `(#이슈번호)`를 넣지 않는다 (머지 시 `(#PR번호)`가 자동으로 붙어 중복 방지). GitHub 상단바에서 한눈에 읽히도록 45자 이내, `~추가`/`~수정`/`~제거`/`~제한` 같은 명사형으로 끝맺는다
   - Development 연결은 본문 `- close #번호`로 한다. 이슈의 할 일을 일부만 하면 `- #번호`로 링크만 걸고 이슈는 열어둔다
   - Reviewer는 내가 직접 지정한다. Claude는 넣지 않는다. Checklist의 Reviewer 항목도 내가 지정한 뒤에 체크한다
5. **멈춤.** PR 링크를 알려주고 멈춘다
6. **리뷰 반영.** 리뷰가 오면 새 커밋으로 반영하고 push한다(force push 금지). 항목마다 답글을 남긴 뒤 재리뷰를 요청한다
   - Pn 규칙: P1, P2는 반드시 반영. P3~P5는 판단해서 반영 여부를 답글로 남긴다
   - 답글 형식: `- P3 토큰 유효시간 검증: 반영 (b7b672d)` / `- P5 UserRole 위치: 그대로 둠. 다른 도메인에서 쓰게 되면 옮김`
7. **머지.** 내가 하라고 할 때만 한다. 방식은 **Merge commit**(squash, rebase 안 씀)
   - 머지 커밋 제목은 `[타입] 핵심 변경 요약 (#PR번호)` 형식으로 한다 (레포 기본 설정 `PR_TITLE` + `BLANK`와 동일)
   - 머지 커밋 본문은 기본으로 비운다 (PR 본문·체크리스트·CodeRabbit 주석을 복사하지 않음). 변경 축이 여러 개라 부연이 필요할 때만 핵심 1~3줄을 개조식으로 적는다
   - CLI 머지: `gh pr merge <PR번호> --merge --subject "<PR 제목> (#<PR번호>)" --body ""`
   - `main`에 push되면 배포가 도는 레포가 있다(레포 정보 참고). 그 레포는 머지가 곧 배포다
8. **정리.** 머지 후 연결한 이슈가 닫혔는지 확인한다. `main`으로 옮겨 pull한다. 원격, 로컬 브랜치 삭제는 물어보고 한다

본문은 임시 파일에 쓰고 `--body-file`로 넘긴다.

```bash
gh issue create --title "[Feat] 프로필 항목 추출 API" --label ":sparkles: Feature" --assignee @me --body-file /tmp/issue.md
gh pr create --base main --title "[Feat] 프로필 항목 추출 API" --label ":sparkles: Feature" --assignee @me --body-file /tmp/pr.md
```

급한 수정(배포된 기능이 깨졌을 때)도 이슈 → 브랜치 → PR을 거친다. 리뷰를 기다리기 어려우면 나한테 먼저 물어보고, 머지 뒤에라도 리뷰를 받는다.

### Claude Action (GitHub에서 `@claude`로 부를 때)

- 이 파일의 규칙이 Action 기본 지침보다 우선한다. 특히 커밋, PR, 코멘트에 `Co-authored-by`, `Generated with Claude Code` 같은 서명을 넣지 않는다
- Action이 자동으로 만드는 `claude/issue-<번호>-<날짜>` 브랜치는 예외로 그대로 쓴다. 커밋 메시지는 이 파일의 형식을 따른다
- Action은 PR을 직접 만들지 못하고 compare 링크만 준다. PR은 사람이 그 링크로 열고, 제목, 라벨, assignee, Development는 작업 순서 4번대로 채운다

### 브랜치

| 브랜치                      | 용도                                               |
| --------------------------- | -------------------------------------------------- |
| `main`                      | 기본 브랜치. 모든 PR의 base. 직접 push 하지 않는다 |
| `<type>/#<이슈번호>-<설명>` | 작업 브랜치. 이슈 하나에 브랜치 하나               |

- type은 대응표의 브랜치 칸을 따른다. 설명은 영문 소문자 kebab-case. 예: `feat/#12-profile-extraction`, `fix/#20-threshold-boundary`
- 브랜치 이름의 `#`은 쉘에서 따옴표로 감싼다(`git push -u origin "feat/#12-profile-extraction"`). URL에서는 `%23`으로 쓴다
- 이 규칙 전에 만든 브랜치(`feat/16-...`, `Feat/3-...`, `Feat-13-...`)는 이름을 바꾸지 않고 그대로 쓴다
- 진행 중인 큰 작업 브랜치에 하위 PR을 모으는 경우(`Feat/3-fastApiServer`처럼)만 그 브랜치를 base로 쓰고, 다 끝나면 그 브랜치를 `main`으로 PR 한다

### 이슈 템플릿, 라벨, 브랜치 대응표

`.github/ISSUE_TEMPLATE`에 있는 템플릿만 쓴다. 새 템플릿이나 라벨은 만들지 않는다.

| 작업               | 이슈 템플릿  | 제목          | 라벨                   | 브랜치                | 주로 쓰는 커밋 |
| ------------------ | ------------ | ------------- | ---------------------- | --------------------- | -------------- |
| 기능               | ✨ Feature   | `[Feat] `     | `:sparkles: Feature`   | `feat/#번호-설명`     | feat           |
| 버그               | 🐛 Fix / Bug | `[Fix/Bug] `  | `:bug: Bug`            | `fix/#번호-설명`      | fix            |
| 리팩토링, 성능     | ♻️ Refactor  | `[Refactor] ` | `:recycle: Refactor`   | `refactor/#번호-설명` | refactor, perf |
| 설정, 빌드, 포맷팅 | 🧹 Chore     | `[Chore] `    | `:broom: Chore`, `D-3` | `chore/#번호-설명`    | chore, style   |
| 테스트             | ✅ Test      | `[Test] `     | `:pencil2: Test`       | `test/#번호-설명`     | chore          |
| 문서               | 📝 Docs      | `[Docs] `     | `:memo: Docs`          | `docs/#번호-설명`     | docs           |

- `D-0`~`D-3`은 리뷰 기한 라벨이다 (`D-3` = 3일 안에 리뷰 완료). Chore 템플릿에 `D-3`이 기본으로 들어 있다. `gh`로 넘길 때는 `--label ":broom: Chore" --label "D-3"`처럼 따로 준다
- Chore 템플릿 기본 제목은 `[Chore]`(공백 없음)이라 뒤에 공백을 넣고 쓴다
- 라벨이 레포에 없다고 나오면 만들지 말고 알려준다
- `claude-review` 라벨은 붙이지 않는다. 붙이면 Claude 리뷰 Action이 돌아가니 내가 요청할 때만

### 템플릿 채우는 법

템플릿의 헤더와 `---` 구분선은 그대로 둔다. 헤더 아래 안내 문구, `>` 인용 설명, `(여기에 ~ 작성해주세요.)` 괄호 문구는 지우고 그 자리에 내용을 쓴다.
선택 항목인데 쓸 게 없으면 헤더째 지운다. "없음", "-"만 남겨두지 않는다.

| 템플릿       | 헤더                                                                                                                        |
| ------------ | --------------------------------------------------------------------------------------------------------------------------- |
| ✨ Feature   | `### ✅ 해결하고자 하는 것` / `### 🔗 관련된 것` / `### 작업 내용`                                                          |
| 🐛 Fix / Bug | `### 🧨 발생 원인 (추정)` / `### 🧪 발생 상황` / `### 기타 참고사항`                                                        |
| ♻️ Refactor  | `### 📝 리팩토링 이유` / `### 작업 내용`                                                                                    |
| 🧹 Chore     | `### 작업 내용` (2~3줄로 짧게)                                                                                              |
| ✅ Test      | `### 🔍 테스트 대상` / `### 작업 내용`                                                                                      |
| 📝 Docs      | `### 📄 문서화 대상` / `### 작업 내용`                                                                                      |
| PR           | `## #️⃣ Related Issues` / `## 🧑‍💻 작업 내용` / `## 💾 작업 결과 (선택)` / `## 💬 리뷰 시 요청사항 (선택)` / `## 📝 Checklist` |

Feature 예시

```markdown
### ✅ 해결하고자 하는 것

프로필 자유기술에서 프로젝트명, 고객사, 역할, 기술, 기간을 뽑아야 정규화 단계로 넘길 수 있음.
일단 가상 프로필 5개 기준으로 돌아가게 만들고 정확도는 정답 세트 나오면 확인 예정.

---

### 🔗 관련된 것

- ERD(JevE_ERD_NoAward.ver_1118) profile_history 테이블
- #3 로컬 개발 환경 구성

---

### 작업 내용

- [ ] 추출 결과 DTO 정의 (ExtractedProfileItem)
- [ ] 가상 프로필 5개로 테스트
```

PR 예시

```markdown
## #️⃣ Related Issues

- close #20

## 🧑‍💻 작업 내용

- 확신도 기준값을 설정으로 뺌 (auto-accept 0.85)
- 경계값 비교를 `>=`로 바꿔서 0.85인 판정도 자동 반영되도록 수정
- 경계값 테스트 3개 추가

## 💬 리뷰 시 요청사항 (선택)

기준값은 구간별 정답률 다시 재보고 정할 예정이라 일단 이대로 두려고 하는데 의견 부탁드려요.

## 📝 Checklist

- [ ] Reviewer를 추가했나요?
- [x] Convention을 준수했나요?
```

- 작업 결과(선택)는 스크린샷이나 응답 예시가 있을 때만 남긴다
- Checklist는 실제로 한 것만 체크한다
- 이슈 번호는 기억에 의존하지 말고 `gh issue list`로 확인한다. 브랜치명, 커밋의 `(#번호)`도 같은 번호

### 커밋

형식: `타입: 한글 요약 (#이슈번호)`. 예: `feat: 프로필 항목 추출 서비스 추가 (#12)`

| 타입        | 언제                                                                   |
| ----------- | ---------------------------------------------------------------------- |
| `feat:`     | 새 기능. 기존 코드에 새로운 동작이 생긴 경우 (`feature:` 말고 `feat:`) |
| `fix:`      | 버그 수정                                                              |
| `style:`    | 포맷팅 등 동작에 영향 없는 변경                                        |
| `refactor:` | 기능 변화 없이 구조만 바꿈                                             |
| `chore:`    | 빌드, 설정, 기타 자잘한 작업. 테스트만 따로 추가할 때도                |
| `docs:`     | 문서 수정                                                              |
| `perf:`     | 성능 개선                                                              |
| `design:`   | UI 디자인                                                              |

- 한 줄 요약만 쓴다. 이유가 꼭 필요할 때만 본문 1~2줄
- 커밋 하나에 변경 하나. "여러 기능 추가 및 수정" 같은 커밋은 만들지 않는다
- 테스트를 기능과 같이 짰으면 그 기능 커밋에 넣는다
- 일반 커밋은 위 `타입: 요약 (#이슈번호)` 형식을 유지하고, PR 머지 커밋은 작업 순서 7번(`[타입] 핵심 변경 요약 (#PR번호)`)을 따른다

### 글 쓰는 말투

AI가 쓴 티가 나면 안 된다. 이슈, PR, 커밋, 리뷰 답글 전부에 적용한다.

이렇게 쓴다

- 팀원한테 슬랙으로 설명하듯 짧게. 개조식 위주
- 끝맺음은 `~함`, `~추가`, `~수정`, `~예정`, `~확인 필요`. 리뷰 요청처럼 부탁하는 부분만 `~요`, `~습니다`체
- 왜 했는지를 실제 상황, 파일명, 클래스명, 데이터 예시로 구체적으로
- 안 한 것, 애매한 것, 나중에 할 것도 솔직하게 ("경계값 테스트는 아직 안 함")
- 분량은 작업 크기에 맞춘다

이렇게 쓰지 않는다

- 템플릿 헤더 말고 본문 안에 이모지
- "이 PR은 ~을 목표로 합니다", "~을 통해 ~을 개선했습니다" 같은 보고서 말투
- "효율적인", "강력한", "체계적으로", "원활한", "견고한" 같은 꾸밈말
- 굵은 글씨 남발, 템플릿에 없는 헤더 추가, 3단 이상 중첩 목록
- diff 보면 아는 내용을 파일마다 한 줄씩 다시 나열
- 마지막에 "요약하면", "결론적으로" 정리 문단
- AI 서명이나 생성 표시 (`Generated with Claude Code`, `Co-Authored-By: Claude` 등)

### 지켜야 할 것

- `main`에 직접 push 하지 않는다
- 이슈 없이 코드를 작성하지 않는다. 한 PR은 한 이슈만. 범위 밖 수정이 보이면 새 이슈로 따로 제안한다
- `.env`, API 키, AWS 자격증명, 실제 인물 프로필은 커밋하지 않는다. 새 설정값은 `.env.example`에 키 이름만
- AWS 계정 ID, role ARN, 클러스터 정보를 코드나 문서에 새로 복사하지 않는다. 필요하면 Secret이나 워크플로우 변수로 받는다
- 토큰, 비밀번호, 개인정보를 로그, 에러 메시지, 스크린샷, 이슈·PR 본문에 남기지 않는다
- IDE 설정(`.idea/`, `.vscode/`), 빌드 결과물은 커밋하지 않는다
- force push, `reset --hard`, 브랜치 삭제는 먼저 물어본다
- `.github/workflows`의 Claude Action 설정은 건드리지 않는다

### 먼저 물어볼 것

- 같은 실체로 볼지 애매한 기준 (같은 고객사의 단계별 사업, 그룹사와 계열사)
- ERD, 테이블 구조 변경
- 외부 API 키가 필요하거나 비용이 드는 작업
- 이슈 범위를 넘어가는 리팩토링
- 새 의존성 추가. lock 파일은 의도한 변경만 커밋한다
- 로그인, 토큰 저장, 권한 흐름 변경
- 배포 설정 변경: `.github/workflows`(ci, deploy 포함), `Dockerfile`, `.dockerignore`, `k8s/`, nginx 설정
