# 인수인계

2026-12-27 기준. 처음 보는 팀원이나 LLM이 여기부터 읽고 이어서 작업하는 문서. 할 일은 [#201](https://github.com/JevExplore/jeve-server/issues/201)의 하위 이슈에 있고, 배포 명령은 [next-tasks.md](next-tasks.md)에 있음.

PR 번호는 `레포#번호`로 적음 (`client#349` = jeve-client #349).

## 1. 무엇을 하는 서비스인가

자유롭게 적은 프로젝트 이력을 회사 표준 코드로 정규화하고, 그 결과로 만든 그래프에서 문장으로 사람을 찾음. 사용자는 둘임. User1은 사람을 검색하고, User2는 정규화가 확신하지 못한 이력을 검토함.

| 레포 | 맡은 일 | 먼저 읽을 것 |
| --- | --- | --- |
| `jeve-server` | 로그인, 질문 기록, 검색·검토 중계 (Spring) | `CLAUDE.md`, `docs/api-guide.md`, `docs/erd.md` |
| `jeve-client` | 검색 화면, 관리자 화면 (React) | `README.md`, `src/features/` |
| `jeve-graphdb` | Neo4j 적재, 검색 에이전트 (FastAPI) | `README.md`, `docs/ranking.md`, `docs/condition_block_format.md` |
| `jeve-jev` | 프로필 정규화, 검토 API, 3줄 요약 (FastAPI) | `PIPELINE.md`, `DESIGN.md` |
| `jeve-agent` | Hybrid RAG 비교 실험. 서비스 검색에는 안 씀 | `README.md` |

질문 하나가 지나가는 길: client → server `/api/v1/search/questions` → graphdb `agent/server.py` → 질문 분해 → 코드 매칭 → Cypher → 추천순 정렬 → server가 기록 저장 → client가 그래프로 그림.

## 2. 지금 상태

- 다섯 레포 모두 `main`이 최신이고 CI 통과. dev에는 2026-12-11까지만 배포돼 있음
- 자동 배포는 꺼 둠. 배포는 Actions에서 `deploy`를 수동 실행
- 12-23부터는 AWS 접속, OpenAI 키, Jev 키 없이 작업함. 아래 3절은 테스트, 가상 데이터, 가짜 API로만 확인했고 실제 LLM과 배포된 서버로는 못 봄
- 배포 순서는 graphdb → server → client → jev. client가 graphdb보다 먼저 나가면 투입 상태를 모르는 사람이 투입 가능으로 보임

## 3. 12-23부터 더 만든 것

### 검색

| 기능 | PR | 코드 |
| --- | --- | --- |
| 추천순 정렬과 이유 (얼마나 오래, 최근에, 함께 했는지) | graphdb#216, client#326 | graphdb `agent/ranking.py`, `order.py`, `history.py` |
| 정렬 바꾸기, 더할 조건 추천 | graphdb#223, server#183, client#326 | graphdb `agent/facets.py`, client `PeoplePanel.tsx`, `Suggestions.tsx` |
| 못 찾은 이유별 안내, 조건 빼고 다시 검색, 조건이 하나만 안 맞는 사람 | graphdb#213, #214, #223, server#181, client#323 | graphdb `query_normalization/notes.py`, `agent/server.py`, client `SearchEndNotice.tsx`, `RelaxConditions.tsx` |
| 단순한 질문은 LLM 없이 규칙으로 분해 | graphdb#220 | graphdb `query_normalization/simple.py` |
| 같은 질문의 LLM 답 재사용 | graphdb#218 | graphdb `query_normalization/cache.py` |
| 조건 없는 질문이 전 직원을 돌려주던 것, 100명 넘으면 500 나던 것, 기간별 결과에서 사람이 빠지던 것 수정 | graphdb#210, #201, #221 | graphdb `query_normalization/pipeline.py`, `cypher_conversion/build.py`, `agent/` |

### 이어 묻기와 기록

| 기능 | PR | 코드 |
| --- | --- | --- |
| 앞 질문으로 뒤로 가기 | client#321 | client `SearchResultView.tsx`, `SearchResultPage.tsx` |
| 지난 질문에서 갈라서 묻고 갈래로 보기 | server#185, client#329 | server `V12__branch_search_history_steps.sql`, client `utils/history-tree.ts` |
| `/` 키로 이어 묻기 입력창 | client#348 | client `FollowUpInput.tsx` |

### 인물

| 기능 | PR | 코드 |
| --- | --- | --- |
| 그래프를 펼쳐 나온 사람도 상세보기 | client#320 | client `NodeActions.tsx` |
| 비슷한 인재 5명 | graphdb#225, server#183, client#327 | graphdb `agent/similar.py`, client `SimilarPeople.tsx` |
| 2~5명 비교 | graphdb#227, server#188, client#331 | graphdb `agent/compare.py`, client `components/compare/` |
| 투입 상태 (투입 중, 투입 가능, 모름) | graphdb#233, #235, client#339, #352 | graphdb `agent/history.py`, client `WorkBadge.tsx`, `WorkStatus.tsx` |
| 상세에서 옆 사람으로 이동, 비교에 담기 | client#349 | client `DetailActions.tsx` |
| 3줄 요약 구성 변경, 키가 없으면 규칙으로 요약 | jev#108, server#190, client#333 | jev `app/services/profile_summary.py`, `rule_summary.py` |

### 검토 화면

클릭 수와 마우스 이동을 재서 고친 것.

| 기능 | PR | 코드 |
| --- | --- | --- |
| `A` 승인이 한 건 뒤 끊기던 것 수정 | client#346 | client `useReviewQueue.ts`, `ReviewDetailPanel.tsx` |
| 숫자 키로 후보 선택 | client#347 | client `ReviewDetailPanel.tsx`, `NumberKey.tsx` |
| 다른 사람이 먼저 처리한 카드면 다음 카드로 | client#356 | client `useReviewQueue.ts`, `ReviewPage.tsx` |
| 버튼, 카드, 닫기 모양 통일 | client#353, #357 | client `IconButton.tsx`, `Kbd.tsx` |

### 개발 환경

- main에 머지해도 배포가 안 돌게 하고, 다섯 레포에 CI와 버전 고정을 넣음
- 키 없이 도는 검색 모드 `LLM_MODE=recorded` (graphdb#199). 적어 둔 질문만 답함
- 실제 데이터 없이 도는 Neo4j 테스트 (graphdb#197). 가상 데이터는 graphdb `tests/fixtures/synthetic.py`
- 검색부터 비교까지 이어서 쓰는 흐름 테스트 (graphdb#229, `tests/test_flow.py`)

## 4. 정해 둔 것과 이유

바꾸려면 이유부터 확인. 모르고 되돌리면 고친 문제가 다시 생김.

| 정한 것 | 이유 |
| --- | --- |
| 추천은 검색이 찾은 사람의 순서만 바꿈. 사람을 더하거나 빼지 않음 | 조건에 안 맞는 사람이 섞이면 검색 결과를 믿을 수 없음 |
| 추천에 LLM과 추가 DB 조회를 안 씀 | 검색 시간이 이미 길어서. 이력을 메모리에 두고 계산함 |
| "많이 했다"는 정해 둔 개월 수가 아니라 해 본 사람들의 중앙값과 비교 | 데이터가 바뀌어도 숫자를 다시 안 정하려고 |
| 비교표에 점수나 순위를 안 매김 | 누가 나은지는 찾는 목적마다 다름. 근거만 보여 줌 |
| 규칙 분해는 문장 전체가 틀에 맞고 이름이 목록에 그대로 있을 때만 | 애매한 질문을 규칙이 틀리게 나누느니 LLM에 넘김 |
| 결과가 0명인 LLM 답은 저장 안 함 | 잘못 나눈 답을 하루 동안 다시 쓰게 됨 |
| 투입 상태를 모르면 응답에서 `busy` 칸을 뺌. null은 하는 일이 없다는 뜻 | 모르는 사람을 투입 가능으로 보이지 않게 |
| 검토 카드가 열리고 0.5초 안에 누른 승인 키는 무시. 저장 중에 누른 숫자가 있으면 후보를 다시 고를 때까지 승인 키를 안 받음 | 빠르게 누르면 안 본 카드가 첫 후보로 승인됐음 |
| 검토 단축키는 표나 상세 패널에 포커스가 있을 때만 | 사이드바에 있다가 `A`를 눌러 승인되지 않게 |

## 5. 키와 클러스터 없이 작업하는 법

- server: `docker compose up -d --wait` 뒤 `./gradlew bootRun`. 테스트 계정이 들어 있음 (`README.md` 실행)
- graphdb: 로컬 Neo4j와 Redis(`REDIS_URL`)가 필요함. Redis는 server의 `docker compose` 것을 써도 됨. Neo4j는 CI와 같은 버전으로 띄움
  ```bash
  docker run -d --name jeve-neo4j -p 127.0.0.1:7474:7474 -p 127.0.0.1:7687:7687 \
    -e NEO4J_AUTH=neo4j/<로컬 비밀번호> neo4j:5.26-community
  ```
  - 가상 데이터를 넣고 `LLM_MODE=recorded`로 띄우는 명령은 `README.md` 실행에 있음. 적어 둔 질문 128개 중 97개가 검색까지 되고, 그중 10개는 0명으로 나옴
  - `python -m pytest tests`는 Neo4j 없이도 대부분 돎
- client: `pnpm dev`. 로그인과 검색은 server와 에이전트가 있어야 함. 서버 없이 화면만 띄우는 방법은 아직 없음 (client#363)
- jev: `JEVE_API_MODE=demo`로 Jev 없이 띄울 수 있지만 팀 공용 `n_data`, PostgreSQL, 따로 띄우는 `python -m app.workers`가 있어야 함. Jev 대신 판단 불가를 돌려줌
- 포트: 에이전트와 jev README가 둘 다 8000번을 씀. server는 에이전트를 8000, 정규화 API를 8001로 보니 같이 띄울 때 jev는 `--port 8001`로
- server, 에이전트, client를 로컬에서 한꺼번에 이어 띄워 보진 않음. 따로 확인한 것만 있음
- 커밋 전 검사 명령은 각 레포 `CLAUDE.md`에 있고 CI가 같은 것을 돌림

화면을 캡처하거나 테스트를 만들 때는 지어낸 이름만 씀. 실제 프로필과 `n_data`는 커밋하지 않음.

## 6. 다음에 할 일

이슈마다 볼 파일과 끝난 기준이 적혀 있음. 하나 골라서 assignee를 본인으로 하고 시작하면 됨.

| 이슈 | 필요한 것 |
| --- | --- |
| [client#363](https://github.com/JevExplore/jeve-client/issues/363) 서버 없이 화면 띄우는 가짜 API | 없음. 먼저 하면 아래 화면 작업이 편해짐 |
| [client#360](https://github.com/JevExplore/jeve-client/issues/360) 결과 목록에 한 번에 보이는 인원 늘리기 | 시안 확인 |
| [client#361](https://github.com/JevExplore/jeve-client/issues/361) 그래프 노드 아래 펼치기 버튼 | 시안 확인 |
| [client#362](https://github.com/JevExplore/jeve-client/issues/362) 관리자 화면 사용성 점검 | 써 볼 사람, Mac |
| [#200](https://github.com/JevExplore/jeve-server/issues/200) dev 재배포와 배포 뒤 확인 | 클러스터 접속, OpenAI·Jev 키 |
| [graphdb#236](https://github.com/JevExplore/jeve-graphdb/issues/236) 실제 LLM으로 질문 분해와 검색 시간 확인 | OpenAI·Jev 키, 데이터가 든 Neo4j, Redis |
| [graphdb#237](https://github.com/JevExplore/jeve-graphdb/issues/237) 실제 데이터로 추천순 점검 | 실제 데이터 (Neo4j나 CSV) |
| [jev#109](https://github.com/JevExplore/jeve-jev/issues/109) 새 3줄 요약 품질 확인 | OpenAI 키, 확정 이력이 든 RDS. #200 먼저 |

아직 이슈로 안 만든 것. 하려면 먼저 상의.

- 투입 결과 기록: 추천이 맞았는지 보려면 누가 실제로 투입됐는지 남겨야 함. 테이블을 새로 만들어야 함
- Peer review 연결: 정성평가 데이터가 없음
- 비슷한 기술로 바꿔 추천: 기술 분류가 넓어서(Kafka와 JPA가 같은 묶음) 분류부터 손봐야 함
- 인원이 5,000명쯤 되면 넓은 조건의 추천순 계산이 1~2초 걸림 (`jeve-graphdb` `docs/ranking.md`)

## 7. 알고도 그대로 둔 것

- 상세 창에서 '비슷한 인재' 탭을 연 채로 옆 사람으로 넘기면 사람마다 조회함
- 결과 목록에서 이름이 10자쯤 되면 이름이 잘리고 연차가 가려짐
- 투입 상태는 기록된 프로젝트 종료일로 계산함. 실제 철수일과 다를 수 있음
- Text2Cypher로 찾은 답에는 정렬, 추천 조건 버튼이 없음
