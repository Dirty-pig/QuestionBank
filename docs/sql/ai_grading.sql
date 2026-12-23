CREATE TABLE IF NOT EXISTS et_ai_paper (
    paper_id INT PRIMARY KEY
);

CREATE TABLE IF NOT EXISTS et_ai_job (
    kind VARCHAR(8) NOT NULL,
    attempt_id INT NOT NULL,
    state VARCHAR(12) NOT NULL,
    updated_at BIGINT NOT NULL,
    tries INT NOT NULL DEFAULT 0,
    PRIMARY KEY(kind,attempt_id),
    INDEX ix_ai_queue(state,updated_at)
);

CREATE TABLE IF NOT EXISTS et_ai_mark (
    kind VARCHAR(8) NOT NULL,
    attempt_id INT NOT NULL,
    question_id INT NOT NULL,
    score DECIMAL(16,4),
    reason VARCHAR(500) NOT NULL,
    PRIMARY KEY(kind,attempt_id,question_id)
);

CREATE TABLE IF NOT EXISTS et_grade_appeal (
    id INT AUTO_INCREMENT PRIMARY KEY,
    kind VARCHAR(8) NOT NULL,
    attempt_id INT NOT NULL,
    question_id INT NOT NULL,
    user_id INT NOT NULL,
    manual_review TINYINT NOT NULL DEFAULT 0,
    original_score DECIMAL(16,4),
    note VARCHAR(500) NOT NULL,
    created_at BIGINT NOT NULL,
    reviewed_at BIGINT,
    reviewer INT,
    new_score DECIMAL(16,4),
    reply VARCHAR(500),
    UNIQUE(kind,attempt_id,question_id,manual_review),
    INDEX ix_grade_inbox(reviewed_at,id)
);
