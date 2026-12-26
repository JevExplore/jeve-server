<h1 align="center">jeve-server</h1>

<p align="center">
  <a href="https://github.com/JevExplore/jeve-server/actions/workflows/ci.yml"><img src="https://github.com/JevExplore/jeve-server/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI" height="20"></a>
  <a href="https://github.com/JevExplore/jeve-server/actions/workflows/deploy.yml"><img src="https://github.com/JevExplore/jeve-server/actions/workflows/deploy.yml/badge.svg?branch=main" alt="Deploy" height="20"></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Java%2021-ED8B00?style=flat&amp;logoColor=white&amp;logo=openjdk" alt="Java 21" height="20">
  <img src="https://img.shields.io/badge/Spring%20Boot%204.1-6DB33F?style=flat&amp;logoColor=white&amp;logo=springboot" alt="Spring Boot 4.1" height="20">
  <img src="https://img.shields.io/badge/Spring%20Security-6DB33F?style=flat&amp;logoColor=white&amp;logo=springsecurity" alt="Spring Security" height="20">
  <img src="https://img.shields.io/badge/Flyway-CC0200?style=flat&amp;logoColor=white&amp;logo=flyway" alt="Flyway" height="20">
  <br>
  <img src="https://img.shields.io/badge/PostgreSQL%2018-4169E1?style=flat&amp;logoColor=white&amp;logo=postgresql" alt="PostgreSQL 18" height="20">
  <img src="https://img.shields.io/badge/Redis%207.2-FF4438?style=flat&amp;logoColor=white&amp;logo=redis" alt="Redis 7.2" height="20">
  <img src="https://img.shields.io/badge/Amazon%20EKS-FF9900?style=flat&amp;logoColor=white&amp;logo=amazoneks" alt="Amazon EKS" height="20">
  <img src="https://img.shields.io/badge/GitHub%20Actions-2088FF?style=flat&amp;logoColor=white&amp;logo=githubactions" alt="GitHub Actions" height="20">
</p>

JevE 인재 검색 서비스의 API 서버입니다. 로그인과 권한, 마스터·별칭 사전 같은 기준 정보, 검색 질문 기록을 직접 관리하고, 검색과 정규화 검토 요청은 Python 서버로 중계합니다. 화면이 부르는 API는 모두 이 서버의 `/api/v1` 아래에 있습니다.

JevE는 엔티티 정규화 Agent와 관계형 인재 지식 그래프를 결정 모델(Jev) 기반으로 만든 서비스입니다. 자유롭게 적은 프로젝트 이력을 회사 표준 코드로 정규화하고, 그 결과로 만든 인재 지식 그래프에서 "신한은행 프로젝트에서 PM 해본 사람"처럼 문장으로 사람을 찾습니다.

[전체 구성](#전체-구성) · [하는 일](#하는-일) · [인증](#인증) · [검색 중계와 기록](#검색-중계와-기록) · [기준 정보](#기준-정보) · [배포](#배포) · [실행](#실행)

## 전체 구성

<p align="center">
  <img src="assets/readme/architecture.png" alt="JevE 전체 기술 아키텍처" width="1120">
</p>

사용자 요청은 Ingress에서 화면(`/`)과 이 서버(`/api`)로 나뉩니다. 검색 에이전트와 정규화 API는 Python 서버라 밖에 열지 않고, 이 서버만 내부 토큰(`X-Internal-Token`)을 붙여 부릅니다. 마스터·사전·확정 이력의 원본은 RDS 하나이고, Neo4j는 RDS에서 만든 파생본입니다.

<div align="center">

| 저장소 | 맡은 일 | 기술 |
|:---:|:---:|:---:|
| [jeve-client](https://github.com/JevExplore/jeve-client) | 검색 화면, 관리자 화면, 관계 그래프 | React 19, TypeScript, Vite |
| **jeve-server** | 로그인·권한, 기준 정보, 검색·검토 중계, 질문 기록 | Spring Boot 4.1, Java 21 |
| [jeve-jev](https://github.com/JevExplore/jeve-jev) | 프로필 이력 정규화 워커, 검토 API | FastAPI, Python 3.12 |
| [jeve-graphdb](https://github.com/JevExplore/jeve-graphdb) | Neo4j 그래프 적재, 검색 에이전트 | FastAPI, Python 3.11, Neo4j 5.26 |
| [jeve-agent](https://github.com/JevExplore/jeve-agent) | 비교 실험 (Hybrid RAG, Structured Outputs) | FastAPI, pgvector |

</div>

## 하는 일

<div align="center">

| 영역 | API | 처리 |
|:---:|:---:|:---:|
| 인증 | `/api/v1/auth/login`, `/refresh`, `/logout`, `/api/v1/me` | JWT 발급, refresh token 회전, 로그인 시도 제한 |
| 계정 (ADMIN) | `/api/v1/admin/users` | 계정 생성, 막기, 비밀번호 초기화 |
| 검색 | `/api/v1/search/questions`, `/refine`, `/examples` | 질문과 버튼을 검색 에이전트로 중계하고 질문 기록 저장. 예시 질문 |
| 질문 기록 | `/api/v1/search/histories` | 기록 목록, 이름 바꾸기, 고정, 숨기기, 결과 다시 열기 |
| 그래프·인물 | `/api/v1/graph/*`, `/api/v1/people/{personId}`, `/similar`, `/api/v1/people/compare` | 이웃 노드 펼치기, 필터 조회, 인물 상세, 비슷한 인재, 여러 인물 비교 |
| 마스터 (ADMIN) | `/api/v1/admin/masters` | 고객사·프로젝트·기술·사업 묶음 조회와 추가 |
| 별칭 사전 (ADMIN) | `/api/v1/admin/dictionary` | 별칭 조회, 추가, 비활성화 |
| 검토 (ADMIN) | `/api/v1/admin/reviews`, `/dashboard/summary`, `/changes` | 정규화 API로 중계. 검토 카드, 관리자 홈, 처리 내역 |

</div>

모든 응답은 `{isSuccess, code, message, result}` 한 가지 형식입니다. 요청별 세부 동작과 오류 코드는 [API 가이드](docs/api-guide.md)에, 표 구조는 [ERD](docs/erd.md)에 있습니다. 지금까지 만든 것과 다음에 할 일은 [인수인계 문서](docs/handover.md)에 정리했습니다.

## 인증

User1(검색 담당자)은 `USER`, User2(데이터 관리자)는 `ADMIN` 계정을 씁니다. 회원가입은 없고 관리자가 계정을 만듭니다. `/api/v1/admin/**`은 `ADMIN`만 부를 수 있습니다.

access token은 응답 본문으로, refresh token은 HttpOnly 쿠키로 내려줍니다. 화면은 access token을 메모리에만 두고, 새로고침하면 쿠키로 다시 받습니다. refresh token은 한 번 쓰면 바로 폐기하고 새로 발급합니다. 폐기된 토큰이 다시 오면 탈취로 보고 그 계정의 refresh token을 모두 무효로 만듭니다.

같은 아이디와 IP로 15분 안에 5번, IP와 상관없이 같은 아이디로 20번 넘게 틀리면 비밀번호가 맞아도 막습니다. 시도 횟수와 refresh token은 로그인 전용 Redis에 두고, 모든 키에 TTL을 붙입니다.

## 검색 중계와 기록

질문은 검색 에이전트(`jeve-graphdb`)로 넘기고, 받은 응답은 화면 규칙(camelCase)으로 바꿔 돌려줍니다. 검색이 끝나면 질문과 단계별 조회 쿼리를 RDS `search.query_history`에 남깁니다. 이어 묻기는 세션 ID만 주고받고, 서버가 세션과 기록의 연결을 검색 기록 Redis에서 찾습니다(24시간). 단계마다 어느 질문에서 이어졌는지도 남겨서, 지난 질문으로 돌아가 다르게 물으면 거기서 갈라진 단계로 저장합니다.

기록을 다시 열면 저장해 둔 쿼리로 에이전트가 지금 그래프에서 결과를 다시 만듭니다. 기록 저장이 실패해도 검색 결과는 그대로 돌려줍니다.

검색 기록 Redis는 로그인 Redis와 따로 둡니다. 로그인 Redis는 키를 지우지 않는 설정(noeviction)이라, 검색 키가 메모리를 채우면 로그인까지 막히기 때문입니다.

## 기준 정보

마스터(`master.*`)와 별칭 사전(`dictionary.*`)의 원본은 RDS 하나입니다. 관리자가 마스터를 추가하면 요청과 승인 없이 바로 반영하고, 같은 트랜잭션에서 `master.change_log`에 기록합니다. 정규화 워커는 이 기록을 보고 마스터를 다시 읽은 뒤, 해당 갈래의 검토 대기 카드를 다시 판정합니다.

코드는 종류별 다음 번호로 서버가 매깁니다(`C`·`P`·`S`·`B` + 4자리). 두 관리자가 같은 이름을 동시에 추가해도 한 건만 저장되도록 종류별 트랜잭션 자문 잠금을 겁니다. 이름이나 활성 별칭이 이미 있으면 409와 함께 겹친 마스터를 알려줍니다.

사전은 행을 고치지 않고 규칙마다 새 revision을 쌓습니다. 별칭을 추가하거나 막으면 그 표기와 관련된 이력만 다시 판정합니다.

<div align="center">

| 스키마 | 내용 |
|:---:|:---:|
| `auth` | 계정 |
| `master`, `dictionary` | 표준 목록, 별칭 사전과 변경 이력 |
| `identity`, `source`, `work`, `final` | 인물, 원천 문서, 판정 결과, 확정 참여와 프로필 요약 |
| `ops` | 그래프 반영 대기열(outbox), 재판정 작업 |
| `search` | 질문 기록 |

</div>

표는 Flyway(V1~V12)가 서버 기동 때 만듭니다.

## 배포

<p align="center">
  <img src="assets/readme/cicd.png" alt="CI/CD 흐름" width="1120">
</p>

PR마다, 그리고 `main`에 머지된 뒤에 `ci.yml`이 `./gradlew test`를 돌립니다. 배포는 `deploy.yml`이 self-hosted runner에서 이미지를 빌드해 ECR에 올린 뒤 EKS `p2-3`에 올리는 방식입니다. 프로젝트 기간에는 `main`에 머지될 때마다 돌았고, 지금은 수동 실행만 남겨 뒀습니다. AWS 권한은 OIDC 임시 권한으로 받고, 이미지 태그는 `<서비스>-<커밋>-<run>-<시도>`라 덮어쓰지 않습니다.

서버는 2개 Pod로 띄우고 `maxUnavailable 0`으로 굴려서, 새 Pod가 준비될 때까지 이전 Pod가 요청을 받습니다.

## 실행

Java 21과 Docker가 필요합니다.

```bash
cp -n .env.example .env      # .env가 이미 있으면 덮어쓰지 않음
docker compose up -d --wait  # PostgreSQL 18, Redis 7.2
./gradlew bootRun
```

- 헬스체크: http://localhost:8080/actuator/health
- Swagger: http://localhost:8080/api/swagger-ui.html (`SWAGGER_ENABLED=true`일 때)
- local 프로필에는 테스트 계정 `user`, `admin`이 들어갑니다. 비밀번호는 [API 가이드](docs/api-guide.md#로그인-로컬)에 있습니다
- 테스트도 로컬 DB에 붙으므로 `docker compose up -d --wait` 뒤에 `./gradlew build`를 실행합니다

<div align="center">

| 위치 | 내용 |
|:---:|:---:|
| `domain/auth` | 로그인, 토큰, 계정 관리 |
| `domain/search` | 검색 중계, 질문 기록, 그래프·인물 조회 |
| `domain/master`, `domain/dictionary` | 마스터, 별칭 사전 |
| `domain/review`, `domain/normalization` | 정규화 API 중계 (검토, 관리자 홈, 처리 내역) |
| `global` | 보안 설정, 공통 응답, 예외 처리 |
| `k8s/` | Deployment, Service, ConfigMap, 검색 기록 Redis |

</div>

## 팀

<div align="center">

| 이름 | 역할 | 담당 |
|:---:|:---:|:---:|
| 김영환 | PM, AI/Data | 작업 조율, 가상 데이터 생성, 정규화 파이프라인 |
| 문준석 | TL, Infra | 시스템 아키텍처 설계, 클라우드 인프라 구성 |
| 박세현 | AI/Data, BE | 인재 검색 파이프라인 설계와 구현 |
| 손기훈 | FE, BE, Data | 프로젝트 기반 설계, 정규화, 화면 구상과 설계 |
| 황윤희 | AI/Data, BE | Neo4j 모델링과 적재, 그래프 탐색 기반 질의 처리 |

</div>

2026.11.02 ~ 2026.12.18
