-- MySQL 8.4. Both account entry points save the full name separately from the unique email login.
ALTER TABLE et_user
  MODIFY truename LONGTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL COMMENT '真实姓名';
