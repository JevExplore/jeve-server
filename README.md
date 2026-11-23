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

- `JAVA_HOME is set to an invalid directory` 에러가 나면 JDK 21 경로로 다시 지정

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)   # macOS
```

## 로그인 (로컬)
- `.env`를 예전에 만들었다면 `.env.example`의 `JWT_SECRET`, `JWT_ACCESS_TOKEN_VALIDITY`를 `.env`에 추가해야 실행됨. 없으면 서버가 안 뜸
- local 프로필에서는 테스트 계정이 자동으로 들어감 (`user` / `admin`, 비밀번호 둘 다 `jeve1234!`)
- `POST /api/auth/login`, 토큰 없이 호출 가능. 응답 `{accessToken, expiresIn, role, displayName}`, 실패하면 401
- 나머지 API는 `Authorization: Bearer <accessToken>` 헤더 필요. `/api/admin/**`은 ADMIN 계정만
- access token만 있고 refresh token은 아직 없음 (#7). 만료(기본 1시간)되면 다시 로그인

```bash
curl -X POST localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"loginId":"admin","password":"jeve1234!"}'
```
