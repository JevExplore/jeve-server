# 검색 에이전트 내부 API 명세

Spring(jeve-server)이 부르는 검색 에이전트(graphdb 쪽 FastAPI) API. 화면(jeve-client)은 에이전트를 직접 부르지 않고 7절의 Spring API만 부름.

- 기존 질문 API(#23)에 칸을 늘림 (되묻기 `/search/answers`·`status: "ask"`는 jeve-graphdb#68(PR #72, 12/01 머지)에서 제거 완료, 서버는 #118에서 제거). **[추가]** 표시가 새로 요청하는 것
- 값이 정해지지 않은 건 **[확인 필요]**로 표시. 에이전트 쪽에서 다르게 하려면 이 문서를 고쳐서 PR로 알려 주세요
- 기준 화면: Figma User1 / Main (관계 그래프, 결과 인물, 인물 상세 모달 96:31). client 타입은 `jeve-client/src/features/graph/types.ts`

## 1. 공통

| 항목 | 값 |
|---|---|
| 주소 | 클러스터 내부 `http://jeve-search-agent:8000` (Spring `SEARCH_AGENT_BASE_URL`) |
| 인증 | `X-Internal-Token` 헤더. Spring `INTERNAL_API_TOKEN`과 같은 값인지 확인. 다르면 401 |
| 사용자 | 요청 본문(GET은 쿼리)에 `user_id`. Spring이 로그인 토큰에서 꺼내 넣음. 세션은 이 사용자 것만 이어서 쓸 수 있음 |
| 이름 규칙 | 요청, 응답 모두 snake_case. Spring이 화면에 내려줄 때 camelCase로 바꿈 |
| 시간 제한 | 에이전트는 55초 넘으면 `UPSTREAM_FAILED`로 끊음. Spring 읽기 제한 65초 |
| 로그 | 질문 원문, `rows`, `people`에 실명이 들어가니 에이전트도 본문은 로그에 안 남김 |

### 오류

HTTP 상태 + `{"error": "<키>"}`. 키별로 Spring이 화면 오류 코드로 바꿈.

| 키 | HTTP | Spring 코드 | 언제 |
|---|---|---|---|
| `INVALID_PREVIOUS` | 400 | SEARCH4001 | `previous_session_id`로 이어서 검색할 수 없음 |
| `SESSION_NOT_FOUND` | 404 | SEARCH4041 | 없거나 끝났거나 남의 세션 |
| `INVALID_CONDITION` **[추가]** | 400 | COMMON400 | 조건 빼기(9절)에서 그 세션에 없거나 뺄 수 없는 조건 |
| `NOT_FOUND` **[추가]** | 404 | SEARCH4042 | 그래프에 없는 노드, 사람 |
| `UPSTREAM_FAILED` | 502 | SEARCH5021 | LLM, Neo4j 호출 실패, 55초 초과 |
| `NOT_REPLAYABLE` **[추가]** | 409 | SEARCH4091 | 다시 열기(8절)에서 저장된 기록을 지금 그래프로 다시 만들 수 없음. 다시 시도해도 같아서 새 검색으로 안내 |
| `PERIOD_UNAVAILABLE` **[추가]** | 409 | SEARCH4092 | 기간 다시 조회(8절)인데 기간 필터를 쓸 수 없는 기록 |
| `CONFIG_MISSING` | 500 | COMMON500 | 에이전트 설정 누락 |

### 식별자

| 노드 | `kind` | `id` (접두어 코드 그대로 사용) |
|---|---|---|
| 사람 | `person` | `person_id` (예: `V0145`) |
| 프로젝트 | `project` | 프로젝트 코드 (예: `P0716`) |
| 사업 | `program` | 사업 코드 (예: `B0040`) |
| 고객사 | `client` | 고객사 코드 (예: `C0042`) |
| 도메인 | `domain` | 도메인 코드 (예: `D0007`) |
| 기술 | `skill` | 기술 코드 (예: `S0068`) |

- `id`는 접두어(`V`, `P`, `B`, `C`, `D`, `S`)로 나뉘어 그래프 전체에서 겹치지 않으므로 코드를 그대로 씀 (`jeve-graphdb#77` 확정)
- `rows`, `people`의 사람은 `person_id`, 그래프 노드는 `id`. 같은 사람이면 같은 값

## 2. 질문 보내기 `POST /search/questions`

요청 (기존과 같음)

```json
{"question": "SK하이닉스 KEPLA 같이 한 사람", "previous_session_id": null, "user_id": "8ccc9811-..."}
```

응답은 `status`마다 칸이 다름.

### `ready`

```json
{
  "status": "ready",
  "session_id": "s-1",
  "notes": ["'금융' 후보를 모두 넣었어요"],
  "shape": {"type": "find"},
  "total": 8,
  "rows": [{"person_id": "V0067", "person_name": "김민수"}],
  "context": {
    "program": {"code": "B0012", "name": "KEPLA"},
    "client": {"code": "C0002", "name": "SK하이닉스"},
    "criteria": "program",
    "period": {"from": "2022-01", "to": "2026-06"}
  },
  "people": [ ... ],
  "evidence": {"nodes": [ ... ], "edges": [ ... ]},
  "order": "recommended",
  "orders": [{"key": "default", "label": "추천순", "selected": true}, {"key": "name", "label": "이름순", "selected": false}],
  "suggestions": [{"key": "tech:S0036", "label": "Java 써 본 사람", "total": 4}]
}
```

| 칸 | 기존/추가 | 설명 |
|---|---|---|
| `session_id` | 기존 | 다음 질문의 `previous_session_id`로 씀 |
| `notes` | 기존 | 해석하면서 넣은 가정, 안내 (빈 배열 가능) |
| `shape` | 기존 | 답 모양. 아래 2-1 |
| `total` | 기존 | `rows` 전체 행 수 (`rows`가 잘렸어도 전체). `find`, `top_n`은 사람 수, `group_count`는 그룹 수, `count`, `aggregate`는 항상 1 (사람이 0명이어도 결과 행 한 줄). Text2Cypher 답(`table`, `value`)은 실행을 500줄(graphdb `text2cypher/guard.py` `MAX_ROWS`)에서 끊고, 끊긴 경우에만 전체 수를 따로 셈. 세기가 실패하거나 시간이 모자라면 `null`이라 `null`이면 500건보다 많다는 것만 확실함 (화면은 "500건 이상") **[추가]** |
| `rows` | 기존 | 답 모양별 행. 아래 2-1 |
| `columns` | **[추가]** | Text2Cypher 답(`table`, `value`)만. `rows` 칸 이름을 보여 줄 순서대로. 조건 블록 답에는 없음 |
| `context` | **[추가]** | 질문에서 정해진 조건. 화면 필터 초기값과 제목. 없는 칸은 `null` |
| `people` | **[추가]** | 결과 인물 요약. 사람이 나오는 답(`find`, `top_n`)에서만. 아래 2-2 |
| `evidence` | **[추가]** | 결과 인물이 조건에 맞은 근거 경로. 아래 2-3 (graphdb #42) |
| `order` | **[추가]** | 줄의 순서 (jeve-graphdb#215). `recommended` 추천순, `experience` 고른 값의 경험순, `hire` 입사일순, `career` 경력순, `question` 질문이 정한 순서, `name` 이름순. 사람 목록이 아니면 `null`. 추천순과 경험순이면 `rows`(기간별 `rows`도) 줄마다 `reasons`(이유 두 개까지)와 `weak`(약한 점 또는 `null`) |
| `orders` | **[추가]** | 고를 수 있는 정렬 기준 (jeve-graphdb#222). `key`를 9절 `order`로 보냄. 사람 찾기가 아니거나 고를 것이 없으면 빈 배열 |
| `suggestions` | **[추가]** | 5명 이상일 때 더해 볼 조건과 더했을 때 남는 인원 (jeve-graphdb#222). `key`를 9절 `add`로 보냄. 전에 있던 `follow_ups`(질문 문장) 대신임 |

`context`

| 칸 | 타입 | 설명 |
|---|---|---|
| `program` | `{code, name}` \| null | 질문에 나온 사업 (`master.program`) |
| `client` | `{code, name}` \| null | 질문에 나온 고객사 (`master.client`) |
| `criteria` | `"collab"` \| `"program"` \| null | 같이 한 기준: 실제 같은 프로젝트 / 같은 사업 (`master.program`) |
| `period` | `{from, to}` \| null | `YYYY-MM`. 질문에 기간이 없으면 null |

#### 2-1. `shape`별 `rows`

`shape`는 `condition_block_format.md` 5절 `answer_shape` 그대로. 행은 평면 객체로 줌. Spring은 안쪽 객체, 배열 안 객체 키까지 camelCase로 바꿈 (#53).

| `shape.type` | `shape` 추가 칸 | `rows` 한 줄 | 정렬 |
|---|---|---|---|
| `find` | 없음 | `{person_id, person_name}` | 사람 코드 순 |
| `count` | 없음 | `{count}` 한 줄. `count`는 사람 수 | - |
| `group_count` | `by` | `{group_id, group_name, count}` (`group_id`는 코드, `group_name`은 이름, `count`는 사람 수) | `count` 큰 순, 같으면 `group_id` 순 |
| `top_n` | `n`, `by` | `{person_id, person_name, value}` (`value`는 `by` 기준 값. `days`면 일수) | `value` 큰 순, 같으면 최근 순 |
| `aggregate` | `func`, `field` | `{value, people}` 한 줄 (`value`는 결과, 사람이 없으면 null. `people`은 계산에 든 사람 수) | - |
| `table` **[추가]** | `kind` (`person`, `project`, `client` 등) | `columns` 순서의 칸. 앞 두 칸은 늘 `{kind}_id`, `{kind}_name`, 셋째부터 질문마다 다름. 날짜는 `"YYYY-MM-DD"` 글자 | Cypher가 정한 순서 |
| `value` **[추가]** | 없음 | `columns` 한 칸의 한 줄. 지금은 Text2Cypher가 답한 인원 질문만이라 `{count}` | - |

- `find` 결과가 많으면 `rows`는 앞 100명까지, `total`은 전체 수 **[확인 필요]**
- `group_count`의 `group_id`는 역할·기술·고객사·도메인·사업 코드, `group_name`은 그 코드 노드의 이름. 노드를 못 찾으면 `group_name`은 `null` (graphdb `cypher_conversion/build.py` `group_tail`)
- `table`, `value`는 조건 블록으로 못 담는 질문(순서, 비교 등)을 Text2Cypher로 돌린 답. `rows`는 100건까지, `total`은 전체 수(500건 넘는데 세지 못했으면 `null`)
- `columns`는 Cypher 결과 첫 행의 칸 이름 순서 그대로 (graphdb `text2cypher/result.py` `columns_of`)
- Text2Cypher는 결과가 없으면 답 모양(표인지 값인지)을 몰라서 `rows: []` ready 대신 `end` + `guide`로 줌. 조회 실패도 `end`
- 예: `{"status": "ready", "shape": {"type": "table", "kind": "person"}, "columns": ["person_id", "person_name", "project_name", "period_start"], "rows": [{"person_id": "V0067", "person_name": "김OO", "project_name": "차세대 정보계 구축", "period_start": "2025-03-01"}], "total": 1, ...}`

#### 2-2. `people` 한 명

`rows`에 나온 사람과 같은 순서, 같은 사람. 화면 결과 인물 카드와 말풍선에 씀.

```json
{
  "person_id": "V0067",
  "name": "김민수",
  "years": 31,
  "roles": ["PM"],
  "phases": ["1차", "2차", "3차"],
  "skills": ["프로젝트 관리", "이슈관리"],
  "project_count": 30,
  "colleague_count": 75,
  "busy": "2027-03까지 투입 예정"
}
```

| 칸 | 설명 |
|---|---|
| `years` | 경력 연수 (입사 전 포함). 연차 구분(주니어, 미들, 시니어)은 화면이 이 값으로 계산 **[확인 필요: 기준 연수]** |
| `roles` | `context.program`이 있으면 그 사업에서 맡은 역할, 없으면 결과 근거 프로젝트에서 맡은 역할. 역할 master 이름 |
| `phases` | 그 사업에서 참여한 단계. 사업이 없거나 단계가 없으면 빈 배열 |
| `skills` | 숙련 순 상위 5개. 기술 master 이름 |
| `project_count` | 전체 참여 프로젝트 수 |
| `colleague_count` | 같은 프로젝트에 참여한 서로 다른 사람 수 |
| `busy` | 지금 하는 일이 끝나는 달. 끝나는 날을 모르면 "투입 중", 지금 하는 일이 없으면 `null` (jeve-graphdb#222). 에이전트가 이력을 아직 못 읽었거나 이력에 없는 사람이면 칸이 빠짐 (jeve-graphdb#234). `near`도 같음 |

- 등급(Master 등), 전문가 여부, 팀 같은 인사 정보는 에이전트가 안 줌. 나중에 Spring이 RDB에서 붙일 예정이고 지금 화면 응답에는 없음 (7절)

#### 2-3. `evidence` 근거 서브그래프

결과 인물마다 조건에 맞은 경로. 처음 그리는 그래프와 강조에 씀 (`jeve-graphdb#77` 합의 `attrs` 형식 기준, 에이전트는 snake_case로 응답하고 Spring이 7절 규칙으로 camelCase 변환).

```json
{
  "nodes": [
    {"id": "V0145", "kind": "person", "name": "김민수", "attrs": {
      "start_ym": "2016-01", "hire_ym": "2019-03", "career_years": 10,
      "project_count": 14, "colleague_count": 42,
      "top_skills": [{"id": "S0068", "name": "MySQL"}]}},
    {"id": "P0716", "kind": "project", "name": "신한은행 NEXOLA 외부 정보 수신 플랫폼 2차", "attrs": {
      "start": "2021-02", "end": "2022-03",
      "client": {"id": "C0042", "name": "신한은행"}, "domain": {"id": "D0007", "name": "제1금융"},
      "program": {"id": "B0040", "name": "신한은행 NEXOLA 외부 정보 수신 플랫폼"}, "phase": 2, "headcount": 11}},
    {"id": "B0040", "kind": "program", "name": "신한은행 NEXOLA 외부 정보 수신 플랫폼", "attrs": {
      "type": "단계형", "client": {"id": "C0042", "name": "신한은행"},
      "phase_count": 3, "start": "2019-03", "end": "2023-12"}},
    {"id": "C0042", "kind": "client", "name": "신한은행", "attrs": {
      "display_name": "신한은행", "abbr": null, "domain": {"id": "D0007", "name": "제1금융"}}},
    {"id": "D0007", "kind": "domain", "name": "제1금융", "attrs": {}},
    {"id": "S0068", "kind": "skill", "name": "MySQL", "attrs": {"category": "DB운영_RDB"}}
  ],
  "edges": [
    {"id": "V0145-PARTICIPATED_IN-P0716", "type": "PARTICIPATED_IN", "source": "V0145", "target": "P0716", "attrs": {
      "roles": [{"id": "R0015", "name": "DBA"}], "techs": [{"id": "S0094", "name": "Linux"}],
      "start": "2021-02", "end": "2022-03",
      "periods": [{"start": "2021-02", "end": "2021-12"}, {"start": "2022-01", "end": "2022-03"}],
      "days": 424, "duration_months": null, "planned": false}},
    {"id": "V0145-PRE_HIRE_SERVED-C0045", "type": "PRE_HIRE_SERVED", "source": "V0145", "target": "C0045", "attrs": {
      "roles": [{"id": "R0015", "name": "DBA"}],
      "techs": [{"id": "S0068", "name": "MySQL"}],
      "periods": [{"start": "2016-01", "end": "2018-07"}],
      "days": 942, "domain": {"id": "D0007", "name": "제1금융"}}},
    {"id": "V0145-HAS_SKILL-S0068", "type": "HAS_SKILL", "source": "V0145", "target": "S0068", "attrs": {
      "proficiency": "중", "project_count": 4, "declared": true}},
    {"id": "V0048-WORKED_WITH-V0145", "type": "WORKED_WITH", "source": "V0048", "target": "V0145", "attrs": {
      "shared_project_count": 5,
      "shared_projects": [{"id": "P0716", "name": "신한은행 NEXOLA 외부 정보 수신 플랫폼 2차"}],
      "overlap_days": 806}},
    {"id": "P0716-IN_PROGRAM-B0040", "type": "IN_PROGRAM", "source": "P0716", "target": "B0040", "attrs": {"phase": 2}},
    {"id": "P0716-FOR_CLIENT-C0042", "type": "FOR_CLIENT", "source": "P0716", "target": "C0042", "attrs": {}},
    {"id": "P0716-IN_DOMAIN-D0007", "type": "IN_DOMAIN", "source": "P0716", "target": "D0007", "attrs": {}}
  ],
  "paths": {
    "V0145": ["V0145-PARTICIPATED_IN-P0716", "P0716-IN_PROGRAM-B0040", "P0716-FOR_CLIENT-C0042"]
  }
}
```

공통 규칙: 코드 참조 객체는 `Ref = {"id", "name"}`, 날짜는 `"YYYY-MM"`, 모르는 값은 `null`, 빈 목록은 `[]`, 경력 연수(`career_years`)와 예정 여부(`planned`) 기준일은 데이터 기준일(`2026-12-01`).

노드 `{"id", "kind", "name", "attrs"}`:

| `kind` | `attrs` 칸 |
|---|---|
| `person` | `start_ym`, `hire_ym` (`YYYY-MM` \| null), `career_years` (숫자 \| null), `project_count`, `colleague_count`, `top_skills` (`Ref[]`, 숙련 순 최대 5개) |
| `project` | `start`, `end` (`YYYY-MM` \| null), `client` (`Ref` \| null), `domain` (`Ref` \| null), `program` (`Ref` \| null), `phase` (숫자 \| null), `headcount` (숫자) |
| `program` | `type` (문자 \| null), `client` (`Ref` \| null), `phase_count` (숫자), `start`, `end` (`YYYY-MM` \| null) |
| `client` | `display_name` (노드 `name`과 같은 공식 표시명), `abbr` (약칭 \| null), `domain` (`Ref` \| null) |
| `domain` | `{}` |
| `skill` | `category` (문자 \| null) |

관계 `{"id", "type", "source", "target", "attrs"}`:

| `type` | 방향 / `attrs` 칸 |
|---|---|
| `PARTICIPATED_IN` | 사람→프로젝트. `roles` (`Ref[]`), `techs` (`Ref[]`), `start`, `end` (`YYYY-MM` \| null), `periods` (`[{start, end}]`), `days` (숫자 \| null), `duration_months` (기간 없는 이력의 개월 수 \| null), `planned` (boolean) |
| `PRE_HIRE_SERVED` | 사람→고객사(입사 전 이력). 사람-고객사 한 쌍에 여러 줄이면 한 선으로 합침. `roles` (`Ref[]`), `techs` (`Ref[]`), `periods` (`[{start, end}]`), `days` (숫자 \| null), `domain` (`Ref` \| null) |
| `HAS_SKILL` | 사람→기술. `proficiency` (`"상"` \| `"중"` \| `"하"`), `project_count` (숫자), `declared` (boolean) |
| `WORKED_WITH` | 사람↔사람. `shared_project_count` (숫자), `shared_projects` (`Ref[]`), `overlap_days` (숫자). `id`는 코드가 작은 사람을 앞에 (`V0048-WORKED_WITH-V0145`) |
| `IN_PROGRAM` | 프로젝트→사업. `phase` (숫자 \| null) |
| `FOR_CLIENT` | 프로젝트·사업→고객사. `{}` |
| `IN_DOMAIN` | 프로젝트·고객사→도메인. `{}` |

- 관계 `id`는 `{source}-{type}-{target}`. 같은 두 노드 사이 같은 관계는 하나로 합침
- `paths` (선택): 결과 인물별 근거 선 ID 목록 `{"V0145": ["선 id", ...]}`. 결과 인물 hover 시 그 사람 경로만 강조하는 데 사용 (없으면 프론트에서 탐색으로 대체)
- 질문 조건에 쓰인 노드, 관계만. 사람 하나에 경로가 여러 개면 전부
- 노드 500개를 넘으면 자르고 `notes`에 알림 **[확인 필요]**. 자른 뒤에는 양 끝 노드가 모두 남은 관계만 줌
- 사람이 안 나오는 답(`count`, `group_count`, `aggregate`)은 `people: []`, `evidence: {"nodes": [], "edges": []}`

### `ready`의 쿼리 `cypher`, `cypher_params` **[요청]**

질문 기록에서 결과를 다시 열 때 쓰려고 Spring이 `search.query_history.cypher`, `cypher_params`(ERD 칸)에 저장함 (#81). 화면에는 안 내려감.

- `cypher`: 이 `ready` 결과를 만든 마지막 Cypher 문자열. 값은 문자열에 박지 말고 파라미터로
- `cypher_params`: 그 Cypher의 파라미터 객체. 없으면 `{}`. Spring은 안을 안 보고 그대로 저장했다가 8절로 돌려줌. 확정한 사업·고객사처럼 다시 열 때 새 세션 맥락을 되살리는 데 필요한 게 있으면 여기에 같이 넣어 줘야 함 (Spring에는 따로 저장할 칸이 없음)
- 쿼리가 없으면 Spring은 새 단계에 `''`를 저장하고 그 단계의 다시 열기는 409. 직전 단계의 쿼리·파라미터는 보관함
- 결과 인원과 쿼리는 Spring이 같은 UPDATE 한 번으로 저장함

```json
{"status": "ready", "session_id": "s-1", "...": "...",
 "cypher": "MATCH (p:Person)-[:PARTICIPATED_IN]->(:Project)-[:IN_PROGRAM]->(:Program {id: $program}) RETURN p", "cypher_params": {"program": "B0012"}}
```

### `ready`의 기간별 결과 `periods`, `period_unavailable` **[추가]** (jeve-graphdb#186, #170)

결과 화면 기간 필터(전체, 최근 1·3·5년)를 서버에서 다시 검색한 결과. 기존 `rows`, `total`, `result_count`는 전체 기간 그대로.

```json
{"status": "ready", "...": "...",
 "periods": {
   "all": {"from": null, "to": null, "total": 5, "rows": [ ... ]},
   "y1": {"from": "2025-01-01", "to": "2026-12-31", "total": 1, "rows": [ ... ]},
   "y3": null,
   "y5": {"from": "2021-01-01", "to": "2026-12-31", "total": 3, "rows": [ ... ]}
 },
 "period_unavailable": null}
```

- 최근 N년: 기준일 연도 - N년 1월 1일 ~ 기준일 연도 12월 31일 (화면 `recentPeriod`와 같은 기준)
- `rows`는 기간마다 100줄까지, 모양은 위 `rows`와 같음. 55초 안에 못 돌린 기간은 그 칸만 `null`
- 기간마다 `person_ids`: 그 기간에 맞은 사람 id 전체 (100줄로 자르기 전). 화면은 결과 인물 중 여기 없는 사람을 숨김. Text2Cypher가 행 상한에 걸려 다 모르면 `null` (화면은 참여 선 기준으로 거름). Spring 응답에서는 `personIds`
- 최근 1·3·5년 쿼리는 동시에 돌림
- `people`, `evidence`는 네 기간 결과 인물 합집합으로 한 번만 만듦
- 기간 판단: 참여 선 한 줄이 조건과 기간에 같이 맞아야 함. 프로젝트 기간(`pj.start`, `pj.end`)이 선택 기간과 겹쳐야 하고, 참여 날짜(`r.start`, `r.end`)가 있으면 그것도 겹쳐야 함. 참여 날짜가 없으면 프로젝트 기간만, 프로젝트 날짜가 없으면 참여 날짜만 보고 둘 다 없으면 뺌. 입사 전 이력은 그 이력 날짜만 봄
- 기간을 넣는 블록: 부정이 아닌 참여, 입사 전 이력, 비교 블록 양쪽. 기술 보유, 함께 일함, 입사 시기 등은 그대로
- Text2Cypher 질문은 같은 Cypher에 `$period_from`, `$period_to` 값만 바꿔 실행 (LLM 다시 안 부름). 저장되는 `cypher_params`에는 둘 다 `null`
- `period_unavailable`: 기간 필터를 못 쓰면 `periods: null`과 이유
  - `no_history`: 참여 조건이 없는 질문 (예: "AIX 쓸 줄 아는 사람")
  - `asked_period`: 질문에 기간이 이미 있음 (예: "2018년에 Spring 쓴 사람"). 지금 동작 그대로
  - `not_parameterized`: Text2Cypher가 기간 파라미터 없는 Cypher를 만듦

### `ready`의 조건별 인원 `conditions`, 조건이 하나만 안 맞는 사람 `near` **[추가]** (jeve-graphdb#212, #222, #180)

사람을 찾는 답이 5명 미만이면(세는 답과 순위는 0명이면) 조건을 하나씩 뺐을 때의 인원을 줌. 화면은 "Kafka 빼면 3명"처럼 보여 주고, 고르면 `key`를 9절 `remove`로 보냄.

```json
{"status": "ready", "total": 1, "...": "...",
 "conditions": [{"key": "0.tech", "label": "Kafka", "broader": null, "total": 3}, {"key": "0.wider", "label": "SKT", "broader": "통신", "total": 6}],
 "near": [{"person_id": "V0012", "person_name": "김민수", "missing": "0.tech", "reasons": ["SKT 24개월, 마지막 2026-06"], "weak": null, "busy": null}]}
```

- `label`은 질문에 쓴 말. `key`는 그 응답의 `session_id`와 같이만 씀
- `broader`가 있으면 빼는 대신 그 고객사의 도메인으로 넓히는 것
- 풀어도 인원이 그대로인 조건은 안 옴. 0명일 때 빼기만은 0명짜리도 옴 (하나를 빼고 더 뺄 수 있어서)
- `near`는 사람을 찾는 답에만. `missing`은 안 맞는 조건의 `key`. 기간, 횟수, 고객사 넓히기, 나머지 조건 순으로 6명까지. `busy`는 지금 하는 일
- 답이 충분하거나, Text2Cypher 답이거나, 기간을 골라 다시 연 결과이거나, 하나 빼면 조건이 안 남으면 `[]`
- LLM은 안 부름. 시간 안에 못 센 조건은 목록에서 빠짐

### `end`

검색하지 못한 이유(`reason`, jeve-graphdb#211), 안내 문구(`guide`)와 질문에서 찾지 못한 값 목록(`not_found`, `jeve-graphdb#81`).

```json
{
  "status": "end",
  "reason": "not_found",
  "guide": "고객사 목록에서 'LG전자'에 맞는 회사를 찾지 못해 검색할 수 없어요.\n'몽고'에 맞는 항목이 목록에 없어서 검색할 수 없어요.",
  "not_found": [
    {"field": "client", "text": "LG전자", "spans": [{"start": 0, "end": 4}]},
    {"field": "tech", "text": "몽고", "spans": [{"start": 12, "end": 14}]}
  ]
}
```

| 칸 | 설명 |
|---|---|
| `reason` **[추가]** | 화면 안내를 고르는 값. `empty`(Text2Cypher 결과 0건), `not_found`(목록에 없는 이름), `no_data`(데이터에 없는 정보), `no_condition`(조건 없는 사람 찾기), `off_topic`(인재 검색과 무관), `blocked`(지시를 바꾸려는 질문), `too_complex`(조회로 못 바꿈), `timeout`(시간 초과). 키 없이 도는 모드의 안내는 `null` (Spring 응답에서는 칸이 빠짐) |
| `guide` | 검색할 수 없는 이유 안내 문구 |
| `not_found` | 찾지 못한 표현 목록. 다른 이유(결과 없음, 지원하지 않는 질문 등)로 끝난 `end`는 빈 배열 `[]` |
| `not_found[].field` | 찾지 못한 분류 (`client`, `tech`, `role`, `domain`, `project` 등) |
| `not_found[].text` | 찾지 못한 표현 문자열 |
| `not_found[].spans` | 원문 질문에서 해당 표현이 나온 위치 `[{start, end}]`. 0부터 시작하는 유니코드 코드 포인트 기준 `[start, end)` (JS에서는 `Array.from(question).slice(start, end)`). 띄어쓰기·대소문자 차이는 무시하고, 분해 과정에서 원문 표현이 바뀌어 매칭되지 않으면 빈 배열 `[]` |

## 3. (제거됨) `POST /search/answers`

jeve-graphdb#68(PR #72, 12/01 머지)에서 되묻기 제거 완료. 서버도 #118에서 제거했으며, `status`는 `ready`와 `end` 두 가지만 사용.

## 4. 노드 이웃 `GET /graph/nodes/{id}/neighbors` **[추가]**

그래프에서 노드를 펼칠 때. 그 노드와 바로 이어진 노드, 관계(1단계).

- 쿼리: `user_id`, `limit`(기본 50, 최대 200). 이어서 받는 `offset`은 "더 보기" UI 추가 시점에 협의 (`jeve-graphdb#77`)
- 응답: `{"nodes": [...], "edges": [...], "total": 12, "truncated": false}`. 노드, 관계 형식은 2-3과 같음. 펼친 노드 자신도 `nodes`에 넣음
- `total` (필수): 펼친 노드를 뺀 전체 이웃 수. 일부만 내려왔을 때 "외 N명 더 보기" 표시용
- `limit`은 펼친 노드를 뺀 이웃 수. 넘으면 아래 순서로 앞에서 `limit`개만 주고 `truncated: true`
  - 이웃의 기준월이 늦은 순. 기준월은 사람이면 참여 프로젝트, 사업이면 그 단계 프로젝트 중 종료월이 있는 것의 가장 늦은 종료월, 프로젝트면 그 종료월. 하나도 없으면 기준월 없음
  - 종료월을 정할 수 없는 이웃(기술, 기간 없는 이력)은 뒤로
  - 종료월이 같거나 둘 다 없으면 이웃 `id` 오름차순
- 없는 `id`면 404 `NOT_FOUND`

## 5. 그래프에서 다시 묻기 `POST /graph/query` **[추가]**

결과 그래프 위에서 관계를 묻는 질문 ("이 중 React를 써 본 사람", "SOFA를 함께 한 사람").

요청

```json
{
  "session_id": "s-1",
  "question": "이 중 React를 써 본 사람",
  "result_people": ["V0067", "V0071"],
  "excluded": ["V0090"],
  "user_id": "8ccc9811-..."
}
```

| 칸 | 설명 |
|---|---|
| `session_id` | 그 결과를 받은 `ready`의 세션. 맥락(사업, 고객사)을 이어 씀 |
| `result_people` | 지금 화면 결과 인물 (필터로 숨긴 사람 빼고) |
| `excluded` | 필터로 숨긴 결과 인물. 답에서도 뺌 |

응답

```json
{
  "scope": "result",
  "notes": [],
  "items": [{"person_id": "V0071", "label": "이성진 — React 보유", "in_result": true, "edge_ids": ["V0071-HAS_SKILL-S0120"]}],
  "evidence": {"nodes": [...], "edges": [...]}
}
```

| 칸 | 설명 |
|---|---|
| `scope` | `result`: 결과 인물 안에서 좁힘 ("이 중 ~"), `all`: 그래프 전체에서 찾음. 에이전트가 질문 보고 정함 |
| `notes` | 해석 가정, 근거 그래프를 자른 경우 안내 (2-3과 같은 상한, 같은 자르기 규칙). 없으면 빈 배열 |
| `items` | 답에 든 사람과 까닭 한 줄. `in_result`는 `result_people`에 있던 사람인지, `edge_ids`(선택)는 답 근거 선 ID 목록 |
| `evidence` | 답을 보여 주는 노드, 관계 (강조용). 2-3과 같은 형식 |

- 세션이 없거나 남의 것이면 404 `SESSION_NOT_FOUND`, 실패는 502 `UPSTREAM_FAILED`

## 6. 인물 이력 `GET /graph/people/{person_id}/projects` **[추가]**

인물 상세 모달의 프로젝트 이력.

- 쿼리: `user_id`, `session_id`(선택. 이 사람이 나온 검색 결과 세션), `program_code`(선택. 주면 그 사업 프로젝트를 따로 묶어 줌)
- `session_id`를 주면 세션 주인이 `user_id`인지 확인. 아니거나 없는 세션이면 404 `SESSION_NOT_FOUND`
- 응답

```json
{
  "person_id": "V0067",
  "clients": [{"code": "C0002", "name": "SK하이닉스"}],
  "skills": ["프로젝트 계획 수립", "프로젝트 관리 및 통제"],
  "reason": "KEPLA 1·2·3차 PM",
  "program_projects": [ {프로젝트} ],
  "history": [ {프로젝트} ],
  "busy": "2027-03까지 투입 예정",
  "current_projects": ["KEPLA 3차"],
  "next_start": null
}
```

프로젝트 한 줄

```json
{"code": "P0768", "name": "KEPLA 1차", "phase": "1차", "period": {"from": "2022-01", "to": "2022-12"},
 "role": "PM", "skills": ["Java", "Oracle"], "source_name": "22년 KEPLA 1차 구축 PJT"}
```

| 칸 | 설명 |
|---|---|
| `clients` | 참여한 고객사 (최근 순, 중복 없음) |
| `skills` | 숙련 순 |
| `reason` | (화면 미사용, jeve-client#98에서 제거) 그 세션 검색에서 이 사람이 결과에 든 까닭 한 줄. `session_id`가 없거나 그 결과에 이 사람이 없으면 null |
| `program_projects` | `program_code` 사업의 프로젝트 (최근 순). 없으면 빈 배열 |
| `history` | 전체 프로젝트 이력 (최근 순). 입사 전 이력 포함 |
| `busy` | 결과 카드의 `busy`(2절)와 같음. 지금 하는 일이 없으면 null. 에이전트가 이력을 아직 못 읽었으면 칸이 빠짐 (jeve-graphdb#232) |
| `current_projects` | 지금 하는 사내 프로젝트 이름 (최근 순). 없으면 빈 배열, 이력을 아직 못 읽었으면 칸이 빠짐 |
| `next_start` | 다음 사내 일이 시작하는 달 (`2027-01`). 잡힌 일이 없으면 null, 이력을 아직 못 읽었으면 칸이 빠짐 |
| `phase` | 사업 안 단계. 없으면 null |
| `period` | 기간을 모르는 이력은 null (예: "0년 6개월"만 적힌 이력) |
| `source_name` | 정규화 전 원천 이력의 프로젝트명 그대로 |

- 사번, 팀, 직무, 등급, 입사일, 입사 구분, 자격증은 에이전트가 안 줌. 나중에 Spring이 RDB에서 붙일 예정이고 지금 화면 응답에는 없음 (7절)
- 없는 사람이면 404 `NOT_FOUND`

## 8. 저장된 결과 다시 만들기 `POST /search/replay` **[요청]**

사이드바에서 지난 기록을 눌렀을 때. Spring이 기록 주인·숨김을 확인한 뒤 저장해 둔 쿼리를 넘김.

- 요청 `{"questions": ["SOFA 사업 PM", "이 중 AWS"], "cypher": "...", "cypher_params": {...}, "user_id": "..."}`
  - `cypher`, `cypher_params`: 선택한 단계에 저장된 2절 `ready`의 쿼리와 파라미터를 넘김. `cypher_params`에는 에이전트가 넣어 둔 `result`(분해 결과)·`session`(이어 묻기 맥락)·`notes`(처음 안내)가 같이 들어 있음
  - 저장된 조건 블록 쿼리가 10,000자를 넘으면 `cypher: ""`을 전송함. 에이전트는 `cypher_params.result`로 쿼리를 재생성함. 원문이 필요한 Text2Cypher 쿼리가 한도를 넘으면 해당 단계는 409.
  - `questions`: 갈래를 따라 선택한 단계까지 이어 물은 질문 중 최근 100개까지. 에이전트는 `cypher_params.session`에서 맥락을 복원하며 질문 목록은 참고용 (jeve-graphdb#116).
- 응답: 2의 `ready`와 같은 모양에 새 `session_id`. Spring이 이 세션을 선택한 기록 단계에 연결함. 여기서 이어 물으면 그 단계 다음으로 저장하고, 마지막 단계가 아니면 갈라진 것으로 저장함 (#184)
- Spring이 화면에 줄 때는 `questions`(문자열 배열)를 붙임 (#145). 처음 질문부터 갈래를 따라 선택한 단계까지 이어 물은 순서, 마지막이 지금 결과의 질문. 화면은 결과 제목을 마지막 질문으로 씀. `GET /api/v1/search/histories/{historyId}/result?step=2`는 1부터 세는 단계 번호를 받고, 생략하면 마지막 단계를 엶. `steps`는 전체 단계의 `step`, `parentStep`(이어 물은 앞 단계, 처음 질문은 null), `question`, `resultCount`, `askedAt`, `replayable` 목록이고 `selectedStep`과 `canFollowUp`(늘 true)도 내려감. 쿼리가 없거나 에이전트가 재현할 수 없는 단계는 409 `SEARCH4091`이며 오류의 `result`에 `steps`와 `selectedStep`을 담아 다른 단계를 찾을 수 있음. `replayable`은 재현 요청 가능 여부다. 현재 화면에서 409가 난 단계는 다른 단계를 열어도 비활성 상태로 유지한다. 번호가 범위를 벗어나면 400. 질문 보내기와 버튼으로 다시 검색 응답에도 기록에 저장됐으면 `steps`, `selectedStep`, `canFollowUp`이 있고 `questions`만 없음
- 결과는 지금 그래프 기준 (처음 봤을 때와 다를 수 있음). 기간은 그래프 기준일로 다시 계산
- 실행 방식 (jeve-graphdb#116)
  - 조건 블록 질문: 저장된 `cypher` 문자열을 실행하지 않고 `cypher_params.result`로 쿼리를 다시 만들어 실행. 전체 건수는 처음 검색처럼 셈
  - Text2Cypher 질문: 저장된 `cypher`를 쓰기·프로시저·확장 함수·`LOAD CSV`·관리 명령 검사 뒤, 읽기 모드 트랜잭션(3초, 500행)으로 실행
  - Neo4j가 Community 에디션이라 역할(`reader`) 기반 읽기 전용 계정은 없음. 대신 읽기 모드 트랜잭션의 쓰기는 Neo4j가 `Neo.ClientError.Statement.AccessMode`로 거부함 (`neo4j:5.26-community`에서 확인)
- 오류는 1의 오류 키 그대로. 저장 기록이 손상됐거나, 저장 쿼리가 검사에 걸리거나, 결과 모양이 맞지 않으면 `NOT_REPLAYABLE`(409 → SEARCH4091). 일시적인 Neo4j 실패, 55초 초과는 `UPSTREAM_FAILED`
- 기간 다시 조회 **[추가]** (jeve-graphdb#186, #170)
  - 요청에 `"period": {"from": "2019-01-01", "to": "2020-12-31"}`(YYYY-MM-DD, from <= to)을 넣으면 그 기간 결과만 다시 만듦. 없으면 칸을 안 보냄
  - `period`가 없으면 응답은 처음 검색처럼 `periods`까지. 있으면 `rows`, `total`, `people`, `evidence`가 그 기간 것이고 `periods`는 `null`
  - 조건 블록 질문은 블록에 기간을 넣어 다시 만들고, Text2Cypher 질문은 저장된 Cypher에 `$period_from`, `$period_to` 값만 넣음. LLM은 안 부름
  - 기간 필터 대상이 아니거나 이 작업 전에 저장된 Text2Cypher 기록(`$period_from` 없음)이면 `PERIOD_UNAVAILABLE`(409 → SEARCH4092)
  - Spring API는 `GET /api/v1/search/histories/{historyId}/result?from=2019-01-01&to=2020-12-31` (`step`과 같이 써도 됨). 둘 다 주거나 둘 다 빼야 하고 아니면 400. 질문 기록에 단계는 안 쌓이고 새 `session_id`는 다시 열기와 같게 그 단계에 연결

## 9. 버튼으로 다시 검색 `POST /search/refine` **[추가]** (jeve-graphdb#212, #222, #180, #182)

- 요청 `{"session_id": "s-1", "remove": "0.tech", "user_id": "..."}`. `remove`, `add`, `order` 중 하나만 보냄
  - `remove`: 빼거나 넓힐 조건. 2절 `conditions`의 `key`
  - `add`: 더할 조건. 2절 `suggestions`의 `key`
  - `order`: 바꿀 정렬 기준. 2절 `orders`의 `key`. 사람은 그대로고 순서만 바뀜
- 응답: 2절 `ready`와 같은 모양에 새 `session_id`와 `question`("Kafka 조건 빼기", "Java 써 본 사람만 보기", "이름순으로 보기"). 이어 묻는 질문은 바꾼 뒤의 조건에서 이어짐
- LLM, Jev를 안 부름. 앞 검색에서 정한 값을 그대로 씀
- 쓸 수 없는 `key`면 400 `INVALID_CONDITION`. 에이전트가 막 떠서 이력을 읽는 중이면 `add`, `order`는 502 `UPSTREAM_FAILED` (다시 시도하면 됨)
- Spring API는 `POST /api/v1/search/refine` `{"sessionId": "s-1", "remove": "0.tech"}` (`add`, `order`도 같은 이름). 질문 기록에는 이어 물은 것과 같은 규칙으로 붙고 질문은 `question`으로 남김. 다시 열기도 되고, 없거나 남의 세션이면 404 `SEARCH4041`

## 10. 예시 질문 `GET /search/examples` **[추가]** (jeve-graphdb#222, #182)

- 응답 `{"questions": ["PM 해 본 사람", "SKT 프로젝트에서 Java 써 본 사람"]}`. 그래프에 있는 이름으로 만들고 5명 이상 나오는 것만. 0~3개, 날마다 바뀜
- 누르면 2절 질문 보내기로 보냄. LLM 없이 규칙으로 나뉘는 문장이라 빠름
- Spring API는 `GET /api/v1/search/examples`

## 11. 비슷한 인재 `POST /graph/people/{person_id}/similar` **[추가]** (jeve-graphdb#224, #182)

- 요청 `{"result_people": ["V0002"], "user_id": "..."}`. `result_people`은 지금 화면의 결과 인물 (500명까지, 선택)
- 응답

```json
{"people": [{"person_id": "V0002", "name": "이서연", "in_result": true, "busy": "2027-03까지 투입 예정",
             "overlap": [{"kind": "role", "names": ["PM"]}, {"kind": "tech", "names": ["Java", "Spring"]}]}]}
```

- 5명까지. 지금 결과에 있는 사람(`in_result`)이 먼저. `overlap`은 겹치는 것으로 `kind`는 `role`, `tech`, `client`, `domain`이고 종류마다 이름 세 개까지
- 비교할 이력이 없으면 빈 배열. 에이전트가 막 떠서 이력을 읽는 중이면 502 `UPSTREAM_FAILED` (다시 시도하면 됨). 없는 사람이면 404 `NOT_FOUND`
- Spring API는 `POST /api/v1/people/{personId}/similar` `{"resultPeople": ["V0002"]}`

## 12. 여러 인물 비교 `POST /graph/people/compare` **[추가]** (jeve-graphdb#226, #187)

- 요청 `{"people": ["V0067", "V0002"], "user_id": "..."}`. 서로 다른 2~5명
- 응답

```json
{"people": [{"person_id": "V0067", "name": "김민수", "busy": null, "projects": 12},
            {"person_id": "V0002", "name": "이서연", "busy": "2027-03까지 투입 예정", "projects": 3}],
 "together": [{"people": ["V0067", "V0002"], "months": 6, "total": 1, "projects": ["차세대 구축"]}],
 "kinds": [{"kind": "tech", "total": 23, "rows": [
   {"name": "Java", "cells": [{"months": 24, "ongoing": false, "last": "2026-03", "level": "상"}, null]}]}]}
```

- `kinds`는 `role`, `tech`, `client`, `domain` 순서로 늘 네 개. 종류마다 8줄까지이고 `total`은 자르기 전 줄 수. 여럿이 한 것부터
- `cells`는 `people`과 같은 순서. 안 해 본 것은 null. `months`는 겹친 기간을 한 번만 센 개월 수이고 이력 없이 보유로만 등록한 기술이면 null. `last`는 마지막 달이고 지금 하는 중(`ongoing`)이거나 날짜를 모르면 null. `level`은 기술 숙련도(상, 중, 하)이고 다른 종류나 모르는 기술이면 null
- `together`는 같은 프로젝트에 참여한 적이 있는 두 사람만. `months`는 그 프로젝트에서 기간이 겹친 개월 수이고, 다른 때 참여했으면 0, 날짜를 몰라 알 수 없으면 null. `projects`는 이름 세 개까지, `total`은 전체 개수
- 없는 사람이 있으면 404 `NOT_FOUND`, 이력을 읽는 중이면 502 `UPSTREAM_FAILED`
- Spring API는 `POST /api/v1/people/compare` `{"people": ["V0067", "V0002"]}`

## 7. Spring이 화면에 내려줄 때

- 키를 camelCase로 (`person_id` → `personId`, `in_result` → `inResult`, `not_found` → `notFound`, `edge_ids` → `edgeIds`). `attrs`를 포함해 안쪽 객체, 배열 안 객체 키까지 바꿈 (#53). 값은 안 바꿈
- `evidence.paths`처럼 데이터가 키인 객체(인물 ID 키)는 안쪽 키를 바꾸지 않음
- 예외로 `columns` 값은 `rows` 키와 같은 규칙으로 바꿈 (`["person_id", "count"]` → `["personId", "count"]`). 화면이 `columns` 이름으로 `rows` 칸을 찾아서 (#98)
- 바꾼 이름이 겹치는 표(`project_count_2025`, `project_count2025` → 둘 다 `projectCount2025`)는 그 응답만 `columns`, `rows` 맨 위 키를 원래 이름으로 둠. 바꾸면 두 칸이 한 키로 합쳐져 값 하나가 사라져서. 화면은 늘 `columns` 이름으로 `rows`를 찾으면 됨 (#98)
- `total`이 `null`이면 응답에서 칸이 빠짐. 화면은 `table`, `value`에서 `total`이 없으면 "500건 이상"으로 봄 (위 2절 `total`)
- 인물 요약, 상세에 RDB 인사 정보를 붙임: RDB(`identity.person`)에 사번, 팀, 등급 칸이 아직 없어서 안 함
- Spring API 경로 (#53에서 만듦, 에이전트 응답을 키만 바꿔서 넘김): `POST /api/v1/search/questions`, `POST /api/v1/search/refine`(9절), `GET /api/v1/graph/nodes/{id}/neighbors`, `POST /api/v1/graph/query`, `GET /api/v1/people/{personId}?sessionId=&programCode=`, `GET /api/v1/search/histories/{historyId}/result`(8절, #81). people의 두 쿼리는 선택이고 Spring이 내부 API의 `session_id`, `program_code`로 그대로 넘김
- Spring의 인물 상세는 RDS 프로필 응답을 합친다. `careerYears`는 원천에서 확인된 경력기산일부터 설정 기준일까지 만 연수이고, 확인된 날짜가 없으면 `null`이다. `profileAvailable`이 `false`면 RDS 프로필이 미적재됐거나 조회할 수 없다는 의미다. 이때도 기존 그래프 프로젝트 이력은 반환한다. `summarySource`는 3줄 요약을 만든 방법으로 `ai`나 `rule`(OpenAI 키 없이 이력을 세서 만든 것, jeve-jev#107)이고 요약이 없으면 `null`이다.
