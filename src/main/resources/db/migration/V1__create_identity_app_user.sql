-- 관리자가 발급하는 로그인 계정 (회원가입 없음)
CREATE TABLE identity.app_user (
    user_id       uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    login_id      varchar(100)  NOT NULL UNIQUE,
    password_hash varchar(100)  NOT NULL,   -- BCrypt
    display_name  varchar(100)  NOT NULL,
    user_role     varchar(20)   NOT NULL CHECK (user_role IN ('USER', 'ADMIN')),
    is_active     boolean       NOT NULL DEFAULT true,
    created_at    timestamptz   NOT NULL DEFAULT now(),
    updated_at    timestamptz   NOT NULL DEFAULT now()
);
