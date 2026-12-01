# 검색 에이전트 내부 API 명세

Spring(jeve-server)이 부르는 검색 에이전트(graphdb 쪽 FastAPI) API. 화면(jeve-client)은 에이전트를 직접 부르지 않고 7절의 Spring API만 부름.

- 기존 질문, 되묻기 API(#23)는 그대로 두고 칸만 늘림. **[추가]** 표시가 이번에 새로 요청하는 것
- 값이 정해지지 않은 건 **[확인 필요]**로 표시. 에이전트 쪽에서 다르게 하려면 이 문서를 고쳐서 PR로 알려 주세요
- 기준 화면: Figma User1 / Main (관계 그래프, 결과 인물, 인물 상세 모달 96:31). client 타입은 `jeve-client/src/features/graph/types.ts`

## 1. 공통

| 항목 | 값 |
|---|---|
| 주소 | 클러스터 내부 `http://jeve-agent:8000` (Spring `SEARCH_AGENT_BASE_URL`) |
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
| `INVALID_ANSWER` | 400 | SEARCH4002 | 되묻기 답 번호가 보기 범위 밖 |
| `SESSION_NOT_FOUND` | 404 | SEARCH4041 | 없거나 끝났거나 남의 세션 |
| `NOT_FOUND` **[추가]** | 404 | SEARCH4042 | 그래프에 없는 노드, 사람 |
| `UPSTREAM_FAILED` | 502 | SEARCH5021 | LLM, Neo4j 호출 실패, 55초 초과 |
| `CONFIG_MISSING` | 500 | COMMON500 | 에이전트 설정 누락 |

### 식별자

| 노드 | `id` | `code` |
|---|---|---|
| 사람 | `person_id` 그대로 (예: `V0067`) | null. 사번은 나중에 Spring이 RDB에서 채울 예정 (지금 화면 응답도 null, 7절) |
| 프로젝트 | 프로젝트 코드 (예: `P0505`) | 같음 |
| 사업 | 사업 코드 (예: `B0012`) | 같음 |
| 고객사 | 고객사 코드 (예: `C0002`) | 같음 |
| 기술 | 기술 코드 (예: `S0112`) | 같음 |

- `id`는 그래프 전체에서 겹치면 안 됨. 코드 체계가 접두어로 나뉘어 있어서 코드를 그대로 씀 **[확인 필요]**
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
  "rows": [{"person_id": "V0067", "name": "김민수"}],
  "context": {
    "business": {"code": "B0012", "name": "KEPLA"},
    "client": {"code": "C0002", "name": "SK하이닉스"},
    "criteria": "business",
    "period": {"from": "2022-01", "to": "2026-06"}
  },
  "people": [ ... ],
  "evidence": {"nodes": [ ... ], "edges": [ ... ]},
  "follow_ups": ["이 중 React를 써 본 사람", "이 중 PL을 맡은 사람"]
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
| `follow_ups` | **[추가]** | 이어서 물어볼 만한 질문 0~3개. 없으면 빈 배열 |

`context`

| 칸 | 타입 | 설명 |
|---|---|---|
| `business` | `{code, name}` \| null | 질문에 나온 사업 |
| `client` | `{code, name}` \| null | 질문에 나온 고객사 |
| `criteria` | `"collab"` \| `"contract"` \| `"business"` \| null | 같이 한 기준: 실제 같은 프로젝트 / 같은 계약 / 같은 사업 **[확인 필요]** |
| `period` | `{from, to}` \| null | `YYYY-MM`. 질문에 기간이 없으면 null |

#### 2-1. `shape`별 `rows`

`shape`는 `condition_block_format.md` 5절 `answer_shape` 그대로. 행은 평면 객체로 줌. Spring은 안쪽 객체, 배열 안 객체 키까지 camelCase로 바꿈 (#53).

| `shape.type` | `shape` 추가 칸 | `rows` 한 줄 | 정렬 |
|---|---|---|---|
| `find` | 없음 | `{person_id, name}` | 관련도 순 **[확인 필요]** |
| `count` | 없음 | `{value}` 한 줄. `value`는 사람 수 | - |
| `group_count` | `by` | `{key, label, value}` (`key`는 코드, `label`은 이름, `value`는 사람 수) | `value` 큰 순 |
| `top_n` | `n`, `by` | `{person_id, name, value}` (`value`는 `by` 기준 값. `days`면 일수) | `value` 큰 순, 같으면 최근 순 |
| `aggregate` | `func`, `field` | `{value, people}` 한 줄 (`value`는 결과, 사람이 없으면 null. `people`은 계산에 든 사람 수) | - |
| `table` **[추가]** | `kind` (`person`, `project`, `client` 등) | `columns` 순서의 칸. 앞 두 칸은 늘 `{kind}_id`, `{kind}_name`, 셋째부터 질문마다 다름. 날짜는 `"YYYY-MM-DD"` 글자 | Cypher가 정한 순서 |
| `value` **[추가]** | 없음 | `columns` 한 칸의 한 줄 (예: `{count}`) | - |

- `find` 결과가 많으면 `rows`는 앞 100명까지, `total`은 전체 수 **[확인 필요]**
- `group_count`의 `key`가 역할처럼 코드가 없는 값이면 `key`와 `label`을 같은 값으로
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
  "colleague_count": 75
}
```

| 칸 | 설명 |
|---|---|
| `years` | 경력 연수 (입사 전 포함). 연차 구분(주니어, 미들, 시니어)은 화면이 이 값으로 계산 **[확인 필요: 기준 연수]** |
| `roles` | `context.business`가 있으면 그 사업에서 맡은 역할, 없으면 결과 근거 프로젝트에서 맡은 역할. 역할 master 이름 |
| `phases` | 그 사업에서 참여한 단계. 사업이 없거나 단계가 없으면 빈 배열 |
| `skills` | 숙련 순 상위 5개. 기술 master 이름 |
| `project_count` | 전체 참여 프로젝트 수 |
| `colleague_count` | 같은 프로젝트에 참여한 서로 다른 사람 수 |

- 등급(Master 등), 전문가 여부, 팀 같은 인사 정보는 에이전트가 안 줌. 나중에 Spring이 RDB에서 붙일 예정이고 지금 화면 응답에는 없음 (7절)

#### 2-3. `evidence` 근거 서브그래프

결과 인물마다 조건에 맞은 경로. 처음 그리는 그래프와 강조에 씀.

```json
{
  "nodes": [
    {"id": "V0067", "kind": "person", "name": "김민수", "code": null, "caption": null},
    {"id": "P0768", "kind": "project", "name": "KEPLA 1차", "code": "P0768", "caption": "2022-01 ~ 2022-12"},
    {"id": "B0012", "kind": "business", "name": "KEPLA", "code": "B0012", "caption": null},
    {"id": "C0002", "kind": "client", "name": "SK하이닉스", "code": "C0002", "caption": null},
    {"id": "S0112", "kind": "skill", "name": "WebLogic", "code": "S0112", "caption": null}
  ],
  "edges": [
    {"id": "V0067-PARTICIPATED-P0768", "type": "PARTICIPATED", "source": "V0067", "target": "P0768", "role": "PM"},
    {"id": "P0768-PHASE_OF-B0012", "type": "PHASE_OF", "source": "P0768", "target": "B0012", "role": null},
    {"id": "B0012-ORDERED_BY-C0002", "type": "ORDERED_BY", "source": "B0012", "target": "C0002", "role": null},
    {"id": "V0067-HAS_SKILL-S0112", "type": "HAS_SKILL", "source": "V0067", "target": "S0112", "role": null}
  ]
}
```

| 칸 | 설명 |
|---|---|
| 노드 `kind` | `person`, `project`, `business`, `client`, `skill` |
| 노드 `caption` | 카드 둘째 줄. 프로젝트는 기간 `YYYY-MM ~ YYYY-MM`, 나머지는 null 가능 |
| 노드 `contract_id` | 프로젝트만. 같은 계약으로 묶이는 프로젝트끼리 같은 값, 모르면 null. `criteria: "contract"`로 찾았을 때 어느 계약이 맞았는지 화면에서 구분하는 데 씀 **[확인 필요: 계약 식별자를 그래프에 두는지]** |
| 관계 `type` | `PARTICIPATED`(사람→프로젝트), `PHASE_OF`(프로젝트→사업), `ORDERED_BY`(사업→고객사), `HAS_SKILL`(사람→기술) |
| 관계 `role` | `PARTICIPATED`만. 그 프로젝트 역할 |
| 관계 `id` | `{source}-{type}-{target}`. 같은 두 노드 사이 같은 관계는 하나로 합침 |

- 질문 조건에 쓰인 노드, 관계만. 사람 하나에 경로가 여러 개면 전부
- 노드 500개를 넘으면 자르고 `notes`에 알림 **[확인 필요]**. 자른 뒤에는 양 끝 노드가 모두 남은 관계만 줌
- 사람이 안 나오는 답(`count`, `group_count`, `aggregate`)은 `people: []`, `evidence: {"nodes": [], "edges": []}`

### `ready`의 쿼리 `cypher`, `cypher_params` **[요청]**

질문 기록에서 결과를 다시 열 때 쓰려고 Spring이 `search.query_history.cypher`, `cypher_params`(ERD 칸)에 저장함 (#81). 화면에는 안 내려감.

- `cypher`: 이 `ready` 결과를 만든 마지막 Cypher 문자열. 값은 문자열에 박지 말고 파라미터로
- `cypher_params`: 그 Cypher의 파라미터 객체. 없으면 `{}`. Spring은 안을 안 보고 그대로 저장했다가 8절로 돌려줌. 되묻기에서 고른 답, 확정한 사업·고객사처럼 다시 열 때 새 세션 맥락을 되살리는 데 필요한 게 있으면 여기에 같이 넣어 줘야 함 (Spring에는 따로 저장할 칸이 없음)
- 안 주면 Spring은 `''`로 저장하고 다시 열기는 409. 이어 물은 `ready`에 안 오거나 이어 물은 게 `ask`로 끝나면 앞 단계 쿼리도 지움 (답 안 한 질문이 다시 열기 맥락에 섞이지 않게)
- 결과 인원과 쿼리는 Spring이 같은 UPDATE 한 번으로 저장함

```json
{"status": "ready", "session_id": "s-1", "...": "...",
 "cypher": "MATCH (p:Person)-[:PARTICIPATED]->(:Project {program: $program}) RETURN p", "cypher_params": {"program": "B0012"}}
```

### `ask`, `end`

기존과 같음. `ask`는 `session_id`, `questions`(`id`, `text`, `multi`, `options[{label, codes}]`), `end`는 `guide`.

## 3. 되묻기 답 `POST /search/answers`

기존과 같음. 요청 `{session_id, answers: {"q1": [2]}, user_id}`, 응답은 2와 같은 모양.

## 4. 노드 이웃 `GET /graph/nodes/{id}/neighbors` **[추가]**

그래프에서 노드를 펼칠 때. 그 노드와 바로 이어진 노드, 관계(1단계).

- 쿼리: `user_id`, `limit`(기본 50, 최대 200)
- 응답: `{"nodes": [...], "edges": [...], "truncated": false}`. 노드, 관계 형식은 2-3과 같음. 펼친 노드 자신도 `nodes`에 넣음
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
  "items": [{"person_id": "V0071", "label": "이성진 — React 보유", "in_result": true}],
  "evidence": {"nodes": [...], "edges": [...]}
}
```

| 칸 | 설명 |
|---|---|
| `scope` | `result`: 결과 인물 안에서 좁힘 ("이 중 ~"), `all`: 그래프 전체에서 찾음. 에이전트가 질문 보고 정함 |
| `notes` | 해석 가정, 근거 그래프를 자른 경우 안내 (2-3과 같은 상한, 같은 자르기 규칙). 없으면 빈 배열 |
| `items` | 답에 든 사람과 까닭 한 줄. `in_result`는 `result_people`에 있던 사람인지 |
| `evidence` | 답을 보여 주는 노드, 관계 (강조용). 2-3과 같은 형식 |

- 세션이 없거나 남의 것이면 404 `SESSION_NOT_FOUND`, 실패는 502 `UPSTREAM_FAILED`

## 6. 인물 이력 `GET /graph/people/{person_id}/projects` **[추가]**

인물 상세 모달의 프로젝트 이력.

- 쿼리: `user_id`, `session_id`(선택. 이 사람이 나온 검색 결과 세션), `business_code`(선택. 주면 그 사업 프로젝트를 따로 묶어 줌)
- `session_id`를 주면 세션 주인이 `user_id`인지 확인. 아니거나 없는 세션이면 404 `SESSION_NOT_FOUND`
- 응답

```json
{
  "person_id": "V0067",
  "clients": [{"code": "C0002", "name": "SK하이닉스"}],
  "skills": ["프로젝트 계획 수립", "프로젝트 관리 및 통제"],
  "reason": "KEPLA 1·2·3차 PM",
  "business_projects": [ {프로젝트} ],
  "history": [ {프로젝트} ]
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
| `reason` | 그 세션 검색에서 이 사람이 결과에 든 까닭 한 줄. 같은 사람도 검색마다 다르니 `session_id`로 정함. `session_id`가 없거나 그 결과에 이 사람이 없으면 null |
| `business_projects` | `business_code` 사업의 프로젝트 (최근 순). 없으면 빈 배열 |
| `history` | 전체 프로젝트 이력 (최근 순). 입사 전 이력 포함 |
| `phase` | 사업 안 단계. 없으면 null |
| `period` | 기간을 모르는 이력은 null (예: "0년 6개월"만 적힌 이력) |
| `source_name` | 정규화 전 원천 이력의 프로젝트명 그대로 |

- 사번, 팀, 직무, 등급, 입사일, 입사 구분, 자격증은 에이전트가 안 줌. 나중에 Spring이 RDB에서 붙일 예정이고 지금 화면 응답에는 없음 (7절)
- 없는 사람이면 404 `NOT_FOUND`

## 8. 저장된 결과 다시 만들기 `POST /search/replay` **[요청]**

사이드바에서 지난 기록을 눌렀을 때. Spring이 기록 주인·숨김을 확인한 뒤 저장해 둔 쿼리를 넘김.

- 요청 `{"questions": ["SOFA 사업 PM", "이 중 AWS"], "cypher": "...", "cypher_params": {...}, "user_id": "..."}`
  - `questions`: 처음 질문부터 이어 물은 순서. 새 세션이 이어 묻기 맥락(사업, 고객사)을 갖게
  - 맥락은 `questions`만으론 부족할 수 있음 (되묻기 답이 없음). 에이전트가 2절에서 `cypher_params`에 넣어 둔 걸로 되살림. 되살릴 수 없으면 오류 키로 알려 주면 Spring이 409로 바꿀 예정 **[확인 필요]**
- 응답: 2의 `ready`와 같은 모양에 새 `session_id`. Spring이 이 세션을 같은 기록에 이어 둬서 여기서 이어 물으면 같은 기록에 붙음
- 결과는 지금 그래프 기준 (처음 봤을 때와 다를 수 있음)
- 저장된 Cypher를 그대로 돌리니 에이전트가 `user_id` 확인은 질문 보내기처럼 하고, 읽기 전용 Neo4j 계정으로 실행해야 함 (Spring DB에 들어간 문자열이 실행되는 거라)
- 오류는 1의 오류 키 그대로. Cypher가 지금 그래프 구조와 안 맞으면 `UPSTREAM_FAILED` 말고 새 키가 필요한지 **[확인 필요]**

## 7. Spring이 화면에 내려줄 때

- 키를 camelCase로 (`person_id` → `personId`, `follow_ups` → `followUps`). 안쪽 객체, 배열 안 객체 키까지 바꿈 (#53). 값은 안 바꿈
- 예외로 `columns` 값은 `rows` 키와 같은 규칙으로 바꿈 (`["person_id", "count"]` → `["personId", "count"]`). 화면이 `columns` 이름으로 `rows` 칸을 찾아서 (#98)
- 바꾼 이름이 겹치는 표(`project_count_2025`, `project_count2025` → 둘 다 `projectCount2025`)는 그 응답만 `columns`, `rows` 맨 위 키를 원래 이름으로 둠. 바꾸면 두 칸이 한 키로 합쳐져 값 하나가 사라져서. 화면은 늘 `columns` 이름으로 `rows`를 찾으면 됨 (#98)
- `total`이 `null`이면 응답에서 칸이 빠짐. 화면은 `table`, `value`에서 `total`이 없으면 "500건 이상"으로 봄 (위 2절 `total`)
- 되묻기 보기의 `codes`는 빼고 `isNone`만 (기존)
- 인물 요약, 상세에 RDB 인사 정보를 붙임, 사람 노드 `code`(사번)를 Spring이 채움: RDB(`identity.person`)에 사번, 팀, 등급 칸이 아직 없어서 안 함
- Spring API 경로 (#53에서 만듦, 에이전트 응답을 키만 바꿔서 넘김): `POST /api/v1/search/questions`, `/answers`(기존), `GET /api/v1/graph/nodes/{id}/neighbors`, `POST /api/v1/graph/query`, `GET /api/v1/people/{personId}?sessionId=&businessCode=`, `GET /api/v1/search/histories/{historyId}/result`(8절, #81). people의 두 쿼리는 선택이고 Spring이 내부 API의 `session_id`, `business_code`로 그대로 넘김
