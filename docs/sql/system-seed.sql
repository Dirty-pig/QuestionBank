-- System metadata only.
INSERT INTO et_role (id, authority, name, code) VALUES
  (1, 'ROLE_ADMIN', '业务管理员', 'admin'),
  (2, 'ROLE_TEACHER', '教师', 'teacher'),
  (3, 'ROLE_STUDENT', '普通成员', 'student'),
  (4, 'ROLE_SUPER_ADMIN', '超级管理员', 'superadmin');

INSERT INTO et_question_type (id, name, subjective) VALUES
  (1, '单选题', 0), (2, '多选题', 0), (3, '判断题', 0), (4, '填空题', 0),
  (5, '简答题', 1), (6, '论述题', 1), (7, '分析题', 1);

INSERT INTO et_department_guard (id) VALUES (1);
