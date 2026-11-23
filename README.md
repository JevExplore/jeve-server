# jeve-server

엔티티 정규화 Agent와 관계형 인재 지식 그래프 백엔드

## Stack
Java 21, Spring Boot 4.1, PostgreSQL 18, Neo4j 5, Flyway

## 로컬 실행
```bash
cp -n .env.example .env      # .env가 이미 있으면 덮어쓰지 않음
docker compose up -d --wait  # DB가 준비될 때까지 기다림
./gradlew bootRun
```

- `.env`가 없으면 DB 주소를 못 읽어서 실행이 안 됨
- `./gradlew build`도 테스트가 로컬 DB에 붙으므로 `docker compose up -d --wait` 후에 실행

헬스체크: http://localhost:8080/actuator/health

## 로그인 (로컬)
- `.env`를 예전에 만들었다면 `.env.example`의 `JWT_SECRET`, `JWT_ACCESS_TOKEN_VALIDITY`를 `.env`에 추가해야 실행됨
- local 프로필에서는 테스트 계정이 자동으로 들어감 (`user` / `admin`, 비밀번호 둘 다 `jeve1234!`)

```bash
curl -X POST localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"loginId":"admin","password":"jeve1234!"}'
```
