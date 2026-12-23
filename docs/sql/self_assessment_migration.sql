-- Adds the self-assessment workflow without changing existing exams or practice history.
CREATE TABLE IF NOT EXISTS et_self_assessment_attempt (
  id INT AUTO_INCREMENT PRIMARY KEY,
  user_id INT NOT NULL,
  stage_id INT NOT NULL,
  field_id INT NOT NULL,
  bank_name VARCHAR(128) NOT NULL,
  paper_xml MEDIUMTEXT NOT NULL,
  answers_json MEDIUMTEXT NOT NULL,
  total_points DECIMAL(16,4) NOT NULL,
  earned_points DECIMAL(16,4),
  passed TINYINT NOT NULL DEFAULT 0,
  revision INT NOT NULL DEFAULT 0,
  created_at BIGINT NOT NULL,
  submitted_at BIGINT,
  INDEX ix_self_attempt_user_stage (user_id, stage_id, id)
);

CREATE TABLE IF NOT EXISTS et_self_assessment_item (
  attempt_id INT NOT NULL,
  question_id INT NOT NULL,
  source VARCHAR(12) NOT NULL,
  outcome VARCHAR(12),
  PRIMARY KEY (attempt_id, question_id)
);

CREATE TABLE IF NOT EXISTS et_self_assessment_application (
  id INT AUTO_INCREMENT PRIMARY KEY,
  user_id INT NOT NULL,
  stage_id INT NOT NULL,
  status VARCHAR(12) NOT NULL,
  paper_id INT,
  requested_at BIGINT NOT NULL,
  reviewed_at BIGINT,
  reviewed_by INT,
  review_note VARCHAR(200),
  UNIQUE (user_id, stage_id),
  INDEX ix_self_application_status (status, id)
);

CREATE TABLE IF NOT EXISTS et_self_assessment_exam_stage (
  paper_id INT PRIMARY KEY,
  stage_id INT NOT NULL
);
