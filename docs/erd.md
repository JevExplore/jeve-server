# ERD (RDS PostgreSQL)

Flyway V1~V12를 빈 DB에 순서대로 적용한 스키마입니다. 테이블 30개, 뷰 2개.

- 구조의 원본은 Flyway SQL이고 이 문서는 읽기용 정리. 둘이 다르면 SQL이 맞음
- 그림으로 보려면 `docs/erd.dbml`을 dbdiagram.io 에디터에 그대로 붙여 넣음 (아래 "논리 묶음"별로 묶여 보임). 같은 내용의 SQL(`docs/erd-dbdiagram.sql`)은 에디터에 붙이면 문법 오류가 나고 Import → PostgreSQL로만 들어감. 둘 다 칸·PK·UNIQUE·FK는 마이그레이션 결과와 같고, CHECK는 Note로 옮김. 뷰와 인덱스는 없음. `erd.dbml`은 `scripts/erd/build.sh`가 만듦
- 스키마를 바꾸는 PR은 이 문서도 같이 고침 (아래 "바꿀 때")
- `talent_v2`는 팀원 실험 스키마, `jev_api`는 정규화 서버(`jeve-jev`)가 기동 시 자체 관리하는 작업 큐·검토 카드용 런타임 스키마라 Flyway 마이그레이션에서 건드리지 않음

## 지금 누가 어떤 테이블을 쓰나

| 스키마 | 테이블 | 지금 쓰는 곳 |
|---|---|---|
| `auth` | `app_user` | server. 로그인, 계정 관리 (JPA `AppUser`) |
| `search` | `query_history` | server. 질문 기록 (#82, JDBC `QuestionHistoryRepository`) |
| `master` | 6개 | server·jev 모두 읽기 (마스터 조회, 고객사 필터, 정규화 마스터 로드). 정해진 원본 적재는 `docs/next-tasks.md` 3절 |
| `dictionary` | `rule_version`, `catalog` | server는 읽기(별칭 수·사전 조회 #107), jev는 읽기·쓰기(별칭 등록·`catalog.revision` +1) |
| `identity` | `person` | server는 읽기(`personName`), jev는 upsert(기존 실명·입사일 보존) |
| `source`, `work`, `final`, `ops` | 나머지 | jev(`main`, #48)가 공용 RDS에 직접 동기화 (`JEVE_SYNC_FINAL_RDS` 스위치로 초기 `final.*` 보호) |
| `jev_api` (Flyway 밖) | 8개 | jev 전용 작업 큐·검토 카드·호환용 outbox 런타임 스키마 (`app/db.py`가 자체 관리) |

- 마스터·사전은 RDS가 유일한 원본 (`docs/api-guide.md` "마스터·별칭 사전 저장 원칙", `docs/next-tasks.md` 3절)
- 사람을 가리키는 칸 중 `work.review_task.assignee_id`, `answered_by`, `work.decision_log.actor_id`, `final.approval.approved_by`, `master.change_log.requested_by`, `changed_by`는 `auth.app_user.user_id` 값을 넣지만 FK는 없음. 계정을 지우지 않고 `is_active=false`로 막는 이유

## 흐름

```text
S3 원본 → source.document / source.row (원본 한 줄, 판 번호 source_revision)
        → work.career (줄마다 정규화 상태) → work.norm_item (갈래·항목별 판정, 후보 master ID)
        → 확신도 높음: 자동 확정 / 낮음: work.review_task (User2 검토 카드) → work.decision_log
        → final.approval (승인 스냅샷) → final.participation + participation_segment (확정 참여)
        → ops.outbox → Neo4j
사전·마스터·원본이 바뀌면 ops.refresh_job / refresh_target 으로 다시 판정
```

## 논리 묶음

한 DB 안에서 스키마로 나눔. `docs/erd.dbml`의 `TableGroup`이 이 묶음이라 dbdiagram에서 묶음별로 보임. 스키마 이름과 묶음이 다른 곳은 `ops.refresh_*`(작업 쪽)뿐

| 묶음 | 테이블 | 다른 묶음과 |
|---|---|---|
| ① 로그인 (`login`) | `auth.app_user`, `search.query_history` | FK 없음. 다른 묶음의 사람 칸은 user_id 값만 가짐 (위) |
| ② 원천, 정규화 전 (`raw_source`) | `identity.person`, `source.*` | 다른 묶음이 참조만 함 |
| ③ 기준 데이터 (`reference`) | `master.*`, `dictionary.*` | ④·⑤가 참조. 거꾸로 ④를 가리키는 FK 2개 (아래) |
| ④ 정규화 작업 (`normalize_work`) | `work.*`, `ops.refresh_job`, `ops.refresh_target` | ②(어느 원천 줄), ③(어느 마스터·규칙) |
| ⑤ 확정, 정규화 후 (`final_result`) | `final.*` | ④(승인한 판), ③, ② |
| ⑥ 내보내기 (`export`) | `ops.outbox` | ②(`person_id`) |

- 흐름은 ② → ④ → ⑤ → ⑥ 한 방향, ③은 옆에서 참조됨
- 물리 분리는 안 함: outbox는 확정 결과와 같은 트랜잭션에 써야 결과만 저장되고 이벤트가 빠지는 일이 없음. 로그인은 이미 FK가 없어서 DB를 나눠도 지금 얻는 게 적음. 여러 서비스가 RDS에 쓰기 시작하면(jev가 SQLite에서 옮길 때) 묶음별 DB 계정·권한을 나누는 걸 검토
- 거꾸로 가는 FK를 남긴 이유 (2026-12-01 결정): `dictionary.rule_version.evidence_decision_id` → `work.decision_log`(이 별칭이 생긴 근거 판정), `master.change_log.task_id` → `work.review_task`(변경 요청이 나온 검토 카드), `ops.outbox.person_id` → `identity.person`. server와 jev가 같이 쓰게 될 DB라 앱마다 검사하는 것보다 DB가 막는 게 확실함. 셋 다 NULL 허용이거나 참조 대상이 먼저 생겨서 넣는 순서가 막히지 않음 (시드 사전은 근거 판정 없이 NULL)
- 대신 사전을 지우고 다시 넣을 때는 `work.decision_log`가 가리키는 `rule_version`, `rule_version`이 가리키는 판정이 남아 있는지 먼저 봄 (FK가 지우기를 막음)

## 관계도

mermaid라 GitHub에서 그림으로 보임. 이름의 `.`은 `_`로 바꿈. 컬럼은 키만.

### 원천 → 판정 → 확정 → 그래프

```mermaid
erDiagram
    source_document ||--o{ source_row : "source_id"
    identity_person ||--o{ source_row : "person_id"
    source_row ||--o| work_career : "row_id, source_revision"
    work_career ||--o{ work_norm_item : "row_id, source_revision"
    work_career ||--o{ work_review_task : "row_id, source_revision"
    work_review_task ||--o{ work_review_task_item : "task_id"
    work_norm_item ||--o{ work_review_task_item : "item_id"
    work_norm_item ||--o{ work_decision_log : "item_id"
    work_review_task |o--o{ work_decision_log : "task_id"
    work_career ||--o{ final_approval : "row_id, source_revision"
    final_approval ||--o| final_participation_segment : "approval_id, row_id"
    final_participation ||--|{ final_participation_segment : "participation_id"
    final_participation_segment ||--o{ final_segment_role : "row_id"
    final_participation_segment ||--o{ final_segment_tech : "row_id"
    identity_person ||--o{ final_participation : "person_id"
    identity_person ||--o{ final_person_tech : "person_id"
    identity_person ||--o{ ops_outbox : "person_id"
    ops_refresh_job ||--o{ ops_refresh_target : "job_id"
    work_career ||--o{ ops_refresh_target : "row_id, expected_source_revision"
```

### 마스터·사전 참조

```mermaid
erDiagram
    master_domain ||--o{ master_client : "domain_id"
    master_client ||--o{ master_program : "client_id"
    master_client ||--o{ master_project : "client_id"
    master_domain ||--o{ master_project : "domain_id"
    master_program |o--o{ master_project : "program_id"
    dictionary_rule ||--o{ dictionary_rule_version : "rule_id"
    master_project |o--o{ dictionary_rule_version : "project_id"
    master_client |o--o{ dictionary_rule_version : "client_id"
    master_role |o--o{ dictionary_rule_version : "role_id"
    master_tech |o--o{ dictionary_rule_version : "tech_id"
    work_decision_log |o--o{ dictionary_rule_version : "evidence_decision_id"
    dictionary_rule_version |o--o{ work_norm_item : "applied_rule_id, revision"
    dictionary_rule_version |o--o{ work_decision_log : "rule_id, rule_revision"
    master_project |o--o{ work_norm_item : "project_id"
    master_client |o--o{ work_norm_item : "client_id"
    master_domain |o--o{ work_norm_item : "domain_id"
    master_role |o--o{ work_norm_item : "role_id"
    master_tech |o--o{ work_norm_item : "tech_id"
    master_project |o--o{ final_participation : "project_id"
    master_program |o--o{ final_participation : "program_id"
    master_client ||--o{ final_participation : "client_id"
    master_domain ||--o{ final_participation : "domain_id"
    master_role ||--o{ final_segment_role : "role_id"
    master_tech ||--o{ final_segment_tech : "tech_id"
    master_tech ||--o{ final_person_tech : "tech_id"
    work_review_task |o--o{ master_change_log : "task_id"
    master_change_log |o--o{ ops_refresh_job : "change_id"
    dictionary_rule |o--o{ ops_refresh_job : "rule_id"
```

### 로그인·검색

```mermaid
erDiagram
    auth_app_user ||--o{ search_query_history : "user_id"
```

## 테이블

- NULL 허용 칸이 비어 있으면 NOT NULL
- 키: PK, UQ(단독 또는 묶음 UNIQUE의 일부), FK → 참조 대상. 묶음 UNIQUE·묶음 FK·CASCADE는 표 아래에 따로
- 인덱스는 생략. 필요하면 아래 "직접 확인"의 `\d`로 봄

### auth

#### `auth.app_user`

로그인 계정. 관리자가 발급 (회원가입 없음). 지우지 않고 is_active=false로 막음

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `user_id` | uuid |  | `gen_random_uuid()` | PK |
| `login_id` | varchar(100) |  |  | UQ |
| `password_hash` | varchar(100) |  |  |  |
| `display_name` | varchar(100) |  |  |  |
| `user_role` | varchar(20) |  |  |  |
| `is_active` | boolean |  | `true` |  |
| `created_at` | timestamptz |  | `now()` |  |
| `updated_at` | timestamptz |  | `now()` |  |
| `refresh_version` | bigint |  | `0` |  |

- CHECK `user_role IN ('USER', 'ADMIN')`

### search

#### `search.query_history`

User1 질문 기록. 꼬리 질문은 followups 배열에, last_step은 마지막 단계 번호, step_parents는 갈라진 단계의 앞 단계 번호

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `history_id` | uuid |  | `gen_random_uuid()` | PK |
| `user_id` | uuid |  |  | FK → auth.app_user(user_id) |
| `question_text` | text |  |  |  |
| `cypher` | text |  |  |  |
| `cypher_params` | jsonb |  | `'{}'` |  |
| `followups` | jsonb |  | `'[]'` |  |
| `last_step` | integer |  | `1` |  |
| `is_hidden` | boolean |  | `false` |  |
| `created_at` | timestamptz |  | `now()` |  |
| `updated_at` | timestamptz |  | `now()` |  |
| `title` | varchar(60) | O |  |  |
| `is_pinned` | boolean |  | `false` |  |
| `result_count` | integer | O |  |  |
| `archived_steps` | jsonb |  | `'{}'` |  |
| `step_parents` | jsonb |  | `'{}'` |  |

- V10의 `archive_previous_query_step` 트리거는 `last_step`이 증가할 때 직전 쿼리·파라미터·인원·시각을 단계 번호로 보관합니다.
- `step_parents`는 바로 앞 단계가 아닌 단계에서 이어 물은 것만 적습니다. `{"5": 2}`면 5단계는 2단계에서 갈라진 질문입니다.
- 앞 단계와 질문이 모두 같은 단계는 하나만 둡니다. 다시 물으면 그 단계의 쿼리·파라미터·인원·시각을 새 결과로 바꿉니다(마지막 단계가 아니면 `archived_steps` 안에서).
- CHECK `last_step >= 1`
- CHECK `(result_count IS NULL) OR (result_count >= 0)`

### identity

#### `identity.person`

인재. person_name은 실명이라 로그·응답 밖으로 안 냄

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `person_id` | varchar(10) |  |  | PK |
| `person_name` | varchar(100) |  |  |  |
| `start_year` | date |  |  |  |
| `ax_start_year` | date |  |  |  |
| `revision` | bigint |  | `1` |  |
| `updated_at` | timestamptz |  | `now()` |  |

### master

#### `master.change_log`

마스터 변경 요청·반영 기록. 검토 카드(task)에서 요청될 수 있음

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `change_id` | uuid |  | `gen_random_uuid()` | PK |
| `entity` | varchar(30) |  |  |  |
| `entity_key` | varchar(10) | O |  |  |
| `change` | varchar(30) |  |  |  |
| `status` | varchar(20) |  | `'applied'` |  |
| `task_id` | uuid | O |  | FK → work.review_task(task_id) |
| `before_value` | jsonb | O |  |  |
| `after_value` | jsonb | O |  |  |
| `reason` | text | O |  |  |
| `requested_by` | uuid | O |  |  |
| `changed_by` | uuid | O |  |  |
| `requested_at` | timestamptz | O |  |  |
| `changed_at` | timestamptz | O |  |  |

- CHECK `status IN ('requested', 'applied', 'rejected')`
- CHECK `(status <> 'applied') OR ((entity_key IS NOT NULL) AND (changed_at IS NOT NULL))`
- CHECK `(status <> 'requested') OR (requested_at IS NOT NULL)`

#### `master.client`

고객사. domain에 속함

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `client_id` | varchar(10) |  |  | PK |
| `name` | varchar(200) |  |  |  |
| `display_name` | varchar(200) |  |  |  |
| `abbr` | varchar(30) | O |  |  |
| `dart_code` | varchar(30) | O |  |  |
| `domain_id` | varchar(10) |  |  | FK → master.domain(domain_id) |
| `code_note` | text | O |  |  |
| `created_at` | timestamptz |  | `now()` |  |

#### `master.domain`

산업 분야

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `domain_id` | varchar(10) |  |  | PK |
| `name` | varchar(100) |  |  |  |
| `created_at` | timestamptz |  | `now()` |  |

#### `master.program`

사업 묶음(단계형, 연도별 등). client에 속함

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `program_id` | varchar(10) |  |  | PK |
| `name` | varchar(300) |  |  |  |
| `client_id` | varchar(10) |  |  | FK → master.client(client_id) |
| `type` | varchar(20) |  |  |  |
| `created_at` | timestamptz |  | `now()` |  |

- CHECK `type IN ('단계형', '일반', '연도별 운영', '연도별 용역', '대형')`

#### `master.project`

프로젝트. client·domain 필수, program은 선택

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `project_id` | varchar(10) |  |  | PK |
| `name` | varchar(300) |  |  |  |
| `client_id` | varchar(10) |  |  | FK → master.client(client_id) |
| `domain_id` | varchar(10) |  |  | FK → master.domain(domain_id) |
| `program_id` | varchar(10) | O |  | FK → master.program(program_id) |
| `contract_start` | date |  |  |  |
| `contract_end` | date |  |  |  |
| `revision` | bigint |  | `1` |  |
| `created_at` | timestamptz |  | `now()` |  |
| `updated_at` | timestamptz |  | `now()` |  |

#### `master.role`

역할

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `role_id` | varchar(10) |  |  | PK |
| `name` | varchar(50) |  |  |  |
| `role_group` | varchar(10) |  |  |  |
| `full_name` | varchar(100) | O |  |  |
| `ko_name` | varchar(100) | O |  |  |
| `created_at` | timestamptz |  | `now()` |  |

#### `master.tech`

기술

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `tech_id` | varchar(10) |  |  | PK |
| `name` | varchar(100) |  |  |  |
| `category` | varchar(100) |  |  |  |
| `created_at` | timestamptz |  | `now()` |  |

### source

#### `source.document`

S3 원본 파일 한 건 (bucket, key, 해시)

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `source_id` | uuid |  | `gen_random_uuid()` | PK |
| `bucket` | varchar(100) |  |  | UQ |
| `object_key` | text |  |  | UQ |
| `s3_version_id` | text | O |  |  |
| `content_hash` | varchar(64) |  |  | UQ |
| `ingested_at` | timestamptz |  | `now()` |  |

- `UNIQUE (bucket, object_key, content_hash)`

#### `source.row`

원본 파일의 경력 한 줄. (row_id, source_revision)으로 원본이 바뀔 때마다 새 판. `row`가 예약어라 SQL에서는 `source."row"`로 씀

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `row_id` | varchar(20) |  |  | PK |
| `source_revision` | bigint |  |  | PK |
| `source_id` | uuid |  |  | FK → source.document(source_id) |
| `person_id` | varchar(10) |  |  | FK → identity.person(person_id) |
| `source_locator` | text | O |  |  |
| `raw_json` | jsonb |  |  |  |
| `raw_hash` | varchar(64) |  |  |  |
| `created_at` | timestamptz |  | `now()` |  |

### dictionary

#### `dictionary.catalog`

사전 전체 상태 한 행(catalog_id=1). 사전 버전, 확신도 기준값, 리비전

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `catalog_id` | integer |  |  | PK |
| `revision` | bigint |  |  |  |
| `schema_version` | integer |  | `3` |  |
| `dictionary_version` | varchar(20) |  | `'0.4.0'` |  |
| `baseline_cutoff` | date |  | `'2022-12-31'` |  |
| `auto_confirm_threshold` | numeric(3,2) |  | `0.85` |  |
| `auto_register_threshold` | numeric(3,2) |  | `0.95` |  |
| `updated_at` | timestamptz |  | `now()` |  |

#### `dictionary.rule`

별칭 규칙의 ID만 (내용은 rule_version)

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `rule_id` | uuid |  | `gen_random_uuid()` | PK |
| `created_at` | timestamptz |  | `now()` |  |

#### `dictionary.rule_version`

별칭 규칙의 판별 내용. alias_key → master ID 하나. status active/blocked/inactive

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `rule_id` | uuid |  |  | PK FK → dictionary.rule(rule_id) |
| `revision` | bigint |  |  | PK |
| `entity_type` | varchar(20) |  |  |  |
| `alias_key` | text |  |  |  |
| `alias_text` | text | O |  |  |
| `scope_key` | text | O |  |  |
| `conditions` | jsonb | O | `'{}'` |  |
| `project_id` | varchar(10) | O |  | FK → master.project(project_id) |
| `client_id` | varchar(10) | O |  | FK → master.client(client_id) |
| `role_id` | varchar(10) | O |  | FK → master.role(role_id) |
| `tech_id` | varchar(10) | O |  | FK → master.tech(tech_id) |
| `origin` | varchar(20) |  |  |  |
| `evidence_decision_id` | uuid | O |  | FK → work.decision_log(decision_id) |
| `status` | varchar(20) |  | `'active'` |  |
| `block_reason` | varchar(30) | O |  |  |
| `created_at` | timestamptz |  | `now()` |  |

- CHECK `(block_reason IS NULL) OR (block_reason IN ('AMBIGUOUS', 'CONFLICT'))`
- CHECK `(status = 'blocked') = (block_reason IS NOT NULL)`
- CHECK `entity_type IN ('client', 'tech', 'role', 'project')`
- CHECK `origin IN ('baseline', 'user2', 'jev')`
- CHECK `status IN ('active', 'blocked', 'inactive')`

### work

#### `work.career`

경력 한 줄의 정규화 상태 (기간, 입사 전 여부, 검토 상태)

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `row_id` | varchar(20) |  |  | PK FK → source.row(row_id,source_revision) |
| `source_revision` | bigint |  |  | PK FK → source.row(row_id,source_revision) |
| `pre_hire` | boolean | O |  |  |
| `performed_project_name` | text | O |  |  |
| `period_start` | date | O |  |  |
| `period_end` | date | O |  |  |
| `duration_months` | integer | O |  |  |
| `period_end_type` | varchar(20) | O |  |  |
| `load_phase` | varchar(20) | O |  |  |
| `review_status` | varchar(20) |  | `'pending'` |  |
| `pending_branches` | text[] | O | `'{}'[]` |  |
| `revision` | bigint |  | `1` |  |
| `evaluated_catalog_revision` | bigint | O |  |  |
| `updated_at` | timestamptz |  | `now()` |  |

- CHECK `((period_start IS NOT NULL) AND (period_end IS NOT NULL)) OR (duration_months IS NOT NULL)`
- CHECK `duration_months > 0`
- CHECK `period_end_type IN ('recorded', 'planned')`
- CHECK `review_status IN ('auto', 'pending', 'approved', 'held')`
- CHECK `load_phase IN ('baseline', 'incremental')`
- FK `FOREIGN KEY (row_id, source_revision) REFERENCES source."row"(row_id, source_revision)`

#### `work.decision_log`

판정 기록 (사전 / Jev / User2). 누가 무엇을 왜 바꿨는지

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `decision_id` | uuid |  | `gen_random_uuid()` | PK |
| `item_id` | uuid |  |  | FK → work.norm_item(item_id) |
| `item_revision` | bigint |  |  |  |
| `method` | varchar(10) |  |  |  |
| `task_id` | uuid | O |  | FK → work.review_task(task_id) |
| `actor_id` | uuid | O |  |  |
| `before_value` | jsonb | O |  |  |
| `after_value` | jsonb | O |  |  |
| `input_fingerprint` | varchar(64) | O |  |  |
| `rule_id` | uuid | O |  | FK → dictionary.rule_version(rule_id,revision) |
| `rule_revision` | bigint | O |  | FK → dictionary.rule_version(rule_id,revision) |
| `catalog_revision` | bigint | O |  |  |
| `model_info` | jsonb | O |  |  |
| `reason` | text | O |  |  |
| `created_at` | timestamptz |  | `now()` |  |

- CHECK `method IN ('dict', 'jev', 'user2')`
- FK `FOREIGN KEY (rule_id, rule_revision) REFERENCES dictionary.rule_version(rule_id, revision)`

#### `work.norm_item`

경력 한 줄을 갈래(branch)·항목별로 쪼갠 판정 단위. 후보 master ID와 확신도

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `item_id` | uuid |  | `gen_random_uuid()` | PK |
| `row_id` | varchar(20) |  |  | FK → work.career(row_id,source_revision) |
| `source_revision` | bigint |  |  | FK → work.career(row_id,source_revision) |
| `source_locator` | text | O |  |  |
| `branch` | varchar(20) |  |  |  |
| `field_name` | varchar(20) |  |  |  |
| `display_order` | integer |  | `0` |  |
| `raw_value` | text |  | `''` |  |
| `alias_key` | text | O |  |  |
| `status` | varchar(20) |  | `'pending'` |  |
| `reason_code` | varchar(30) | O |  |  |
| `project_id` | varchar(10) | O |  | FK → master.project(project_id) |
| `client_id` | varchar(10) | O |  | FK → master.client(client_id) |
| `domain_id` | varchar(10) | O |  | FK → master.domain(domain_id) |
| `role_id` | varchar(10) | O |  | FK → master.role(role_id) |
| `tech_id` | varchar(10) | O |  | FK → master.tech(tech_id) |
| `proposed_by` | varchar(10) | O |  |  |
| `confidence` | numeric(5,4) | O |  |  |
| `applied_rule_id` | uuid | O |  | FK → dictionary.rule_version(rule_id,revision) |
| `applied_rule_revision` | bigint | O |  | FK → dictionary.rule_version(rule_id,revision) |
| `evaluated_catalog_revision` | bigint | O |  |  |
| `input_fingerprint` | varchar(64) | O |  |  |
| `revision` | bigint |  | `1` |  |
| `updated_at` | timestamptz |  | `now()` |  |

- CHECK `(reason_code IS NULL) OR (reason_code IN ('LOW_PROB', 'UNSURE', 'NOT_LISTED', 'END_LOW', 'LIMIT', 'NEW_CLIENT', 'NO_CANDIDATE', 'CLIENT_BLANK', 'DURATION_ONLY', 'PERIOD_FORMAT', 'HIRE_DATE_UNKNOWN'))`
- CHECK `branch IN ('client_project', 'tech', 'role', 'period')`
- CHECK `field_name IN ('client', 'project', 'tech', 'role', 'period')`
- CHECK `proposed_by IN ('dict', 'jev', 'user2')`
- CHECK `status IN ('auto', 'pending', 'approved', 'rejected')`
- FK `FOREIGN KEY (applied_rule_id, applied_rule_revision) REFERENCES dictionary.rule_version(rule_id, revision)`
- FK `FOREIGN KEY (row_id, source_revision) REFERENCES work.career(row_id, source_revision)`

#### `work.review_task`

User2 검토 카드. 경력 한 줄 × 갈래 하나

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `task_id` | uuid |  | `gen_random_uuid()` | PK |
| `row_id` | varchar(20) |  |  | UQ FK → work.career(row_id,source_revision) |
| `source_revision` | bigint |  |  | UQ FK → work.career(row_id,source_revision) |
| `branch` | varchar(20) |  |  | UQ |
| `status` | varchar(20) |  |  |  |
| `reason_codes` | text[] |  |  |  |
| `candidates` | jsonb |  | `'[]'` |  |
| `context` | jsonb | O |  |  |
| `assignee_id` | uuid | O |  |  |
| `answer_action` | varchar(20) | O |  |  |
| `answer_value` | jsonb | O |  |  |
| `answer_comment` | text | O |  |  |
| `register_alias` | boolean |  | `false` |  |
| `answered_by` | uuid | O |  |  |
| `answered_at` | timestamptz | O |  |  |
| `opened_career_revision` | bigint |  |  | UQ |
| `revision` | bigint |  | `1` |  |
| `lease_expires_at` | timestamptz | O |  |  |
| `created_at` | timestamptz |  | `now()` |  |
| `resolved_at` | timestamptz | O |  |  |

- CHECK `(status = 'open') OR (answer_action IS NOT NULL)`
- CHECK `(status = 'held') = (NOT (answer_action IS DISTINCT FROM 'hold'))`
- CHECK `answer_action IN ('approve', 'change', 'hold', 'reject', 'request_master')`
- CHECK `branch IN ('client_project', 'tech', 'role', 'period')`
- CHECK `status IN ('open', 'answered', 'held')`
- FK `FOREIGN KEY (row_id, source_revision) REFERENCES work.career(row_id, source_revision)`
- `UNIQUE (row_id, source_revision, branch, opened_career_revision)`

#### `work.review_task_item`

카드에 묶인 norm_item

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `task_id` | uuid |  |  | PK FK → work.review_task(task_id) |
| `item_id` | uuid |  |  | PK FK → work.norm_item(item_id) |

### final

#### `final.approval`

경력 한 줄의 승인 스냅샷

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `approval_id` | uuid |  | `gen_random_uuid()` | UQ PK |
| `row_id` | varchar(20) |  |  | UQ FK → work.career(row_id,source_revision) |
| `source_revision` | bigint |  |  | FK → work.career(row_id,source_revision) |
| `approved_by` | uuid | O |  |  |
| `career_revision` | bigint |  |  |  |
| `catalog_revision` | bigint | O |  |  |
| `approved_snapshot` | jsonb |  |  |  |
| `snapshot_hash` | varchar(64) |  |  |  |
| `approved_at` | timestamptz |  | `now()` |  |

- FK `FOREIGN KEY (row_id, source_revision) REFERENCES work.career(row_id, source_revision)`
- `UNIQUE (approval_id, row_id)`

#### `final.participation`

확정된 참여 (사람 × 프로젝트). Neo4j로 나가는 단위

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `participation_id` | varchar(20) |  |  | PK |
| `person_id` | varchar(10) |  |  | FK → identity.person(person_id) |
| `pre_hire` | boolean |  | `false` |  |
| `project_id` | varchar(10) | O |  | FK → master.project(project_id) |
| `program_id` | varchar(10) | O |  | FK → master.program(program_id) |
| `client_id` | varchar(10) |  |  | FK → master.client(client_id) |
| `domain_id` | varchar(10) |  |  | FK → master.domain(domain_id) |
| `period_start` | date | O |  |  |
| `period_end` | date | O |  |  |
| `duration_months` | integer | O |  |  |
| `period_end_type` | varchar(20) |  |  |  |
| `publish_revision` | bigint |  | `1` |  |
| `published_at` | timestamptz | O |  |  |

- CHECK `pre_hire OR (project_id IS NOT NULL)`
- CHECK `((period_start IS NOT NULL) AND (period_end IS NOT NULL)) OR (duration_months IS NOT NULL)`
- CHECK `duration_months > 0`
- CHECK `period_end_type IN ('recorded', 'planned')`

#### `final.participation_segment`

참여를 이루는 경력 줄(세그먼트)

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `row_id` | varchar(20) |  |  | PK FK → final.approval(approval_id,row_id) |
| `approval_id` | uuid |  |  | UQ FK → final.approval(approval_id,row_id) |
| `participation_id` | varchar(20) |  |  | UQ FK → final.participation(participation_id) |
| `segment_no` | integer |  |  | UQ |
| `performed_project_name` | text | O |  |  |
| `period_start` | date | O |  |  |
| `period_end` | date | O |  |  |
| `duration_months` | integer | O |  |  |
| `period_end_type` | varchar(20) |  |  |  |

- CHECK `period_end_type IN ('recorded', 'planned')`
- CHECK `segment_no >= 1`
- FK `FOREIGN KEY (approval_id, row_id) REFERENCES final.approval(approval_id, row_id)`
- FK `FOREIGN KEY (participation_id) REFERENCES final.participation(participation_id) ON UPDATE CASCADE ON DELETE CASCADE DEFERRABLE INITIALLY DEFERRED`
- `UNIQUE (participation_id, segment_no) DEFERRABLE INITIALLY DEFERRED`

#### `final.person_tech`

사람의 기술 숙련도 (상/중/하)

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `person_id` | varchar(10) |  |  | PK FK → identity.person(person_id) |
| `tech_id` | varchar(10) |  |  | PK FK → master.tech(tech_id) |
| `proficiency` | varchar(2) |  |  |  |
| `project_count` | integer |  | `0` |  |
| `declared` | boolean |  | `false` |  |
| `publish_revision` | bigint |  | `1` |  |

- CHECK `proficiency IN ('상', '중', '하')`

#### `final.person_profile`

인물 상세용 프로필(자격증, 전문활동, 포상)과 3줄 요약 (V11). `career_started_on`, `joined_company_on`은 원천에서 확인한 경력기산일과 입사일, `has_source_profile`은 원천 프로필을 옮겨 왔는지. `summary_model`이 `rule`이면 LLM 없이 규칙으로 만든 요약

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `person_id` | varchar(10) |  |  | PK FK → identity.person(person_id) |
| `career_started_on` | date | O |  |  |
| `joined_company_on` | date | O |  |  |
| `has_source_profile` | boolean |  | `false` |  |
| `certifications` | jsonb |  | `'[]'::jsonb` |  |
| `expert_activities` | text | O |  |  |
| `awards` | text | O |  |  |
| `summary` | text | O |  |  |
| `summary_source_hash` | varchar(64) | O |  |  |
| `summary_model` | varchar(60) | O |  |  |
| `summary_prompt_version` | varchar(30) | O |  |  |
| `summary_generated_at` | timestamptz | O |  |  |
| `summary_status` | varchar(20) |  | `'pending'` |  |
| `summary_attempt_count` | integer |  | `0` |  |
| `summary_lease_expires_at` | timestamptz | O |  |  |
| `summary_last_error` | text | O |  |  |
| `updated_at` | timestamptz |  | `now()` |  |

- CHECK `summary_status IN ('pending', 'processing', 'done', 'failed')`
- 부분 인덱스 `idx_person_profile_summary_pending (summary_status, summary_lease_expires_at) WHERE summary_status IN ('pending', 'processing')`

#### `final.segment_role`

세그먼트의 역할

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `row_id` | varchar(20) |  |  | PK FK → final.participation_segment(row_id) |
| `role_id` | varchar(10) |  |  | PK FK → master.role(role_id) |

- FK `FOREIGN KEY (row_id) REFERENCES final.participation_segment(row_id) ON DELETE CASCADE`

#### `final.segment_tech`

세그먼트의 기술

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `row_id` | varchar(20) |  |  | PK FK → final.participation_segment(row_id) |
| `tech_id` | varchar(10) |  |  | PK FK → master.tech(tech_id) |

- FK `FOREIGN KEY (row_id) REFERENCES final.participation_segment(row_id) ON DELETE CASCADE`

### ops

#### `ops.outbox`

Neo4j 반영 이벤트 큐 (participation, person_tech)

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `event_id` | uuid |  | `gen_random_uuid()` | PK |
| `aggregate` | varchar(20) |  |  | UQ |
| `aggregate_id` | varchar(20) |  |  | UQ |
| `person_id` | varchar(10) |  |  | FK → identity.person(person_id) |
| `publish_revision` | bigint |  |  | UQ |
| `event_type` | varchar(10) |  |  | UQ |
| `payload_schema_version` | integer |  | `1` |  |
| `payload` | jsonb |  |  |  |
| `payload_hash` | varchar(64) |  |  |  |
| `status` | varchar(20) |  | `'pending'` |  |
| `attempt_count` | integer |  | `0` |  |
| `next_retry_at` | timestamptz | O |  |  |
| `locked_by` | varchar(100) | O |  |  |
| `lease_token` | uuid | O |  |  |
| `lease_expires_at` | timestamptz | O |  |  |
| `last_error` | text | O |  |  |
| `created_at` | timestamptz |  | `now()` |  |
| `sent_at` | timestamptz | O |  |  |

- CHECK `aggregate IN ('participation', 'person_tech')`
- CHECK `event_type IN ('UPSERT', 'DELETE')`
- CHECK `status IN ('pending', 'sending', 'sent', 'failed')`
- `UNIQUE (aggregate, aggregate_id, publish_revision, event_type)`

#### `ops.refresh_job`

사전·마스터·원본이 바뀌었을 때 재판정 작업

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `job_id` | uuid |  | `gen_random_uuid()` | PK |
| `trigger_type` | varchar(30) |  |  |  |
| `rule_id` | uuid | O |  | FK → dictionary.rule(rule_id) |
| `change_id` | uuid | O |  | FK → master.change_log(change_id) |
| `status` | varchar(20) |  |  |  |
| `attempt_count` | integer |  | `0` |  |
| `lease_expires_at` | timestamptz | O |  |  |
| `created_at` | timestamptz |  | `now()` |  |

- CHECK `trigger_type IN ('RULE_CHANGE', 'MASTER_CHANGE', 'SOURCE_CHANGE')`

#### `ops.refresh_target`

재판정 작업 대상 경력 줄

| 컬럼 | 타입 | NULL 허용 | 기본값 | 키 |
|---|---|---|---|---|
| `job_id` | uuid |  |  | PK FK → ops.refresh_job(job_id) |
| `row_id` | varchar(20) |  |  | PK FK → work.career(row_id,source_revision) |
| `expected_source_revision` | bigint |  |  | FK → work.career(row_id,source_revision) |
| `expected_career_revision` | bigint | O |  |  |
| `expected_catalog_revision` | bigint | O |  |  |
| `status` | varchar(20) |  |  |  |

- FK `FOREIGN KEY (row_id, expected_source_revision) REFERENCES work.career(row_id, source_revision)`
### 뷰

- `final.participation_role`: 참여별 역할 (`participation_segment` + `segment_role`, DISTINCT `participation_id, role_id`)
- `final.participation_tech`: 참여별 기술 (`participation_segment` + `segment_tech`, DISTINCT `participation_id, tech_id`)

## 기간 개월 수 (`duration_months`, V8)

`work.career`, `final.participation`, `final.participation_segment`의 `duration_months`는 아래 규칙으로 채움 (팀 결정 2026-12-01, #114)

| 경우 | 값 |
|---|---|
| 날짜(`period_start`, `period_end`)가 있음, 끝남(`period_end_type = 'recorded'`) | 시작일~종료일 개월 수 |
| 날짜가 있음, 참여 중(`planned`, 종료일이 기준일 뒤) | 시작일~**기준일** 개월 수 (`jeve.as_of`, 없으면 오늘 서울). 매일 다시 셈. 예정 종료일을 넘기면 종료일에서 멈춤 |
| 날짜 없이 원천에 "N개월"로만 적힘 | 원천의 N 그대로 (dev 258줄) |
| 여러 줄을 묶은 참여 | 참여 시작일~끝일 (세그먼트 합이 아님) |

- 개월 수 셈법: 다 채운 개월 수(종료일 포함, jeve-jev `months_between`과 같음) + 남은 일수가 **15일 이상이면 1개월 올림**, 결과가 0이면 **1개월**. 예: 1/1~4/14 → 3, 1/1~4/16 → 4, 1/1~1/14 → 1, 1/1~1/18 → 1, 1/1~2/15 → 2
- DB 함수 (스키마 `work`)
  - `work.round_months(start, end)`: 위 셈법
  - `work.period_months(start, end, end_type, as_of)`: 참여 중이면 `as_of`까지
  - `work.as_of_date()`: 기준일. 접속 설정값 `jeve.as_of`(server `APP_AS_OF`, jeve-jev `JEVE_AS_OF`), 없거나 비면 오늘(서울) (#139, V9)
  - `work.refresh_planned_durations()`: 참여 중 줄을 기준일로 다시 셈, 바뀐 줄 수를 돌려줌
- 기준일 배포 순서: **jeve-jev(`jeve-jev#82`, `JEVE_AS_OF`를 DB 접속에 넘김)를 먼저 배포한 뒤** 이 서버(V9)를 배포. 서버가 먼저 나가면 가동 중인 jev의 S3 스캔·재판정이 V9에서 맞춘 개월 수를 오늘(서울) 기준으로 덮을 수 있음
  - V9는 함수만 만들고 기존 줄은 다시 세지 않음. 새 파드의 시작 때 재계산은 이전 파드가 아직 살아 있는 동안 돌 수 있고, 그 뒤 이전 파드의 재시작이나 0시 5분 작업이 `jeve.as_of` 없이 오늘(서울) 기준으로 다시 덮을 수 있음
  - **배포 체크리스트** (이 변경을 처음 배포할 때. 순서를 지킴. 지금은 자동 배포를 꺼 둬서 머지한 뒤 `deploy`를 수동 실행해야 배포됨)
    - [ ] 머지 전: jeve-jev에서 기준일을 DB 접속에 넘기는 변경(`jeve-jev#82`)이 배포돼 롤아웃이 끝났고 이전 jev 파드가 없는지, `JEVE_AS_OF`가 `20261201`인지 확인
    - [ ] 머지 후: `deploy` 워크플로의 롤아웃이 성공했고 jeve-server 이전 파드가 모두 종료됐는지 확인 (`kubectl -n p2-3 get pods -l app=jeve-server`가 모두 새 이미지)
    - [ ] 두 서비스의 앱 접속이 기준일을 실제로 받는지 확인 (`psql`로 새로 연 세션은 앱 접속과 별개라 `current_setting`이 비어 보이므로 앱 쪽에서 확인. 아래 "접속 기준일 확인" 명령)
    - [ ] 아래 보정 SQL 실행. 바뀐 줄 수를 돌려주고, 한 번 더 실행해서 `0`이면 기준일과 맞은 것
    - [ ] 배포 기록(PR 댓글)에 접속 기준일 확인 결과(서버 로그의 `접속 기준일=2026-12-01`, jev 명령의 `20261201`), 첫 실행의 바뀐 줄 수, 두 번째 실행의 `0`을 남김
  - 이 SQL을 빼먹어도 다음 0시 5분(서울)에 새 파드의 `PlannedDurationRefresher`가 맞추지만, 그 전까지 일부 값이 오늘 기준으로 남을 수 있음
  - V9 적용 뒤 이전 서버 이미지로 롤백할 때는 롤백 매니페스트에 `DURATION_REFRESH_ENABLED=false`를 함께 적용 (이전 이미지의 시작·0시 5분 작업이 개월 수를 오늘 기준으로 덮음)
  - 접속 기준일 확인 (수동 SQL의 `SET LOCAL`과 달리 앱이 실제로 받은 값을 봄)
    ```bash
    # jeve-server: 새 파드마다 시작할 때 로그가 남음. 접속 기준일과 적용 기준일이 둘 다 2026-12-01이어야 함
    kubectl -n p2-3 logs -l app=jeve-server --all-containers --prefix | grep "참여 중 개월 수 다시 셈"
    # jeve-jev: 앱이 쓰는 접속 설정(app.db.Database)으로 새로 열어 확인. 20261201이 나와야 하고 None이면 JEVE_AS_OF가 접속에 안 들어간 것
    kubectl -n p2-3 exec deploy/jeve-jev -c jeve-jev -- python -c "
    from app.db import Database, dsn_from_env
    db = Database(dsn_from_env(), min_size=1, max_size=1)
    with db.transaction(write=False) as c:
        print(c.execute(\"SELECT current_setting('jeve.as_of', true) AS as_of\").fetchone())
    "
    ```
  ```sql
  -- 두 서비스의 롤아웃이 모두 끝나고 위 확인이 끝난 뒤 실행
  BEGIN;
  SET LOCAL jeve.as_of = '2026-12-01';   -- 두 서비스의 기준일과 같은 값
  SELECT work.refresh_planned_durations();
  COMMIT;
  ```
- 트리거 `trg_fill_duration_months` (세 테이블, `BEFORE INSERT OR UPDATE OF period_start, period_end, period_end_type, duration_months`): 날짜가 있으면 개월 수를 늘 계산값으로 맞춤. 쓰는 쪽(jeve-jev 등)이 넣은 값보다 날짜가 우선이라 jev는 개월 수를 안 채워도 됨
- 매일 다시 세기: jeve-server `PlannedDurationRefresher`가 매일 0시 5분(서울)과 서버 시작 때 `work.refresh_planned_durations()`를 부름. 바뀐 줄만 고쳐서 Pod 2개가 같이 불러도 결과가 같음. 끄려면 `DURATION_REFRESH_ENABLED=false`
- 확정 결과(`final.*`)의 개월 수가 바뀌어도 지금은 Neo4j로 자동 반영되지 않음 (outbox 미사용). Neo4j 개월 수가 필요하면 다시 적재

## 변경 이력

| 버전 | 이슈 | 내용 |
|---|---|---|
| V1 | #1 | `identity.app_user` 로그인 계정 |
| V2 | #21 | 최신 ERD로 맞춤. 29개 테이블 + 뷰 2개. 빈 DB면 전부 만들고, dev RDS(Flyway 전에 손으로 만든 스키마)는 데이터 그대로 두고 칸만 맞춤 |
| V3 | #28 | dev와 빈 DB 모양을 같게 맞춤 (아래 "dev와 원본 ERD 차이") |
| V4 | #47 | `auth.app_user.refresh_version` (막기·비밀번호 초기화 때 +1, 토큰 끊기용) |
| V5 | #81 (PR #82) | `search.query_history`에 `title`, `is_pinned`, `result_count` + 목록용 인덱스 |
| V6 | #106 (PR #107) | `dictionary.rule_version.alias_text` (별칭 원래 표기) |
| V7 | #110 (PR #111) | dev 칼럼 타입 55개를 ERD에 맞춤. 빈 DB에서는 아무것도 안 함. 뷰 2개는 지웠다 같은 정의로 다시 만듦 |
| V8 | #114 | 날짜가 있는 기간도 `duration_months`를 채움. 계산 함수 3개, 트리거(세 테이블), 기존 행 채우기 (아래 "기간 개월 수") |
| V9 | #139 | 참여 중 개월 수 기준일을 접속 설정값 `jeve.as_of`로 받음. `work.as_of_date()` 추가, 트리거·`refresh_planned_durations()`가 이 함수 사용. 기존 줄은 여기서 다시 세지 않음(롤아웃 뒤 `PlannedDurationRefresher`나 SQL). 테이블·칸 변경 없음 |
| V10 | #146 | 단계가 증가할 때 직전 결과 정보를 `search.query_history.archived_steps`에 저장 |
| V11 | #159 | `final.person_profile`에 비정규화 프로필과 요약 처리 상태를 저장 |
| V12 | #184 | `search.query_history.step_parents`. 지난 단계에서 이어 물은 질문의 앞 단계 번호 |

V2에서 바뀐 것 (dev에 이미 있던 스키마 기준)
- 로그인 계정을 `identity.app_user` → `auth.app_user`로 옮김. 롤링 배포 동안 예전 파드가 쓰게 `identity.app_user` 호환 뷰를 뒀다가 V3에서 지움 (V3 이후로는 V2 이전 이미지로 롤백 못 함)
- `master.project.contract_start_date`, `contract_end_date` → `contract_start`, `contract_end`. `revision`, `created_at`, `updated_at` 추가
- `master.client`에 `abbr`, `domain_id`, `code_note` 추가
- `dictionary.catalog`에 `schema_version`, `dictionary_version`(기본 `'0.4.0'`), `baseline_cutoff`, 확신도 기준값 2개 추가
- `dictionary.rule`은 ID만 남기고 내용(`entity_type`, `alias_key`, `scope_key`)은 `rule_version`으로. `rule_version`에 `status`, `block_reason` 추가, `domain_id`, `created_by` 삭제
- `work.career`에 `load_phase` 추가 (기존 행은 2022-12-31 기준으로 `baseline`/`incremental` 채움)
- `work.decision_log`에 `task_id` 추가
- 구버전 `work.review_task`(`item_id` 칸이 있던 것), `ops.refresh_job`/`refresh_target`(`requested_catalog_revision`이 있던 것)은 비어 있을 때만 지우고 새로 만듦. 행이 있으면 마이그레이션이 멈춤

dev와 원본 ERD 차이 (V3에서 맞춘 것)
- 원본 ERD에만 있던 NOT NULL, CHECK, 기본값을 dev에도 넣음 (`master.project`의 `domain_id`, `contract_start`, `contract_end` NOT NULL 등)
- dev에만 있던 `master.*.created_at`, 기본값, UNIQUE, CASCADE FK, 조회 인덱스를 빈 DB에도 넣음
- FK 이름을 PostgreSQL 기본 규칙(`<테이블>_<컬럼>_fkey`)으로 통일
- `final.participation_segment`의 참여 FK·`(participation_id, segment_no)` UNIQUE는 DEFERRABLE (한 트랜잭션에서 세그먼트 번호를 다시 매기려고), 승인 FK는 `(approval_id, row_id)` 묶음
- 2026-11-26 dev 덤프 복구본에서 위반 0건 확인하고 넣음
- **V3에서 칼럼 타입은 안 맞췄음** (2026-12-01 dev 구조 덤프와 빈 DB를 비교해서 찾음). dev는 ID 칸이 `varchar(50)`/`varchar(100)`(ERD `varchar(10)`/`varchar(20)`), `period_end_type`이 `varchar(10)`(ERD 20), `work.norm_item.confidence`가 `numeric(6,5)`(ERD `numeric(5,4)`) 등 55칸이 달랐음. dev 데이터 최대 길이가 모두 ERD 길이 안이라(넘는 행 0) V7에서 ERD 쪽으로 맞춤
- V7 뒤 dev와 빈 DB는 칸·타입·NULL·기본값·PK·UNIQUE·FK가 같음 (dev 덤프 복구본에 V5~V7을 돌려 `scripts/erd/compare.sql`로 비교). CHECK는 값 목록 표기만 다름(`ARRAY[...]::text[]`와 `ARRAY[(...)::text]`, 허용 값은 같음). `work.career.load_phase` CHECK는 dev만 `IS NULL OR`가 붙어 있는데 CHECK는 NULL이면 통과라 뜻이 같음

### 초안에서 더한 칸과 이유

초안 = Flyway 전에 dev에 손으로 만든 스키마(V2 이전). 그 뒤 마이그레이션으로 더한 칸마다 왜 필요했는지. 근거는 마이그레이션 SQL 주석, jeve-jev README·DESIGN, 그 칸을 쓰는 코드. 근거 문서를 못 찾은 칸은 "확인 필요"로 둠

| 버전 | 칸 | 왜 더했나 |
|---|---|---|
| V2 | `master.client.abbr` | 고객사 약칭(SKT 등). 원천 이력에 약칭으로 적힌 줄이 많아서 jev가 고객사를 찾을 때 이름·표시 이름과 같이 봄 (jev `normalizer/master.py` 색인, Jev 질문에 "약칭 …"으로 넣음) |
| V2 | `master.client.domain_id` | 고객사가 속한 산업 분야. 원본 `n_master/client.json`에 있는 칸이고, 확정 참여(`final.participation.domain_id`, NOT NULL)가 고객사의 분야를 물려받음 |
| V2 | `master.client.code_note` | 코드 메모 칸. 왜 넣었는지 적힌 문서를 못 찾음 (확인 필요: 원본 파일에 대응 칸이 있는지, 누가 쓰는지) |
| V2 | `master.project.revision` | 프로젝트 내용(특히 계약 기간)이 바뀔 때마다 +1. jev가 참여 기간을 품는 프로젝트만 후보로 고르기 때문에, 계약 기간이 바뀌면 그 프로젝트로 판정한 줄을 다시 봐야 함 (`ops.refresh_job`의 `MASTER_CHANGE`) |
| V2 | `master.project.created_at`, `updated_at` | 언제 들어오고 바뀌었는지. 다른 마스터는 초안부터 `created_at`이 있었음 |
| V2 | `dictionary.catalog.schema_version` | 사전 파일 형식 버전(기본 3). 형식이 바뀌면 읽는 쪽이 구분하려고 (추정, 확인 필요) |
| V2 | `dictionary.catalog.dictionary_version` | 사전 내용 버전(0.3.1, 0.4.0 …). 어느 사전으로 판정했는지 남기고, 관리자 사전 화면에 표시함 (별칭 사전 조회 `version`) |
| V2 | `dictionary.catalog.baseline_cutoff` | 초기 구축 기준일(2022-12-31). 이날까지의 과거 이력으로 초기 사전을 만들고 그 뒤는 운영으로 봄 (jev README "과거 이력으로 초기 사전을 먼저 만들고"). `work.career.load_phase`를 나누는 기준 |
| V2 | `dictionary.catalog.auto_confirm_threshold` | 자동 확정 기준 확률(0.85). Jev 확률이 이 이상이면 사람 확인 없이 확정 (jev README 팀 기준) |
| V2 | `dictionary.catalog.auto_register_threshold` | 사전 자동 등록 기준 확률(0.95). Jev가 이 이상으로 고른 표기는 사전에 등록 (jev README "Jev 자동 등록") |
| V2 | `dictionary.rule_version.status` | 초안은 규칙이 있으면 늘 유효했음. 별칭을 지우지 않고 끄거나(inactive) 막아(blocked) 이력을 남기려고. 끈 것도 revision으로 남아서 언제 왜 바뀌었는지 볼 수 있음 |
| V2 | `dictionary.rule_version.block_reason` | 막은 이유. `AMBIGUOUS`(한 표기가 여러 대상에 맞음), `CONFLICT`(이미 있는 규칙과 충돌). `blocked`일 때만 값이 있음 (CHECK) |
| V2 | `dictionary.rule_version.alias_key`, `scope_key` | 초안은 `dictionary.rule`에 있었음. 표기·범위도 revision마다 바뀔 수 있어서 규칙 ID만 `rule`에 남기고 내용은 `rule_version`으로 옮김 |
| V2 | `work.career.load_phase` | 그 줄이 초기 구축분(`baseline`)인지 운영 중 들어온 것(`incremental`)인지. 기존 행은 `baseline_cutoff`(2022-12-31)로 채움 |
| V2 | `work.decision_log.task_id` | 그 판정이 어느 검토 카드에서 나왔는지. User2 판정을 카드와 이어 보려고 |
| V4 | `auth.app_user.refresh_version` | 관리자가 계정을 막거나 비밀번호를 초기화하면 +1. 재발급 때 토큰의 버전과 다르면 거절해서, Redis 폐기가 실패해도 예전 토큰이 안 통함 (#47) |
| V5 | `search.query_history.title` | 질문 기록 이름 바꾸기 (client 사이드바). NULL이면 화면은 `question_text`를 보여 줌 (#81) |
| V5 | `search.query_history.is_pinned` | 기록 고정 (#81) |
| V5 | `search.query_history.result_count` | 결과 인원 수. 최근 검색 목록에 표시. 모르면 NULL, 0 이상 (CHECK) (#81) |
| V12 | `search.query_history.step_parents` | 지난 질문에서 갈라서 이어 물은 단계가 어디서 갈라졌는지. 단계 번호는 물은 순서라 번호만으로는 앞 질문을 알 수 없음. 비어 있으면 바로 앞 단계가 앞 질문이라 기존 기록은 채우지 않음 (#184) |
| V6 | `dictionary.rule_version.alias_text` | 별칭 원래 표기(`SK Telecom`, `SKT`). `alias_key`는 정규화한 키(소문자·공백 정리)라 원래 표기가 사전 파일과 검토 답(jev `register_alias`의 `text`)에만 있고 DB에서는 사라졌음. 관리자 사전 화면이 원래 표기를 보여 주려고 더함. 매칭은 그대로 `alias_key`로만 함. NULL 허용, 비면 화면은 `alias_key`를 보여 줌. 시드 적재와 사전 편집 API가 쓰기 전에 넣어야 원래 표기가 처음부터 남아서 이때 더함 (#106) |

## 직접 확인

로컬은 서버를 한 번 띄우면 Flyway가 다 만들어 둠 (`docs/next-tasks.md` 0절 로컬 준비). 이 레포 루트에서

```bash
# 테이블 하나의 칸, 제약, 인덱스
docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "\d+ master.project"'
# 어느 마이그레이션까지 돌았는지
docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SELECT version, description, success FROM work.flyway_schema_history ORDER BY installed_rank"'
```

## 바꿀 때

- 테이블·칸·제약 변경은 팀에 먼저 물어보고 정함 (`CLAUDE.md` "먼저 물어볼 것")
- 새 `V{n}__설명.sql`로만. 이미 머지된 V 파일은 고치지 않음. dev RDS도 손으로 안 바꿈 (Flyway 기록과 어긋나서 다음 배포가 막힘)
- dev는 Flyway 전에 만들어진 스키마라 빈 DB와 다를 수 있음. PR 전에 dev 덤프 복구본에서 `dev` 프로필로 기동 확인 (`docs/next-tasks.md` 1절이 그 절차)
- 함수·트리거는 `docs/erd-dbdiagram.sql`·`docs/erd.dbml`(dbdiagram)에 안 나와서 이 문서에 적음
- 같은 PR에서 이 문서의 해당 테이블, 관계도, 변경 이력, "초안에서 더한 칸과 이유", `docs/erd-dbdiagram.sql`을 고침
- 그다음 레포 루트에서 `docker compose up -d --wait && scripts/erd/build.sh`. 로컬 docker에 임시 DB를 만들어 마이그레이션을 다 돌리고 `docs/erd.dbml`을 다시 만든 뒤, `docs/erd-dbdiagram.sql`이 그 결과와 다르면 diff를 보이고 멈춤. 새 테이블이면 `scripts/erd/to_dbml.py`의 `GROUPS`(논리 묶음)에 넣어야 함 (빠지면 멈춤)
