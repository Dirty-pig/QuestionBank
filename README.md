# QuestionBank 题库与在线考试

包含成员和题库管理、练习、自动组卷、考试、阅卷及成绩报告。前端使用 React、TypeScript 和 Vite，后端使用 Java 17、Spring Boot 和 MyBatis。发布时前端嵌入 Spring Boot JAR。

## 本地启动

1. 安装 Docker 和 Docker Compose。
2. 将 [.env.example](.env.example) 复制成 \`.env\`，配置应用数据库密码和 MySQL 管理密码。
3. 运行 \`docker compose up --build\`，打开 [登录页](http://localhost:8080/app/login)。

首次启动在新的 MySQL 数据卷建立数据库结构与系统字典。题库和账号为空。题目可通过管理员页面录入或使用空白导入模板上传。

管理员注册需要设置 \`EXAMXX_ADMIN_REGISTRATION_CODE_SHA256\`，值为自行选取的管理员注册码的 SHA-256 十六进制摘要。应用保留现有公司邮箱规则。完成首次注册后可撤销注册码设置。需要超级管理员时，由数据库管理员先核实刚注册的业务管理员账号，再在 \`et_r_user_role\` 以 \`et_role.authority = 'ROLE_SUPER_ADMIN'\` 对应角色授予该账号权限。

## 本地构建

需要 Java 17、Maven 和 Node.js。使用 Docker 之外的 MySQL 时，对新库依次应用 [schema.sql](docs/sql/schema.sql) 与 [system-seed.sql](docs/sql/system-seed.sql)，然后设置 \`EXAMXX_DB_URL\`、\`EXAMXX_DB_USER\`、\`EXAMXX_DB_PASSWORD\`。

\`\`\`sh
cd frontend
npm ci
npm run build:embedded
cd ..
mvn package
java -jar target/examxx-0.0.1-SNAPSHOT.jar
\`\`\`

## 源码与数据

- \`frontend/\` 包含前端源码和依赖锁文件。
- \`src/main/java/\` 和 \`src/main/resources/\` 包含后端实现、MyBatis 映射及公共配置。
- \`docs/sql/\` 提供空库结构和系统字典。
- 题目、答案、成员记录及业务测试数据独立保存。公开仓库附带无需数据夹具的单元测试。
