# HTTP 靶场入口

此示例用于隔离测试环境。默认只在本机开放 [HTTP 入口](http://127.0.0.1:8443/)。HTTP 明文传输密码、会话和答卷，请使用测试账号和测试数据。

## 运行

1. 准备好原有数据库配置和应用 JAR。在仓库根目录启动应用，加载本目录的 [HTTP 配置](application-http.properties)。

   ```sh
   java -jar target/examxx-0.0.1-SNAPSHOT.jar --spring.profiles.active=http --spring.config.additional-location=file:./deploy/http/
   ```

2. 在同一台主机上使用 Caddy 2 验证并运行 [Caddyfile](Caddyfile)。已由服务管理的实例应更新现有服务配置，避免重复监听。

   ```sh
   caddy validate --config deploy/http/Caddyfile --adapter caddyfile
   caddy run --config deploy/http/Caddyfile --adapter caddyfile
   ```

Caddy 使用 `QB_HTTP_IP` 和 `QB_HTTP_PORT` 指定的地址和端口，默认值分别为 `127.0.0.1` 和 `8443`。应用仅在回环地址监听。修改后端端口时，给应用与 Caddy 设置相同的 `EXAMXX_PORT`，默认值为 `8080`。

## 从 HTTPS 切换

- 保留原有 IP、端口和访问范围。检查原有配置和环境变量，避免为 HTTP 入口强制设置 `server.servlet.session.cookie.secure=true`。
- 使用新的 `http://` 地址重新登录。HTTP 使用独立的 `QB_HTTP_SESSION` 会话 Cookie，保留 HttpOnly。旧 HTTPS 书签需要更换。
- 访问根路径 `/` 时，Caddy 返回 302 并指向 `/app/`。前端通过 `/api/app/auth/me` 校验当前会话。会话有效时进入 `/app/home`，未登录、已退出或会话失效时进入 `/app/login`。
- 直接访问 `/app/login` 仍可打开登录页。前端和 API 同源，未登录访问受保护的管理接口应返回 401。
