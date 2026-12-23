DROP TABLE IF EXISTS et_question_edit_audit;
DROP TABLE IF EXISTS et_department;
DROP TABLE IF EXISTS et_department_guard;
DROP TABLE IF EXISTS et_member_category_audit;
DROP TABLE IF EXISTS et_member_category_grant;
DROP TABLE IF EXISTS et_member_category_access;
DROP TABLE IF EXISTS et_exam_end;
DROP TABLE IF EXISTS et_exam_mark_draft;
DROP TABLE IF EXISTS et_exam_mark;
DROP TABLE IF EXISTS et_exam_summary;
DROP TABLE IF EXISTS et_exam_control;
DROP TABLE IF EXISTS et_grade_appeal;
DROP TABLE IF EXISTS et_ai_mark;
DROP TABLE IF EXISTS et_ai_job;
DROP TABLE IF EXISTS et_ai_paper;
CREATE TABLE IF NOT EXISTS et_ai_paper (
    paper_id INT PRIMARY KEY
);

CREATE TABLE IF NOT EXISTS et_ai_job (
    kind VARCHAR(8) NOT NULL,
    attempt_id INT NOT NULL,
    state VARCHAR(12) NOT NULL,
    updated_at BIGINT NOT NULL,
    tries INT NOT NULL DEFAULT 0,
    PRIMARY KEY(kind,attempt_id)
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
    UNIQUE(kind,attempt_id,question_id,manual_review)
);
DROP TABLE IF EXISTS et_exam_score_policy;
DROP TABLE IF EXISTS et_exam_analysis_score;
DROP TABLE IF EXISTS et_exam_analysis_attempt;
DROP TABLE IF EXISTS et_exam_audit;
DROP TABLE IF EXISTS et_exam_participant;
DROP TABLE IF EXISTS et_exam_audience;
DROP TABLE IF EXISTS et_member_stage;
DROP TABLE IF EXISTS t_c3p0;
DROP TABLE IF EXISTS et_news;
DROP TABLE IF EXISTS et_exam_entry_token;
DROP TABLE IF EXISTS et_exam_entry_count;
DROP TABLE IF EXISTS et_user_exam_history;
DROP TABLE IF EXISTS et_practice_paper;
DROP TABLE IF EXISTS et_self_assessment_item;
DROP TABLE IF EXISTS et_self_assessment_attempt;
DROP TABLE IF EXISTS et_self_assessment_application;
DROP TABLE IF EXISTS et_self_assessment_exam_stage;
DROP TABLE IF EXISTS et_user_question_history_t;
DROP TABLE IF EXISTS et_comment;
DROP TABLE IF EXISTS et_exam_paper;
DROP TABLE IF EXISTS et_reference;
DROP TABLE IF EXISTS et_question_2_answer_stage;
DROP TABLE IF EXISTS et_answer_stage;
DROP TABLE IF EXISTS et_question_2_point;
DROP TABLE IF EXISTS et_question;
DROP TABLE IF EXISTS et_question_type;
DROP TABLE IF EXISTS et_knowledge_point;
DROP TABLE IF EXISTS et_group;
DROP TABLE IF EXISTS et_field;
DROP TABLE IF EXISTS et_r_user_role;
DROP TABLE IF EXISTS et_role;
DROP TABLE IF EXISTS et_user;

CREATE TABLE t_c3p0 (
  id INT PRIMARY KEY
);

CREATE TABLE et_user (
  id INT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(64) NOT NULL,
  password VARCHAR(128) NOT NULL,
  email VARCHAR(128),
  phone VARCHAR(64),
  add_date TIMESTAMP,
  expire_date TIMESTAMP,
  add_by INT,
  enabled VARCHAR(1) NOT NULL,
  truename VARCHAR,
  field_id INT,
  department VARCHAR(128),
  last_login_time TIMESTAMP,
  login_time TIMESTAMP,
  UNIQUE (username)
);

CREATE TABLE et_role (
  id INT PRIMARY KEY,
  authority VARCHAR(64) NOT NULL,
  name VARCHAR(64) NOT NULL,
  code VARCHAR(32)
);

CREATE TABLE et_r_user_role (
  user_id INT NOT NULL,
  role_id INT NOT NULL
);

CREATE TABLE et_field (
  field_id INT AUTO_INCREMENT PRIMARY KEY,
  field_name VARCHAR(128) NOT NULL,
  memo VARCHAR(255),
  state INT
);

CREATE TABLE et_group (
  id INT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(40) NOT NULL,
  group_level_id INT NOT NULL,
  parent INT NOT NULL
);

CREATE TABLE et_knowledge_point (
  point_id INT AUTO_INCREMENT PRIMARY KEY,
  point_name VARCHAR(128) NOT NULL,
  memo VARCHAR(255),
  state INT,
  field_id INT NOT NULL
);

CREATE TABLE et_question_type (
  id INT PRIMARY KEY,
  name VARCHAR(64) NOT NULL,
  subjective INT DEFAULT 0
);

CREATE TABLE et_reference (
  reference_id INT AUTO_INCREMENT PRIMARY KEY,
  reference_name VARCHAR(200) NOT NULL,
  memo VARCHAR(200),
  state INT NOT NULL DEFAULT 1
);

CREATE TABLE et_question (
  id INT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(255),
  content CLOB,
  question_type_id INT NOT NULL,
  create_time TIMESTAMP,
  creator INT,
  answer VARCHAR(2000),
  analysis CLOB,
  reference VARCHAR(255),
  examing_point VARCHAR(255),
  keyword VARCHAR(255),
  points FLOAT,
  duration INT DEFAULT 0,
  group_id INT DEFAULT 0,
  is_visible INT DEFAULT 1,
  last_modify TIMESTAMP,
  expose_times INT DEFAULT 0,
  right_times INT DEFAULT 0,
  wrong_times INT DEFAULT 0,
  difficulty FLOAT DEFAULT 0,
  category_l1 VARCHAR(64),
  category_l2 VARCHAR(64),
  category_l3 VARCHAR(255),
  author_name VARCHAR(255),
  source_group VARCHAR(64),
  score_rule VARCHAR(1000)
);

CREATE TABLE et_question_edit_audit (
  question_id INT NOT NULL,
  version BIGINT NOT NULL,
  actor INT NOT NULL,
  action VARCHAR(24) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (question_id, version)
);

CREATE TABLE et_question_2_point (
  question_id INT NOT NULL,
  point_id INT NOT NULL
);

CREATE TABLE et_answer_stage (
  stage_id INT AUTO_INCREMENT PRIMARY KEY,
  stage_name VARCHAR(128) NOT NULL,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  creator INT,
  memo VARCHAR(255),
  state INT
);

CREATE TABLE et_question_2_answer_stage (
  id INT AUTO_INCREMENT PRIMARY KEY,
  question_id INT NOT NULL,
  stage_id INT NOT NULL,
  creator INT,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE et_exam_paper (
  id INT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(255) NOT NULL,
  content CLOB,
  duration INT,
  pass_point FLOAT,
  total_point DECIMAL(12,1),
  status INT,
  summary VARCHAR(255),
  is_visible INT,
  answer_sheet CLOB,
  group_id INT,
  is_subjective INT,
  creator INT,
  paper_type INT,
  field_id INT
);

CREATE TABLE et_user_exam_history (
  id INT AUTO_INCREMENT PRIMARY KEY,
  user_id INT NOT NULL,
  exam_paper_id INT NOT NULL,
  content CLOB,
  create_time TIMESTAMP,
  answer_sheet CLOB,
  duration INT,
  point_get FLOAT,
  submit_time TIMESTAMP
);

CREATE TABLE et_practice_paper (
  id INT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(255) NOT NULL,
  user_id INT NOT NULL,
  content CLOB,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  duration INT,
  pass_point FLOAT,
  total_point FLOAT,
  status INT,
  summary VARCHAR(255),
  is_visible INT,
  answer_sheet CLOB,
  group_id INT,
  is_subjective INT,
  creator INT
);

CREATE TABLE et_user_question_history_t (
  user_question_hist_id INT AUTO_INCREMENT PRIMARY KEY,
  user_id INT NOT NULL,
  user_question_hist CLOB,
  modify_time TIMESTAMP
);

CREATE TABLE et_comment (
  comment_id INT AUTO_INCREMENT PRIMARY KEY,
  question_id INT NOT NULL,
  index_id INT NOT NULL,
  user_id INT NOT NULL,
  content_msg VARCHAR(255) NOT NULL,
  quoto_id INT DEFAULT 0,
  re_id INT DEFAULT 0,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE et_news (
  id INT AUTO_INCREMENT PRIMARY KEY,
  titile VARCHAR(100) NOT NULL,
  content VARCHAR(2000) NOT NULL,
  user_id INT NOT NULL,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  is_expire INT NOT NULL DEFAULT 0,
  type INT NOT NULL DEFAULT 0,
  group_id INT NOT NULL DEFAULT -1
);

CREATE TABLE IF NOT EXISTS et_exam_audience (
 paper_id INT NOT NULL PRIMARY KEY,
 version INT NOT NULL DEFAULT 1
);
CREATE TABLE IF NOT EXISTS et_exam_participant (
 paper_id INT NOT NULL,
 user_id INT NOT NULL,
 added_by INT NOT NULL,
 added_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 PRIMARY KEY(paper_id,user_id)
);
CREATE TABLE IF NOT EXISTS et_member_stage (
 user_id INT NOT NULL PRIMARY KEY,
 stage_id INT NOT NULL
);

CREATE TABLE IF NOT EXISTS et_exam_control(paper_id INT PRIMARY KEY,opens_at BIGINT,closes_at BIGINT,version INT NOT NULL DEFAULT 1);
CREATE TABLE et_exam_score_policy(paper_id INT PRIMARY KEY,enabled TINYINT NOT NULL DEFAULT 0 CHECK (enabled IN (0,1)),
 initial_total DECIMAL(16,6) NOT NULL,initial_pass INT NOT NULL,
 FOREIGN KEY (paper_id) REFERENCES et_exam_paper(id) ON DELETE CASCADE,
 CHECK (initial_total > 0 AND initial_pass >= 0 AND initial_pass <= initial_total));
CREATE TABLE et_exam_analysis_attempt(history_id INT PRIMARY KEY,grade_version INT NOT NULL,grade_status VARCHAR(20) NOT NULL,
 raw_total DECIMAL(16,6),raw_pass INT NOT NULL,FOREIGN KEY(history_id) REFERENCES et_user_exam_history(id) ON DELETE CASCADE);
CREATE TABLE et_exam_analysis_score(history_id INT NOT NULL,question_id INT NOT NULL,question_key CHAR(64) NOT NULL,
 earned DECIMAL(16,6) NOT NULL,maximum DECIMAL(16,6) NOT NULL,PRIMARY KEY(history_id,question_id),
 FOREIGN KEY(history_id) REFERENCES et_exam_analysis_attempt(history_id) ON DELETE CASCADE,
 CHECK(maximum > 0 AND earned >= 0 AND earned <= maximum));
CREATE TABLE IF NOT EXISTS et_exam_summary(history_id INT PRIMARY KEY,paper_id INT NOT NULL,user_id INT NOT NULL,started_at BIGINT NOT NULL,deadline BIGINT NOT NULL,submitted_at BIGINT,answered INT NOT NULL DEFAULT 0,objective_score DOUBLE NOT NULL DEFAULT 0,pending_count INT NOT NULL DEFAULT 0,grade_status VARCHAR(20) NOT NULL,version INT NOT NULL DEFAULT 0,submit_kind VARCHAR(20),INDEX ix_exam_due(submitted_at,deadline),INDEX ix_exam_member(paper_id,user_id,history_id));
CREATE TABLE IF NOT EXISTS et_exam_mark(history_id INT NOT NULL,question_id INT NOT NULL,score DOUBLE NOT NULL,PRIMARY KEY(history_id,question_id));
CREATE TABLE IF NOT EXISTS et_exam_mark_draft(history_id INT NOT NULL,question_id INT NOT NULL,score DOUBLE NULL,actor INT NOT NULL,saved_at BIGINT NOT NULL,PRIMARY KEY(history_id,question_id));
CREATE TABLE IF NOT EXISTS et_exam_audit(id BIGINT AUTO_INCREMENT PRIMARY KEY,paper_id INT NOT NULL,actor INT NOT NULL,event VARCHAR(40) NOT NULL,details VARCHAR(1000),created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP);

CREATE TABLE IF NOT EXISTS et_exam_end(paper_id INT PRIMARY KEY,ended_at BIGINT NOT NULL,ended_by INT NOT NULL,reason VARCHAR(500) NOT NULL);

CREATE TABLE IF NOT EXISTS et_member_category_access (
 user_id INT PRIMARY KEY, mode VARCHAR(16) NOT NULL, version INT NOT NULL,
 modified_by INT NOT NULL, modified_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS et_member_category_grant (
 user_id INT NOT NULL, field_id INT NOT NULL, PRIMARY KEY(user_id,field_id),
 INDEX ix_category_members(field_id,user_id)
);
CREATE TABLE IF NOT EXISTS et_member_category_audit (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id INT NOT NULL, actor INT NOT NULL,
 mode VARCHAR(16) NOT NULL, version INT NOT NULL, field_ids VARCHAR(12000) NOT NULL,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, INDEX ix_category_audit(user_id,id)
);

CREATE TABLE et_department(id INT AUTO_INCREMENT PRIMARY KEY,name VARCHAR(40) NOT NULL UNIQUE);
CREATE TABLE et_department_guard(id INT PRIMARY KEY);
INSERT INTO et_department_guard(id) VALUES(1);

CREATE TABLE et_exam_entry_count(history_id INT PRIMARY KEY,entry_count BIGINT NOT NULL DEFAULT 0);
CREATE TABLE et_exam_entry_token(history_id INT NOT NULL,entry_token VARCHAR(36) NOT NULL,PRIMARY KEY(history_id,entry_token));

CREATE TABLE IF NOT EXISTS et_self_assessment_attempt (
  id INT AUTO_INCREMENT PRIMARY KEY,
  user_id INT NOT NULL,
  stage_id INT NOT NULL,
  field_id INT NOT NULL,
  bank_name VARCHAR(128) NOT NULL,
  bank_selection CLOB,
  paper_xml CLOB NOT NULL,
  answers_json CLOB NOT NULL,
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
