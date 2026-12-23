-- Fresh MySQL 8.4 database schema.
SET NAMES utf8mb4;
SET @previous_fk_checks=@@FOREIGN_KEY_CHECKS;
SET FOREIGN_KEY_CHECKS=0;

CREATE TABLE `et_answer_stage` (
  `stage_id` int NOT NULL AUTO_INCREMENT,
  `stage_name` varchar(100) NOT NULL,
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator` int NOT NULL,
  `memo` varchar(500) DEFAULT NULL,
  `state` decimal(1,0) NOT NULL DEFAULT '1',
  PRIMARY KEY (`stage_id`),
  KEY `fk_answer_stage_creator` (`creator`),
  CONSTRAINT `fk_answer_stage_creator` FOREIGN KEY (`creator`) REFERENCES `et_user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_comment` (
  `comment_id` int NOT NULL AUTO_INCREMENT,
  `question_id` int NOT NULL,
  `index_id` int NOT NULL,
  `user_id` int NOT NULL,
  `content_msg` mediumtext NOT NULL,
  `quoto_id` int NOT NULL DEFAULT '0',
  `re_id` int NOT NULL DEFAULT '0',
  `create_time` timestamp NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`comment_id`),
  KEY `fk_q_id` (`question_id`),
  KEY `fk_u_id` (`user_id`),
  CONSTRAINT `fk_q_id` FOREIGN KEY (`question_id`) REFERENCES `et_question` (`id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_u_id` FOREIGN KEY (`user_id`) REFERENCES `et_user` (`id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_department` (
  `id` int NOT NULL AUTO_INCREMENT,
  `name` varchar(40) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_department_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_department_guard` (
  `id` int NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `et_exam_analysis_attempt` (
  `history_id` int NOT NULL,
  `grade_version` int NOT NULL,
  `grade_status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `raw_total` decimal(16,6) DEFAULT NULL,
  `raw_pass` int NOT NULL,
  PRIMARY KEY (`history_id`),
  CONSTRAINT `fk_exam_analysis_history` FOREIGN KEY (`history_id`) REFERENCES `et_user_exam_history` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_exam_analysis_score` (
  `history_id` int NOT NULL,
  `question_id` int NOT NULL,
  `question_key` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `earned` decimal(16,6) NOT NULL,
  `maximum` decimal(16,6) NOT NULL,
  PRIMARY KEY (`history_id`,`question_id`),
  CONSTRAINT `fk_exam_analysis_attempt` FOREIGN KEY (`history_id`) REFERENCES `et_exam_analysis_attempt` (`history_id`) ON DELETE CASCADE,
  CONSTRAINT `ck_exam_analysis_points` CHECK (((`maximum` > 0) and (`earned` >= 0) and (`earned` <= `maximum`)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_exam_audience` (
  `paper_id` int NOT NULL,
  `version` int NOT NULL DEFAULT '1',
  PRIMARY KEY (`paper_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_exam_audit` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `paper_id` int NOT NULL,
  `actor` int NOT NULL,
  `event` varchar(40) COLLATE utf8mb4_unicode_ci NOT NULL,
  `details` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `created_at` timestamp NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_exam_control` (
  `paper_id` int NOT NULL,
  `opens_at` bigint DEFAULT NULL,
  `closes_at` bigint DEFAULT NULL,
  `version` int NOT NULL DEFAULT '1',
  PRIMARY KEY (`paper_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_exam_end` (
  `paper_id` int NOT NULL,
  `ended_at` bigint NOT NULL,
  `ended_by` int NOT NULL,
  `reason` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`paper_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_exam_entry_count` (
  `history_id` int NOT NULL,
  `entry_count` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`history_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_exam_entry_token` (
  `history_id` int NOT NULL,
  `entry_token` char(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  PRIMARY KEY (`history_id`,`entry_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_exam_mark` (
  `history_id` int NOT NULL,
  `question_id` int NOT NULL,
  `score` double NOT NULL,
  PRIMARY KEY (`history_id`,`question_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_exam_mark_draft` (
  `history_id` int NOT NULL,
  `question_id` int NOT NULL,
  `score` double DEFAULT NULL,
  `actor` int NOT NULL,
  `saved_at` bigint NOT NULL,
  PRIMARY KEY (`history_id`,`question_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `et_exam_paper` (
  `id` int NOT NULL AUTO_INCREMENT,
  `name` varchar(40) NOT NULL,
  `content` mediumtext,
  `duration` int NOT NULL,
  `total_point` decimal(12,1) DEFAULT '0.0',
  `pass_point` int DEFAULT '0',
  `group_id` int NOT NULL,
  `is_visible` tinyint(1) NOT NULL DEFAULT '0',
  `status` tinyint(1) NOT NULL DEFAULT '0',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `summary` varchar(100) DEFAULT NULL,
  `is_subjective` tinyint(1) DEFAULT NULL,
  `answer_sheet` mediumtext,
  `creator` varchar(40) DEFAULT NULL,
  `paper_type` varchar(40) NOT NULL DEFAULT '1',
  `field_id` int DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `group_id` (`group_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_exam_participant` (
  `paper_id` int NOT NULL,
  `user_id` int NOT NULL,
  `added_by` int NOT NULL,
  `added_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`paper_id`,`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_exam_score_policy` (
  `paper_id` int NOT NULL,
  `enabled` tinyint NOT NULL DEFAULT '0',
  `initial_total` decimal(16,6) NOT NULL,
  `initial_pass` int NOT NULL,
  PRIMARY KEY (`paper_id`),
  CONSTRAINT `fk_exam_score_paper` FOREIGN KEY (`paper_id`) REFERENCES `et_exam_paper` (`id`) ON DELETE CASCADE,
  CONSTRAINT `ck_exam_score_enabled` CHECK ((`enabled` in (0,1))),
  CONSTRAINT `ck_exam_score_threshold` CHECK (((`initial_total` > 0) and (`initial_pass` >= 0) and (`initial_pass` <= `initial_total`)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_exam_summary` (
  `history_id` int NOT NULL,
  `paper_id` int NOT NULL,
  `user_id` int NOT NULL,
  `started_at` bigint NOT NULL,
  `deadline` bigint NOT NULL,
  `submitted_at` bigint DEFAULT NULL,
  `answered` int NOT NULL DEFAULT '0',
  `objective_score` double NOT NULL DEFAULT '0',
  `pending_count` int NOT NULL DEFAULT '0',
  `grade_status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `version` int NOT NULL DEFAULT '0',
  `submit_kind` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`history_id`),
  KEY `ix_exam_due` (`submitted_at`,`deadline`),
  KEY `ix_exam_member` (`paper_id`,`user_id`,`history_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_field` (
  `field_id` int NOT NULL AUTO_INCREMENT,
  `field_name` varchar(50) NOT NULL,
  `memo` varchar(100) DEFAULT NULL,
  `state` decimal(1,0) NOT NULL DEFAULT '1',
  PRIMARY KEY (`field_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_group` (
  `id` int NOT NULL AUTO_INCREMENT,
  `name` varchar(40) NOT NULL,
  `group_level_id` int NOT NULL,
  `parent` int NOT NULL,
  PRIMARY KEY (`id`),
  KEY `group_level_id` (`group_level_id`),
  KEY `parent` (`parent`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_knowledge_point` (
  `point_id` int NOT NULL AUTO_INCREMENT,
  `point_name` varchar(100) NOT NULL,
  `field_id` int NOT NULL,
  `memo` varchar(100) DEFAULT NULL,
  `state` decimal(1,0) DEFAULT '1',
  PRIMARY KEY (`point_id`),
  KEY `fk_knowledge_field` (`field_id`),
  CONSTRAINT `et_knowledge_point_ibfk_1` FOREIGN KEY (`field_id`) REFERENCES `et_field` (`field_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_member_category_access` (
  `user_id` int NOT NULL,
  `mode` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL,
  `version` int NOT NULL,
  `modified_by` int NOT NULL,
  `modified_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_member_category_audit` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `actor` int NOT NULL,
  `mode` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL,
  `version` int NOT NULL,
  `field_ids` varchar(12000) COLLATE utf8mb4_unicode_ci NOT NULL,
  `created_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `ix_category_audit` (`user_id`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_member_category_grant` (
  `user_id` int NOT NULL,
  `field_id` int NOT NULL,
  PRIMARY KEY (`user_id`,`field_id`),
  KEY `ix_category_members` (`field_id`,`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_member_stage` (
  `user_id` int NOT NULL,
  `stage_id` int NOT NULL,
  PRIMARY KEY (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_news` (
  `id` int NOT NULL AUTO_INCREMENT,
  `titile` varchar(100) NOT NULL,
  `content` varchar(2000) NOT NULL,
  `user_id` int NOT NULL,
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `is_expire` tinyint(1) NOT NULL DEFAULT '0',
  `type` tinyint(1) NOT NULL DEFAULT '0',
  `group_id` int NOT NULL DEFAULT '-1',
  PRIMARY KEY (`id`),
  KEY `user_id` (`user_id`),
  CONSTRAINT `et_news_ibfk_1` FOREIGN KEY (`user_id`) REFERENCES `et_user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_practice_paper` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `name` varchar(40) NOT NULL,
  `content` mediumtext,
  `duration` int NOT NULL,
  `total_point` int DEFAULT '0',
  `pass_point` int DEFAULT '0',
  `group_id` int NOT NULL,
  `is_visible` tinyint(1) NOT NULL DEFAULT '0',
  `status` tinyint(1) NOT NULL DEFAULT '0',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `summary` varchar(100) DEFAULT NULL,
  `is_subjective` tinyint(1) DEFAULT NULL,
  `answer_sheet` mediumtext,
  `creator` varchar(40) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `group_id` (`group_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_question` (
  `id` int NOT NULL AUTO_INCREMENT,
  `name` varchar(40) NOT NULL,
  `content` varchar(2000) NOT NULL,
  `question_type_id` int NOT NULL,
  `duration` int DEFAULT NULL,
  `points` int DEFAULT NULL,
  `group_id` int DEFAULT NULL,
  `is_visible` tinyint(1) NOT NULL DEFAULT '0',
  `create_time` timestamp NULL DEFAULT NULL,
  `creator` varchar(20) NOT NULL DEFAULT 'admin',
  `last_modify` timestamp NULL DEFAULT CURRENT_TIMESTAMP,
  `answer` mediumtext NOT NULL,
  `expose_times` int NOT NULL DEFAULT '2',
  `right_times` int NOT NULL DEFAULT '1',
  `wrong_times` int NOT NULL DEFAULT '1',
  `difficulty` int NOT NULL DEFAULT '1',
  `analysis` mediumtext,
  `reference` varchar(1000) DEFAULT NULL,
  `examing_point` varchar(5000) DEFAULT NULL,
  `keyword` varchar(5000) DEFAULT NULL,
  `category_l1` varchar(64) DEFAULT NULL,
  `category_l2` varchar(64) DEFAULT NULL,
  `category_l3` varchar(255) DEFAULT NULL,
  `author_name` varchar(255) DEFAULT NULL,
  `source_group` varchar(64) DEFAULT NULL,
  `score_rule` varchar(1000) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `question_type_id` (`question_type_id`),
  KEY `et_question_ibfk_5` (`creator`),
  CONSTRAINT `et_question_ibfk_1` FOREIGN KEY (`question_type_id`) REFERENCES `et_question_type` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_question_2_answer_stage` (
  `id` int NOT NULL AUTO_INCREMENT,
  `question_id` int NOT NULL,
  `stage_id` int NOT NULL,
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator` int DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_question_answer_stage` (`question_id`),
  KEY `fk_question_answer_stage_sid` (`stage_id`),
  KEY `fk_question_answer_stage_qid` (`question_id`),
  CONSTRAINT `fk_question_answer_stage_qid` FOREIGN KEY (`question_id`) REFERENCES `et_question` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_question_answer_stage_sid` FOREIGN KEY (`stage_id`) REFERENCES `et_answer_stage` (`stage_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_question_2_point` (
  `question_2_point_id` int NOT NULL AUTO_INCREMENT,
  `question_id` int DEFAULT NULL,
  `point_id` int DEFAULT NULL,
  PRIMARY KEY (`question_2_point_id`),
  KEY `fk_question_111` (`question_id`),
  KEY `fk_point_111` (`point_id`),
  CONSTRAINT `et_question_2_point_ibfk_1` FOREIGN KEY (`point_id`) REFERENCES `et_knowledge_point` (`point_id`),
  CONSTRAINT `et_question_2_point_ibfk_2` FOREIGN KEY (`question_id`) REFERENCES `et_question` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_question_edit_audit` (
  `question_id` int NOT NULL,
  `version` bigint NOT NULL,
  `actor` int NOT NULL,
  `action` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL,
  `created_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`question_id`,`version`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `et_question_type` (
  `id` int NOT NULL AUTO_INCREMENT,
  `name` varchar(20) NOT NULL,
  `subjective` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_r_user_role` (
  `user_id` int NOT NULL,
  `role_id` int NOT NULL,
  KEY `user_id` (`user_id`),
  KEY `role_id` (`role_id`),
  CONSTRAINT `et_r_user_role_ibfk_1` FOREIGN KEY (`user_id`) REFERENCES `et_user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_reference` (
  `reference_id` int NOT NULL AUTO_INCREMENT,
  `reference_name` varchar(200) NOT NULL,
  `memo` varchar(200) DEFAULT NULL,
  `state` decimal(10,0) NOT NULL DEFAULT '1',
  PRIMARY KEY (`reference_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_role` (
  `id` int NOT NULL AUTO_INCREMENT,
  `authority` varchar(20) NOT NULL,
  `name` varchar(20) NOT NULL,
  `code` varchar(10) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_user` (
  `id` int NOT NULL AUTO_INCREMENT,
  `username` varchar(40) NOT NULL,
  `truename` varchar(40) DEFAULT NULL,
  `password` char(40) NOT NULL,
  `email` varchar(40) NOT NULL,
  `phone` varchar(40) DEFAULT NULL,
  `add_date` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `expire_date` timestamp NULL DEFAULT NULL,
  `add_by` int DEFAULT NULL,
  `enabled` tinyint(1) DEFAULT '0',
  `field_id` int NOT NULL,
  `last_login_time` timestamp NULL DEFAULT NULL,
  `login_time` timestamp NULL DEFAULT NULL,
  `department` varchar(40) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_user_exam_history` (
  `id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `exam_paper_id` int NOT NULL,
  `content` mediumtext,
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `answer_sheet` mediumtext,
  `duration` int NOT NULL,
  `point_get` float(10,1) NOT NULL DEFAULT '0.0',
  `submit_time` timestamp NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_exam_history_member` (`user_id`,`exam_paper_id`,`id`),
  KEY `ix_exam_history_analysis` (`exam_paper_id`,`user_id`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `et_user_question_history_t` (
  `user_question_hist_id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `user_question_hist` mediumtext NOT NULL,
  `modify_time` timestamp NULL DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_question_hist_id`),
  UNIQUE KEY `idx_u_q_hist_userid` (`user_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

CREATE TABLE `t_c3p0` (
  `a` char(1) DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;

SET FOREIGN_KEY_CHECKS=@previous_fk_checks;
