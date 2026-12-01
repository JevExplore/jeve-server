-- V6: 별칭 원래 표기 (#106)
-- rule_version은 정규화한 조회 키(alias_key: 앞뒤 공백 제거, 공백 하나로, 소문자)만 저장해서
-- 'SK Telecom', 'SKT' 같은 원래 표기가 사전 파일·검토 답(jev register_alias의 text)에만 있고 DB에서는 사라졌음.
-- 관리자 별칭 사전 화면이 원래 표기를 보여 주려고 칸을 더함. 매칭(판정)은 그대로 alias_key로만 함
-- NULL 허용, 기본값 없음: 기존 행과 지금 쓰는 쪽(jev 등)을 안 깨고, 비어 있으면 화면은 alias_key를 보여 줌.
-- 기본값 없는 NULL 칸 추가라 테이블을 다시 쓰지 않음 (dev에서도 바로 끝남)

ALTER TABLE dictionary.rule_version ADD COLUMN IF NOT EXISTS alias_text text;

COMMENT ON COLUMN dictionary.rule_version.alias_text IS
    '별칭 원래 표기 (화면 표시용). 매칭은 alias_key로만 함. NULL이면 alias_key를 보여 줌 (#106)';
