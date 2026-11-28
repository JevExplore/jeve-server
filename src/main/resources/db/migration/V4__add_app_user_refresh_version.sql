-- V4: 계정별 refresh token 버전 (#47)
-- 관리자가 계정을 막거나 비밀번호를 초기화하면 같은 트랜잭션에서 +1. 토큰은 발급 때의 버전을 Redis에 같이 저장하고
-- 재발급 때 DB 값과 다르면 거절. Redis 폐기가 실패하거나, 그 사이 진행 중이던 로그인이 늦게 토큰을 저장해도 막힘.
-- 기존 행, 기존 토큰(버전 없음)은 0이라 배포해도 로그인이 안 풀림
ALTER TABLE auth.app_user ADD COLUMN IF NOT EXISTS refresh_version bigint NOT NULL DEFAULT 0;
