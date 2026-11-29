# 월요일(11/30) 작업 목록

주말에 클러스터 접근이 안 돼서(로컬 AWS 자격 증명 만료) 못 한 것과, 머지·적재 순서. 위에서부터 차례로.
비밀번호, 토큰은 화면이나 셸 기록에 남기지 않는다. kube context는 `p2-3`만 쓴다.

## 0. 준비

- [ ] AWS 자격 증명 갱신 후 `kubectl --context p2-3 -n p2-3 get pods`가 되는지
- [ ] 로컬 `docker compose up -d --wait`

## 1. 머지 전 확인 (#87)

#82(질문 기록)는 dev에 Redis 파드를 하나 더 띄우고 V5 마이그레이션이 돌아서 이것부터.

- [ ] 검색 기록 Redis Secret 만들기 (gha-p2-3이 Secret을 못 만듦. 없으면 배포가 Redis 단계에서 멈춤)
  ```bash
  kubectl -n p2-3 create secret generic jeve-search-history-redis --from-literal=password="$(openssl rand -hex 32)"
  ```
- [ ] 쿼터 여유: Redis 요청 50m CPU / 64Mi, 제한 200m / 128Mi + 서버 롤링 임시 파드 1개
  ```bash
  kubectl -n p2-3 describe resourcequota
  ```
- [ ] 배포 계정 권한: Deployment·Service create/get/patch, Deployment list/watch
  ```bash
  kubectl -n p2-3 apply --dry-run=server -f k8s/search-history-redis.yaml
  ```
- [ ] dev 덤프 복구본에서 V5 확인
  - 클러스터 안 임시 파드(`postgres:18`, `rds-credentials` 주입, resources 필수)에서 Flyway 관리 스키마만 `pg_dump -Fc` (`talent_v2` 빼고)
  - 로컬 PostgreSQL에 복구 → `dev` 프로필로 기동 → 마이그레이션 → Hibernate validate → `/actuator/health` UP
  - 결과를 #87에 남기고 닫기

## 2. 머지 (하나 머지하고 배포 끝난 걸 본 뒤 다음)

main 머지가 곧 배포.

1. [ ] #86 Swagger 문서 (충돌 없음)
2. [ ] #89 고객사 필터 목록
3. [ ] #91 마스터·사전 RDS 원칙 문서
4. [ ] #82 질문 기록 (1번 확인 끝난 뒤). 배포 뒤 `jeve-search-history-redis` 파드 Running, 서버 로그에 Redis 연결 경고 없는지

## 3. 마스터·별칭 사전 RDS 적재

원칙은 README '마스터·별칭 사전 저장 원칙' (#90). RDS가 유일한 원본이고 처음 한 번만 JSON에서 넣음.

- [ ] 로컬에서 먼저: `n_data`의 마스터 JSON, 시작 사전 0.4.0을 `master.*`, `dictionary.rule`·`rule_version`(origin `baseline`), `dictionary.catalog`에 넣는 SQL을 만들고 로컬 DB에서 count 확인
- [ ] dev 적재 전 백업: `pg_dump -n master -n dictionary --data-only`
- [ ] dev 적재: 같은 SQL을 `-v ON_ERROR_STOP=1 -1`로. 테이블 구조 변경(ALTER, CREATE, DROP) 없이 데이터만
- [ ] count를 로컬 결과와 비교
- [ ] `GET /api/v1/admin/masters`에서 종류별 개수, `aliasCount`가 나오는지
- [ ] 별칭 개수 쿼리 `EXPLAIN ANALYZE`. 느리면 `rule_version` 인덱스는 따로 이슈 (#84에서 미룬 것)

## 4. 별칭 사전 API

- [ ] 3번 적재 뒤 시작 사전이 `rule_version`에 들어갔는지 확인하고 `GET /api/v1/admin/dictionary` 만들기 (이슈부터)
  - 규칙별 최신 revision 중 `active`만, 마스터 코드별로 표기 묶음. `version`은 `dictionary.catalog.dictionary_version`
  - client `MOCK_DICTIONARY` 모양 `{type, code, name, category, aliases}`
- [ ] 관리자 홈 요약, 처리 내역은 jev #38 답 오면

## 5. access token 버전 확인 켜기 (#78 → #76)

- [ ] dev 서버 Pod 이미지가 전부 ver 발급 코드 이후인지 확인
- [ ] `k8s/configmap.yaml`의 `ACCESS_VERSION_CHECK_ENABLED: "false"` 지우고 배포 (#78 PR)
- [ ] 관리자 화면에서 테스트 계정 비밀번호 초기화 → 그 전 access token으로 API 부르면 401 AUTH4003인지
- [ ] 확인되면 #76 닫기

## 6. 그 밖에

- [ ] dev Swagger(`/api/swagger-ui.html`) 교육장 IP에서 열리는지, 새 API(질문 기록, 고객사 필터, 내 정보) 보이는지
- [ ] 배포 OIDC 역할 신뢰 정책의 `sub`가 `main` 브랜치로 한정돼 있는지
- [ ] #92 질문 기록 DB 커넥션 대기 시간 (공용 풀 줄일지, 전용 풀 둘지)
- [ ] jeve-agent에 결과 다시 열기 명세 전달 (`docs/search-agent-api.md` 2절 cypher·cypher_params, 8절 `/search/replay`). 이슈 없이 문서 보고 만들기로 함
