-- local 프로필에서만 들어가는 테스트 계정. 비밀번호는 둘 다 jeve1234!
INSERT INTO identity.app_user (login_id, password_hash, display_name, user_role)
VALUES ('user',  '$2a$10$.D/5e5VLdow.30kj4sDp/.SVH2NspVbr0c7AGX3efNx8eBkLf9wJ.', '테스트 사용자', 'USER'),
       ('admin', '$2a$10$.D/5e5VLdow.30kj4sDp/.SVH2NspVbr0c7AGX3efNx8eBkLf9wJ.', '테스트 관리자', 'ADMIN')
ON CONFLICT (login_id) DO NOTHING;
