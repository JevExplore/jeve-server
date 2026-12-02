-- local 프로필에서만 들어가는 테스트 계정. 비밀번호는 둘 다 jeve1234!
-- repeatable이라 이 파일을 고치면 다시 실행됨. 이미 있는 계정도 이 내용으로 덮어씀
INSERT INTO auth.app_user (login_id, password_hash, display_name, user_role)
VALUES ('user',  '$2a$10$.D/5e5VLdow.30kj4sDp/.SVH2NspVbr0c7AGX3efNx8eBkLf9wJ.', '테스트 사용자', 'USER'),
       ('admin', '$2a$10$.D/5e5VLdow.30kj4sDp/.SVH2NspVbr0c7AGX3efNx8eBkLf9wJ.', '테스트 관리자', 'ADMIN')
ON CONFLICT (login_id) DO UPDATE
    SET password_hash = EXCLUDED.password_hash,
        display_name  = EXCLUDED.display_name,
        user_role     = EXCLUDED.user_role,
        is_active     = true,
        updated_at    = now();

-- user 계정 질문 기록 (사이드바 기록 · 홈 최근 검색 확인용). 같은 history_id는 이 내용으로 덮어씀
-- 파일을 따로 두면 이 브랜치로 한 번 띄운 DB에서 main 서버가 Flyway 검사에 막혀서 계정 시드에 같이 둠
-- cypher는 에이전트가 쿼리를 안 준 기록과 같게 '' (결과 다시 열기는 409 SEARCH4091)
-- 기록을 지우거나 고친 뒤 처음 상태로 돌리려면 이 파일 내용을 바꾸거나 work.flyway_schema_history에서 이 행을 지우고 다시 띄움
INSERT INTO search.query_history (history_id, user_id, question_text, title, cypher,
                                  is_pinned, result_count, is_hidden, created_at, updated_at)
SELECT seed.history_id, u.user_id, seed.question_text, seed.title, '',
       seed.is_pinned, seed.result_count, false, seed.asked_at, seed.asked_at
FROM auth.app_user u
CROSS JOIN (VALUES
    ('0b1e6a52-6c1f-4f0e-9a51-1d0c3a5e0001'::uuid, 'SOFA 사업을 함께 한 사람 중 AWS를 써 본 사람',
     'SOFA 사업 함께 한 사람 중 AWS 경험자', false, 3, '2026-11-14T10:20:00+09:00'::timestamptz),
    ('0b1e6a52-6c1f-4f0e-9a51-1d0c3a5e0002'::uuid, 'KEPLA 수요 공급 계획 1·2·3차를 모두 수행한 사람',
     'KEPLA 1·2·3차를 모두 수행한 사람', true, 8, '2026-11-13T15:05:00+09:00'::timestamptz),
    ('0b1e6a52-6c1f-4f0e-9a51-1d0c3a5e0003'::uuid, 'ZELVA 카드 승인 플랫폼에서 DBA를 맡은 사람',
     'ZELVA에서 DBA를 맡은 사람', false, 1, '2026-11-12T09:40:00+09:00'::timestamptz),
    ('0b1e6a52-6c1f-4f0e-9a51-1d0c3a5e0004'::uuid, 'TIDRA 2023 계약 참여자',
     NULL, false, 5, '2026-11-10T17:30:00+09:00'::timestamptz),
    ('0b1e6a52-6c1f-4f0e-9a51-1d0c3a5e0005'::uuid, '국민연금 급여 심사 1·2단계를 수행한 사람',
     '국민연금 급여 심사 1·2단계 수행자', false, 6, '2026-11-08T11:15:00+09:00'::timestamptz)
) AS seed (history_id, question_text, title, is_pinned, result_count, asked_at)
WHERE u.login_id = 'user'
ON CONFLICT (history_id) DO UPDATE
    SET question_text = EXCLUDED.question_text,
        title         = EXCLUDED.title,
        cypher        = EXCLUDED.cypher,
        cypher_params = '{}'::jsonb,
        followups     = '[]'::jsonb,
        last_step     = 1,
        is_pinned     = EXCLUDED.is_pinned,
        result_count  = EXCLUDED.result_count,
        is_hidden     = false,
        created_at    = EXCLUDED.created_at,
        updated_at    = EXCLUDED.updated_at;
