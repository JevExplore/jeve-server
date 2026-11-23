-- local 프로필에서만 들어가는 테스트 계정. 비밀번호는 둘 다 jeve1234!
-- repeatable이라 이 파일을 고치면 다시 실행됨. 이미 있는 계정도 이 내용으로 덮어씀
INSERT INTO identity.app_user (login_id, password_hash, display_name, user_role)
VALUES ('user',  '$2a$10$.D/5e5VLdow.30kj4sDp/.SVH2NspVbr0c7AGX3efNx8eBkLf9wJ.', '테스트 사용자', 'USER'),
       ('admin', '$2a$10$.D/5e5VLdow.30kj4sDp/.SVH2NspVbr0c7AGX3efNx8eBkLf9wJ.', '테스트 관리자', 'ADMIN')
ON CONFLICT (login_id) DO UPDATE
    SET password_hash = EXCLUDED.password_hash,
        display_name  = EXCLUDED.display_name,
        user_role     = EXCLUDED.user_role,
        is_active     = true,
        updated_at    = now();
