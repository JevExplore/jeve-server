-- JevE RDS ERD (Flyway V1~V8, 2026-12-01). dbdiagram.io: Import → PostgreSQL 전용 (에디터에 붙이면 DBML 문법 오류. 에디터용은 docs/erd.dbml)
-- CHECK 제약은 COMMENT로 옮김. 뷰 2개(final.participation_role, participation_tech)와 인덱스는 없음. talent_v2 제외
-- 원본은 src/main/resources/db/migration. 스키마를 바꾸면 이 파일도 같이 고침 (docs/erd.md "바꿀 때")

CREATE TABLE auth.app_user (
  user_id uuid NOT NULL DEFAULT gen_random_uuid(),
  login_id varchar(100) NOT NULL,
  password_hash varchar(100) NOT NULL,
  display_name varchar(100) NOT NULL,
  user_role varchar(20) NOT NULL,
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  refresh_version bigint NOT NULL DEFAULT 0,
  PRIMARY KEY (user_id),
  UNIQUE (login_id)
);

CREATE TABLE search.query_history (
  history_id uuid NOT NULL DEFAULT gen_random_uuid(),
  user_id uuid NOT NULL,
  question_text text NOT NULL,
  cypher text NOT NULL,
  cypher_params jsonb NOT NULL DEFAULT '{}',
  followups jsonb NOT NULL DEFAULT '[]',
  last_step integer NOT NULL DEFAULT 1,
  is_hidden boolean NOT NULL DEFAULT false,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  title varchar(60),
  is_pinned boolean NOT NULL DEFAULT false,
  result_count integer,
  archived_steps jsonb NOT NULL DEFAULT '{}',
  step_parents jsonb NOT NULL DEFAULT '{}',
  PRIMARY KEY (history_id)
);

CREATE TABLE identity.person (
  person_id varchar(10) NOT NULL,
  person_name varchar(100) NOT NULL,
  start_year date NOT NULL,
  ax_start_year date NOT NULL,
  revision bigint NOT NULL DEFAULT 1,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (person_id)
);

CREATE TABLE master.change_log (
  change_id uuid NOT NULL DEFAULT gen_random_uuid(),
  entity varchar(30) NOT NULL,
  entity_key varchar(10),
  change varchar(30) NOT NULL,
  status varchar(20) NOT NULL DEFAULT 'applied',
  task_id uuid,
  before_value jsonb,
  after_value jsonb,
  reason text,
  requested_by uuid,
  changed_by uuid,
  requested_at timestamptz,
  changed_at timestamptz,
  PRIMARY KEY (change_id)
);

CREATE TABLE master.client (
  client_id varchar(10) NOT NULL,
  name varchar(200) NOT NULL,
  display_name varchar(200) NOT NULL,
  abbr varchar(30),
  dart_code varchar(30),
  domain_id varchar(10) NOT NULL,
  code_note text,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (client_id)
);

CREATE TABLE master.domain (
  domain_id varchar(10) NOT NULL,
  name varchar(100) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (domain_id)
);

CREATE TABLE master.program (
  program_id varchar(10) NOT NULL,
  name varchar(300) NOT NULL,
  client_id varchar(10) NOT NULL,
  type varchar(20) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (program_id)
);

CREATE TABLE master.project (
  project_id varchar(10) NOT NULL,
  name varchar(300) NOT NULL,
  client_id varchar(10) NOT NULL,
  domain_id varchar(10) NOT NULL,
  program_id varchar(10),
  contract_start date NOT NULL,
  contract_end date NOT NULL,
  revision bigint NOT NULL DEFAULT 1,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (project_id)
);

CREATE TABLE master.role (
  role_id varchar(10) NOT NULL,
  name varchar(50) NOT NULL,
  role_group varchar(10) NOT NULL,
  full_name varchar(100),
  ko_name varchar(100),
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (role_id)
);

CREATE TABLE master.tech (
  tech_id varchar(10) NOT NULL,
  name varchar(100) NOT NULL,
  category varchar(100) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (tech_id)
);

CREATE TABLE source.document (
  source_id uuid NOT NULL DEFAULT gen_random_uuid(),
  bucket varchar(100) NOT NULL,
  object_key text NOT NULL,
  s3_version_id text,
  content_hash varchar(64) NOT NULL,
  ingested_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (source_id),
  UNIQUE (bucket, object_key, content_hash)
);

CREATE TABLE source."row" (
  row_id varchar(20) NOT NULL,
  source_revision bigint NOT NULL,
  source_id uuid NOT NULL,
  person_id varchar(10) NOT NULL,
  source_locator text,
  raw_json jsonb NOT NULL,
  raw_hash varchar(64) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (row_id, source_revision)
);

CREATE TABLE dictionary.catalog (
  catalog_id integer NOT NULL,
  revision bigint NOT NULL,
  schema_version integer NOT NULL DEFAULT 3,
  dictionary_version varchar(20) NOT NULL DEFAULT '0.4.0',
  baseline_cutoff date NOT NULL DEFAULT '2022-12-31',
  auto_confirm_threshold numeric(3,2) NOT NULL DEFAULT 0.85,
  auto_register_threshold numeric(3,2) NOT NULL DEFAULT 0.95,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (catalog_id)
);

CREATE TABLE dictionary.rule (
  rule_id uuid NOT NULL DEFAULT gen_random_uuid(),
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (rule_id)
);

CREATE TABLE dictionary.rule_version (
  rule_id uuid NOT NULL,
  revision bigint NOT NULL,
  entity_type varchar(20) NOT NULL,
  alias_key text NOT NULL,
  alias_text text,
  scope_key text,
  conditions jsonb DEFAULT '{}',
  project_id varchar(10),
  client_id varchar(10),
  role_id varchar(10),
  tech_id varchar(10),
  origin varchar(20) NOT NULL,
  evidence_decision_id uuid,
  status varchar(20) NOT NULL DEFAULT 'active',
  block_reason varchar(30),
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (rule_id, revision)
);

CREATE TABLE work.career (
  row_id varchar(20) NOT NULL,
  source_revision bigint NOT NULL,
  pre_hire boolean,
  performed_project_name text,
  period_start date,
  period_end date,
  duration_months integer,
  period_end_type varchar(20),
  load_phase varchar(20),
  review_status varchar(20) NOT NULL DEFAULT 'pending',
  pending_branches text[] DEFAULT '{}',
  revision bigint NOT NULL DEFAULT 1,
  evaluated_catalog_revision bigint,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (row_id, source_revision)
);

CREATE TABLE work.decision_log (
  decision_id uuid NOT NULL DEFAULT gen_random_uuid(),
  item_id uuid NOT NULL,
  item_revision bigint NOT NULL,
  method varchar(10) NOT NULL,
  task_id uuid,
  actor_id uuid,
  before_value jsonb,
  after_value jsonb,
  input_fingerprint varchar(64),
  rule_id uuid,
  rule_revision bigint,
  catalog_revision bigint,
  model_info jsonb,
  reason text,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (decision_id)
);

CREATE TABLE work.norm_item (
  item_id uuid NOT NULL DEFAULT gen_random_uuid(),
  row_id varchar(20) NOT NULL,
  source_revision bigint NOT NULL,
  source_locator text,
  branch varchar(20) NOT NULL,
  field_name varchar(20) NOT NULL,
  display_order integer NOT NULL DEFAULT 0,
  raw_value text NOT NULL DEFAULT '',
  alias_key text,
  status varchar(20) NOT NULL DEFAULT 'pending',
  reason_code varchar(30),
  project_id varchar(10),
  client_id varchar(10),
  domain_id varchar(10),
  role_id varchar(10),
  tech_id varchar(10),
  proposed_by varchar(10),
  confidence numeric(5,4),
  applied_rule_id uuid,
  applied_rule_revision bigint,
  evaluated_catalog_revision bigint,
  input_fingerprint varchar(64),
  revision bigint NOT NULL DEFAULT 1,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (item_id)
);

CREATE TABLE work.review_task (
  task_id uuid NOT NULL DEFAULT gen_random_uuid(),
  row_id varchar(20) NOT NULL,
  source_revision bigint NOT NULL,
  branch varchar(20) NOT NULL,
  status varchar(20) NOT NULL,
  reason_codes text[] NOT NULL,
  candidates jsonb NOT NULL DEFAULT '[]',
  context jsonb,
  assignee_id uuid,
  answer_action varchar(20),
  answer_value jsonb,
  answer_comment text,
  register_alias boolean NOT NULL DEFAULT false,
  answered_by uuid,
  answered_at timestamptz,
  opened_career_revision bigint NOT NULL,
  revision bigint NOT NULL DEFAULT 1,
  lease_expires_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  resolved_at timestamptz,
  PRIMARY KEY (task_id),
  UNIQUE (row_id, source_revision, branch, opened_career_revision)
);

CREATE TABLE work.review_task_item (
  task_id uuid NOT NULL,
  item_id uuid NOT NULL,
  PRIMARY KEY (task_id, item_id)
);

CREATE TABLE final.approval (
  approval_id uuid NOT NULL DEFAULT gen_random_uuid(),
  row_id varchar(20) NOT NULL,
  source_revision bigint NOT NULL,
  approved_by uuid,
  career_revision bigint NOT NULL,
  catalog_revision bigint,
  approved_snapshot jsonb NOT NULL,
  snapshot_hash varchar(64) NOT NULL,
  approved_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (approval_id),
  UNIQUE (approval_id, row_id)
);

CREATE TABLE final.participation (
  participation_id varchar(20) NOT NULL,
  person_id varchar(10) NOT NULL,
  pre_hire boolean NOT NULL DEFAULT false,
  project_id varchar(10),
  program_id varchar(10),
  client_id varchar(10) NOT NULL,
  domain_id varchar(10) NOT NULL,
  period_start date,
  period_end date,
  duration_months integer,
  period_end_type varchar(20) NOT NULL,
  publish_revision bigint NOT NULL DEFAULT 1,
  published_at timestamptz,
  PRIMARY KEY (participation_id)
);

CREATE TABLE final.participation_segment (
  row_id varchar(20) NOT NULL,
  approval_id uuid NOT NULL,
  participation_id varchar(20) NOT NULL,
  segment_no integer NOT NULL,
  performed_project_name text,
  period_start date,
  period_end date,
  duration_months integer,
  period_end_type varchar(20) NOT NULL,
  PRIMARY KEY (row_id),
  UNIQUE (approval_id),
  UNIQUE (participation_id, segment_no)
);

CREATE TABLE final.person_tech (
  person_id varchar(10) NOT NULL,
  tech_id varchar(10) NOT NULL,
  proficiency varchar(2) NOT NULL,
  project_count integer NOT NULL DEFAULT 0,
  declared boolean NOT NULL DEFAULT false,
  publish_revision bigint NOT NULL DEFAULT 1,
  PRIMARY KEY (person_id, tech_id)
);

CREATE TABLE final.person_profile (
  person_id varchar(10) NOT NULL,
  career_started_on date,
  joined_company_on date,
  has_source_profile boolean NOT NULL DEFAULT false,
  certifications jsonb NOT NULL DEFAULT '[]',
  expert_activities text,
  awards text,
  summary text,
  summary_source_hash varchar(64),
  summary_model varchar(60),
  summary_prompt_version varchar(30),
  summary_generated_at timestamptz,
  summary_status varchar(20) NOT NULL DEFAULT 'pending',
  summary_attempt_count integer NOT NULL DEFAULT 0,
  summary_lease_expires_at timestamptz,
  summary_last_error text,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (person_id)
);

CREATE TABLE final.segment_role (
  row_id varchar(20) NOT NULL,
  role_id varchar(10) NOT NULL,
  PRIMARY KEY (row_id, role_id)
);

CREATE TABLE final.segment_tech (
  row_id varchar(20) NOT NULL,
  tech_id varchar(10) NOT NULL,
  PRIMARY KEY (row_id, tech_id)
);

CREATE TABLE ops.outbox (
  event_id uuid NOT NULL DEFAULT gen_random_uuid(),
  aggregate varchar(20) NOT NULL,
  aggregate_id varchar(20) NOT NULL,
  person_id varchar(10) NOT NULL,
  publish_revision bigint NOT NULL,
  event_type varchar(10) NOT NULL,
  payload_schema_version integer NOT NULL DEFAULT 1,
  payload jsonb NOT NULL,
  payload_hash varchar(64) NOT NULL,
  status varchar(20) NOT NULL DEFAULT 'pending',
  attempt_count integer NOT NULL DEFAULT 0,
  next_retry_at timestamptz,
  locked_by varchar(100),
  lease_token uuid,
  lease_expires_at timestamptz,
  last_error text,
  created_at timestamptz NOT NULL DEFAULT now(),
  sent_at timestamptz,
  PRIMARY KEY (event_id),
  UNIQUE (aggregate, aggregate_id, publish_revision, event_type)
);

CREATE TABLE ops.refresh_job (
  job_id uuid NOT NULL DEFAULT gen_random_uuid(),
  trigger_type varchar(30) NOT NULL,
  rule_id uuid,
  change_id uuid,
  status varchar(20) NOT NULL,
  attempt_count integer NOT NULL DEFAULT 0,
  lease_expires_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (job_id)
);

CREATE TABLE ops.refresh_target (
  job_id uuid NOT NULL,
  row_id varchar(20) NOT NULL,
  expected_source_revision bigint NOT NULL,
  expected_career_revision bigint,
  expected_catalog_revision bigint,
  status varchar(20) NOT NULL,
  PRIMARY KEY (job_id, row_id)
);

-- 관계
ALTER TABLE search.query_history ADD FOREIGN KEY (user_id) REFERENCES auth.app_user(user_id);
ALTER TABLE master.change_log ADD FOREIGN KEY (task_id) REFERENCES work.review_task(task_id);
ALTER TABLE master.client ADD FOREIGN KEY (domain_id) REFERENCES master.domain(domain_id);
ALTER TABLE master.program ADD FOREIGN KEY (client_id) REFERENCES master.client(client_id);
ALTER TABLE master.project ADD FOREIGN KEY (client_id) REFERENCES master.client(client_id);
ALTER TABLE master.project ADD FOREIGN KEY (domain_id) REFERENCES master.domain(domain_id);
ALTER TABLE master.project ADD FOREIGN KEY (program_id) REFERENCES master.program(program_id);
ALTER TABLE source."row" ADD FOREIGN KEY (person_id) REFERENCES identity.person(person_id);
ALTER TABLE source."row" ADD FOREIGN KEY (source_id) REFERENCES source.document(source_id);
ALTER TABLE dictionary.rule_version ADD FOREIGN KEY (client_id) REFERENCES master.client(client_id);
ALTER TABLE dictionary.rule_version ADD FOREIGN KEY (evidence_decision_id) REFERENCES work.decision_log(decision_id);
ALTER TABLE dictionary.rule_version ADD FOREIGN KEY (project_id) REFERENCES master.project(project_id);
ALTER TABLE dictionary.rule_version ADD FOREIGN KEY (role_id) REFERENCES master.role(role_id);
ALTER TABLE dictionary.rule_version ADD FOREIGN KEY (rule_id) REFERENCES dictionary.rule(rule_id);
ALTER TABLE dictionary.rule_version ADD FOREIGN KEY (tech_id) REFERENCES master.tech(tech_id);
ALTER TABLE work.career ADD FOREIGN KEY (row_id, source_revision) REFERENCES source."row"(row_id, source_revision);
ALTER TABLE work.decision_log ADD FOREIGN KEY (item_id) REFERENCES work.norm_item(item_id);
ALTER TABLE work.decision_log ADD FOREIGN KEY (rule_id, rule_revision) REFERENCES dictionary.rule_version(rule_id, revision);
ALTER TABLE work.decision_log ADD FOREIGN KEY (task_id) REFERENCES work.review_task(task_id);
ALTER TABLE work.norm_item ADD FOREIGN KEY (applied_rule_id, applied_rule_revision) REFERENCES dictionary.rule_version(rule_id, revision);
ALTER TABLE work.norm_item ADD FOREIGN KEY (client_id) REFERENCES master.client(client_id);
ALTER TABLE work.norm_item ADD FOREIGN KEY (domain_id) REFERENCES master.domain(domain_id);
ALTER TABLE work.norm_item ADD FOREIGN KEY (project_id) REFERENCES master.project(project_id);
ALTER TABLE work.norm_item ADD FOREIGN KEY (role_id) REFERENCES master.role(role_id);
ALTER TABLE work.norm_item ADD FOREIGN KEY (row_id, source_revision) REFERENCES work.career(row_id, source_revision);
ALTER TABLE work.norm_item ADD FOREIGN KEY (tech_id) REFERENCES master.tech(tech_id);
ALTER TABLE work.review_task ADD FOREIGN KEY (row_id, source_revision) REFERENCES work.career(row_id, source_revision);
ALTER TABLE work.review_task_item ADD FOREIGN KEY (item_id) REFERENCES work.norm_item(item_id);
ALTER TABLE work.review_task_item ADD FOREIGN KEY (task_id) REFERENCES work.review_task(task_id);
ALTER TABLE final.approval ADD FOREIGN KEY (row_id, source_revision) REFERENCES work.career(row_id, source_revision);
ALTER TABLE final.participation ADD FOREIGN KEY (client_id) REFERENCES master.client(client_id);
ALTER TABLE final.participation ADD FOREIGN KEY (domain_id) REFERENCES master.domain(domain_id);
ALTER TABLE final.participation ADD FOREIGN KEY (person_id) REFERENCES identity.person(person_id);
ALTER TABLE final.participation ADD FOREIGN KEY (program_id) REFERENCES master.program(program_id);
ALTER TABLE final.participation ADD FOREIGN KEY (project_id) REFERENCES master.project(project_id);
ALTER TABLE final.participation_segment ADD FOREIGN KEY (approval_id, row_id) REFERENCES final.approval(approval_id, row_id);
ALTER TABLE final.participation_segment ADD FOREIGN KEY (participation_id) REFERENCES final.participation(participation_id);
ALTER TABLE final.person_profile ADD FOREIGN KEY (person_id) REFERENCES identity.person(person_id);
ALTER TABLE final.person_tech ADD FOREIGN KEY (person_id) REFERENCES identity.person(person_id);
ALTER TABLE final.person_tech ADD FOREIGN KEY (tech_id) REFERENCES master.tech(tech_id);
ALTER TABLE final.segment_role ADD FOREIGN KEY (role_id) REFERENCES master.role(role_id);
ALTER TABLE final.segment_role ADD FOREIGN KEY (row_id) REFERENCES final.participation_segment(row_id);
ALTER TABLE final.segment_tech ADD FOREIGN KEY (row_id) REFERENCES final.participation_segment(row_id);
ALTER TABLE final.segment_tech ADD FOREIGN KEY (tech_id) REFERENCES master.tech(tech_id);
ALTER TABLE ops.outbox ADD FOREIGN KEY (person_id) REFERENCES identity.person(person_id);
ALTER TABLE ops.refresh_job ADD FOREIGN KEY (change_id) REFERENCES master.change_log(change_id);
ALTER TABLE ops.refresh_job ADD FOREIGN KEY (rule_id) REFERENCES dictionary.rule(rule_id);
ALTER TABLE ops.refresh_target ADD FOREIGN KEY (job_id) REFERENCES ops.refresh_job(job_id);
ALTER TABLE ops.refresh_target ADD FOREIGN KEY (row_id, expected_source_revision) REFERENCES work.career(row_id, source_revision);


-- 설명 (dbdiagram에서 Note로 보임). 값 목록 CHECK는 컬럼 설명, 나머지 CHECK는 테이블 설명에
COMMENT ON TABLE auth.app_user IS '로그인 계정. 관리자가 발급 (회원가입 없음). 지우지 않고 is_active=false로 막음';
COMMENT ON COLUMN auth.app_user.user_role IS 'USER | ADMIN';
COMMENT ON TABLE search.query_history IS 'User1 질문 기록. 꼬리 질문은 followups 배열에, last_step은 마지막 단계 번호, step_parents는 갈라진 단계의 앞 단계 번호 / 규칙: last_step >= 1; (result_count IS NULL) OR (result_count >= 0)';
COMMENT ON TABLE identity.person IS '인재. person_name은 실명이라 로그·응답 밖으로 안 냄';
COMMENT ON TABLE master.change_log IS '마스터 변경 요청·반영 기록. 검토 카드(task)에서 요청될 수 있음 / 규칙: (status <> ''applied'') OR ((entity_key IS NOT NULL) AND (changed_at IS NOT NULL)); (status <> ''requested'') OR (requested_at IS NOT NULL)';
COMMENT ON COLUMN master.change_log.status IS 'requested | applied | rejected';
COMMENT ON TABLE master.client IS '고객사. domain에 속함';
COMMENT ON TABLE master.domain IS '산업 분야';
COMMENT ON TABLE master.program IS '사업 묶음(단계형, 연도별 등). client에 속함';
COMMENT ON COLUMN master.program.type IS '단계형 | 일반 | 연도별 운영 | 연도별 용역 | 대형';
COMMENT ON TABLE master.project IS '프로젝트. client·domain 필수, program은 선택';
COMMENT ON TABLE master.role IS '역할';
COMMENT ON TABLE master.tech IS '기술';
COMMENT ON TABLE source.document IS 'S3 원본 파일 한 건 (bucket, key, 해시)';
COMMENT ON TABLE source."row" IS '원본 파일의 경력 한 줄. (row_id, source_revision)으로 원본이 바뀔 때마다 새 판';
COMMENT ON TABLE dictionary.catalog IS '사전 전체 상태 한 행(catalog_id=1). 사전 버전, 확신도 기준값, 리비전';
COMMENT ON TABLE dictionary.rule IS '별칭 규칙의 ID만 (내용은 rule_version)';
COMMENT ON TABLE dictionary.rule_version IS '별칭 규칙의 판별 내용. alias_key → master ID 하나. status active/blocked/inactive / 규칙: (status = ''blocked'') = (block_reason IS NOT NULL)';
COMMENT ON COLUMN dictionary.rule_version.block_reason IS 'NULL | AMBIGUOUS | CONFLICT';
COMMENT ON COLUMN dictionary.rule_version.alias_key IS '정규화한 조회 키 (앞뒤 공백 제거, 공백 하나로, 소문자). 매칭은 이 칸으로만';
COMMENT ON COLUMN dictionary.rule_version.alias_text IS '별칭 원래 표기 (화면 표시용, V6). NULL이면 alias_key를 보여 줌';
COMMENT ON COLUMN dictionary.rule_version.entity_type IS 'client | tech | role | project';
COMMENT ON COLUMN dictionary.rule_version.origin IS 'baseline | user2 | jev';
COMMENT ON COLUMN dictionary.rule_version.status IS 'active | blocked | inactive';
COMMENT ON TABLE work.career IS '경력 한 줄의 정규화 상태 (기간, 입사 전 여부, 검토 상태) / 규칙: ((period_start IS NOT NULL) AND (period_end IS NOT NULL)) OR (duration_months IS NOT NULL); duration_months > 0';
COMMENT ON COLUMN work.career.period_end_type IS 'recorded | planned';
COMMENT ON COLUMN work.career.duration_months IS '개월 수. 날짜가 있으면 트리거가 계산(다 채운 개월 + 15일 이상 남으면 올림, 최소 1, 참여 중이면 오늘까지). 날짜 없으면 원천의 N개월';
COMMENT ON COLUMN final.participation.duration_months IS '개월 수. 날짜가 있으면 트리거가 계산(다 채운 개월 + 15일 이상 남으면 올림, 최소 1, 참여 중이면 오늘까지). 날짜 없으면 원천의 N개월';
COMMENT ON COLUMN final.participation_segment.duration_months IS '개월 수. 날짜가 있으면 트리거가 계산(다 채운 개월 + 15일 이상 남으면 올림, 최소 1, 참여 중이면 오늘까지). 날짜 없으면 원천의 N개월';
COMMENT ON COLUMN work.career.review_status IS 'auto | pending | approved | held';
COMMENT ON COLUMN work.career.load_phase IS 'baseline | incremental';
COMMENT ON TABLE work.decision_log IS '판정 기록 (사전 / Jev / User2). 누가 무엇을 왜 바꿨는지';
COMMENT ON COLUMN work.decision_log.method IS 'dict | jev | user2';
COMMENT ON TABLE work.norm_item IS '경력 한 줄을 갈래(branch)·항목별로 쪼갠 판정 단위. 후보 master ID와 확신도';
COMMENT ON COLUMN work.norm_item.reason_code IS 'NULL | LOW_PROB | UNSURE | NOT_LISTED | END_LOW | LIMIT | NEW_CLIENT | NO_CANDIDATE | CLIENT_BLANK | DURATION_ONLY | PERIOD_FORMAT | HIRE_DATE_UNKNOWN';
COMMENT ON COLUMN work.norm_item.branch IS 'client_project | tech | role | period';
COMMENT ON COLUMN work.norm_item.field_name IS 'client | project | tech | role | period';
COMMENT ON COLUMN work.norm_item.proposed_by IS 'dict | jev | user2';
COMMENT ON COLUMN work.norm_item.status IS 'auto | pending | approved | rejected';
COMMENT ON TABLE work.review_task IS 'User2 검토 카드. 경력 한 줄 × 갈래 하나 / 규칙: (status = ''open'') OR (answer_action IS NOT NULL); (status = ''held'') = (NOT (answer_action IS DISTINCT FROM ''hold''))';
COMMENT ON COLUMN work.review_task.answer_action IS 'approve | change | hold | reject | request_master';
COMMENT ON COLUMN work.review_task.branch IS 'client_project | tech | role | period';
COMMENT ON COLUMN work.review_task.status IS 'open | answered | held';
COMMENT ON TABLE work.review_task_item IS '카드에 묶인 norm_item';
COMMENT ON TABLE final.approval IS '경력 한 줄의 승인 스냅샷';
COMMENT ON TABLE final.participation IS '확정된 참여 (사람 × 프로젝트). Neo4j로 나가는 단위 / 규칙: pre_hire OR (project_id IS NOT NULL); ((period_start IS NOT NULL) AND (period_end IS NOT NULL)) OR (duration_months IS NOT NULL); duration_months > 0';
COMMENT ON COLUMN final.participation.period_end_type IS 'recorded | planned';
COMMENT ON TABLE final.participation_segment IS '참여를 이루는 경력 줄(세그먼트) / 규칙: segment_no >= 1';
COMMENT ON COLUMN final.participation_segment.period_end_type IS 'recorded | planned';
COMMENT ON TABLE final.person_tech IS '사람의 기술 숙련도 (상/중/하)';
COMMENT ON COLUMN final.person_tech.proficiency IS '상 | 중 | 하';
COMMENT ON TABLE final.person_profile IS '인물 상세용 프로필(자격증, 전문활동, 포상)과 3줄 요약 (V11)';
COMMENT ON COLUMN final.person_profile.has_source_profile IS '원천 프로필을 옮겨 왔는지';
COMMENT ON COLUMN final.person_profile.certifications IS '자격증 목록 [{cert_name, issuer, acquired_date}]';
COMMENT ON COLUMN final.person_profile.summary IS '확정 이력과 프로필로 만든 3줄 요약';
COMMENT ON COLUMN final.person_profile.summary_model IS '요약을 만든 모델. rule이면 LLM 없이 규칙으로 만든 요약';
COMMENT ON COLUMN final.person_profile.summary_status IS 'pending | processing | done | failed';
COMMENT ON TABLE final.segment_role IS '세그먼트의 역할';
COMMENT ON TABLE final.segment_tech IS '세그먼트의 기술';
COMMENT ON TABLE ops.outbox IS 'Neo4j 반영 이벤트 큐 (participation, person_tech)';
COMMENT ON COLUMN ops.outbox.aggregate IS 'participation | person_tech';
COMMENT ON COLUMN ops.outbox.event_type IS 'UPSERT | DELETE';
COMMENT ON COLUMN ops.outbox.status IS 'pending | sending | sent | failed';
COMMENT ON TABLE ops.refresh_job IS '사전·마스터·원본이 바뀌었을 때 재판정 작업';
COMMENT ON COLUMN ops.refresh_job.trigger_type IS 'RULE_CHANGE | MASTER_CHANGE | SOURCE_CHANGE';
COMMENT ON TABLE ops.refresh_target IS '재판정 작업 대상 경력 줄';
COMMENT ON COLUMN work.review_task.assignee_id IS 'auth.app_user.user_id (FK 없음)';
COMMENT ON COLUMN work.review_task.answered_by IS 'auth.app_user.user_id (FK 없음)';
COMMENT ON COLUMN work.decision_log.actor_id IS 'auth.app_user.user_id (FK 없음)';
COMMENT ON COLUMN final.approval.approved_by IS 'auth.app_user.user_id (FK 없음)';
COMMENT ON COLUMN master.change_log.requested_by IS 'auth.app_user.user_id (FK 없음)';
COMMENT ON COLUMN master.change_log.changed_by IS 'auth.app_user.user_id (FK 없음)';
