# jeve-server

엔티티 정규화 Agent와 관계형 인재 지식 그래프 백엔드

## Stack
Java 21, Spring Boot 4.1, PostgreSQL 18, Neo4j 5, Flyway

## 로컬 실행
cp .env.example .env
docker compose up -d
./gradlew bootRun

헬스체크: http://localhost:8080/actuator/health