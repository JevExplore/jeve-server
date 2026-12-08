-- 인물 상세 모달용 비정규화 프로필(자격증·전문활동·포상)과 Luna AI 3줄 요약 저장 테이블.
-- Neo4j에는 인사/비정규화 원문을 넣지 않고, RDS final 스키마를 단일 원본(SSOT)으로 두고
-- jeve-server GET /api/v1/people/{personId}가 Neo4j 프로젝트 이력과 합쳐 반환한다.
CREATE TABLE IF NOT EXISTS final.person_profile (
    person_id                varchar(10)  PRIMARY KEY REFERENCES identity.person(person_id),
    career_started_on       date,
    joined_company_on       date,
    has_source_profile      boolean      NOT NULL DEFAULT false,
    certifications           jsonb        NOT NULL DEFAULT '[]'::jsonb,
    expert_activities        text,
    awards                   text,
    summary                  text,
    summary_source_hash      varchar(64),
    summary_model            varchar(60),
    summary_prompt_version   varchar(30),
    summary_generated_at     timestamptz,
    summary_status           varchar(20)  NOT NULL DEFAULT 'pending'
                             CHECK (summary_status IN ('pending', 'processing', 'done', 'failed')),
    summary_attempt_count    int          NOT NULL DEFAULT 0,
    summary_lease_expires_at timestamptz,
    summary_last_error       text,
    updated_at               timestamptz  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_person_profile_summary_pending
    ON final.person_profile (summary_status, summary_lease_expires_at)
    WHERE summary_status IN ('pending', 'processing');

COMMENT ON TABLE final.person_profile IS '인물 상세용 비정규화 프로필(자격증·전문활동·포상) 및 AI 3줄 요약';
COMMENT ON COLUMN final.person_profile.has_source_profile IS '원천 프로필 스냅샷 동기화 여부';
COMMENT ON COLUMN final.person_profile.certifications IS '자격증 목록 JSON 배열 ([{cert_name, issuer, acquired_date}])';
COMMENT ON COLUMN final.person_profile.summary IS '확정 이력과 프로필 보유 여부를 바탕으로 생성한 AI 요약';
COMMENT ON COLUMN final.person_profile.summary_status IS 'pending | processing | done | failed';
