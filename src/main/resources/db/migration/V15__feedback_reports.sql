CREATE TABLE feedback_reports (
 id UUID PRIMARY KEY,
 user_id UUID NOT NULL,
 content VARCHAR(500) NOT NULL CHECK (length(trim(content)) > 0),
 platform VARCHAR(7) NOT NULL CHECK (platform IN ('ios','android')),
 app_version VARCHAR(32) NOT NULL,
 created_at TIMESTAMPTZ NOT NULL,
 attempts INTEGER NOT NULL DEFAULT 0 CHECK(attempts >= 0),
 next_attempt_at TIMESTAMPTZ NOT NULL,
 sent_at TIMESTAMPTZ
);
CREATE INDEX ix_feedback_user_created ON feedback_reports(user_id,created_at DESC);
CREATE INDEX ix_feedback_pending ON feedback_reports(next_attempt_at,id) WHERE sent_at IS NULL;
