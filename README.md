# jeve-server

엔티티 정규화 Agent와 관계형 인재 지식 그래프 백엔드

## Stack
Java 21, Spring Boot 4.1, PostgreSQL 18, Neo4j 5, Redis 7, Flyway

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
- `.env`를 예전에 만들었다면 `.env.example`의 `JWT_*`, `REDIS_*`를 `.env`에 추가해야 실행됨. 없으면 서버가 안 뜸
- local 프로필에서는 테스트 계정이 자동으로 들어감 (`user` / `admin`, 비밀번호 둘 다 `jeve1234!`)
- `POST /api/auth/login`, 토큰 없이 호출 가능. 응답 `{accessToken, expiresIn, role, displayName}`, 실패하면 401
- 로그인 응답에 `refresh_token` 쿠키(HttpOnly, 14일)가 같이 내려감. 프론트는 `/api/auth/*` 호출에 `credentials: 'include'` 필요
  - 쿠키가 Secure라 로컬 `http://localhost`에서는 Chrome으로 확인. Safari는 localhost에서 Secure 쿠키를 안 받을 수 있음
- 나머지 API는 `Authorization: Bearer <accessToken>` 헤더 필요. `/api/admin/**`은 ADMIN 계정만
- access token 만료(기본 1시간)되면 `POST /api/auth/refresh`로 재발급. 응답은 로그인과 같고 refresh token 쿠키도 새로 바뀜. 401이면 다시 로그인
  - 쓴 refresh token은 바로 폐기됨. 여러 탭에서 동시에 부르면 하나만 성공하고 나머지는 401이니 프론트에서 refresh 호출은 한 번만 나가게 묶어야 함
  - 폐기된 토큰이 10초 지나서 다시 오면 탈취로 보고 그 계정의 refresh token을 전부 폐기함
- `POST /api/auth/logout`: refresh token 폐기, 쿠키 삭제. 응답 204

```bash
curl -X POST localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"loginId":"admin","password":"jeve1234!"}'
```
