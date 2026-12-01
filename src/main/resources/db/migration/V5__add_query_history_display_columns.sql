-- V5: 질문 기록 화면용 칸 (#81)
-- client 사이드바·최근 검색이 쓰는 이름 변경(title), 고정(is_pinned), 결과 인원(result_count)
-- 칸만 더하고 기존 칸 뜻은 그대로. 기존 행은 title NULL(화면은 question_text를 보여줌), 고정 안 함, 결과 인원 모름
-- cypher NOT NULL은 그대로 두고, 검색 에이전트가 Cypher를 안 돌려주는 동안은 ''로 저장

ALTER TABLE search.query_history ADD COLUMN IF NOT EXISTS title varchar(60);
ALTER TABLE search.query_history ADD COLUMN IF NOT EXISTS is_pinned boolean NOT NULL DEFAULT false;
ALTER TABLE search.query_history ADD COLUMN IF NOT EXISTS result_count int;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conrelid = 'search.query_history'::regclass
                     AND conname = 'query_history_result_count_check') THEN
        ALTER TABLE search.query_history
            ADD CONSTRAINT query_history_result_count_check CHECK (result_count IS NULL OR result_count >= 0);
    END IF;
END $$;

-- 내 기록 목록: 숨기지 않은 것을 최근 순으로 (고정은 화면에서 따로 묶음)
CREATE INDEX IF NOT EXISTS idx_query_history_user_visible_recent
    ON search.query_history (user_id, updated_at DESC)
    WHERE is_hidden = false;
