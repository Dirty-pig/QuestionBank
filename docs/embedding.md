# 把题库放进 WebView

### WebView 可以直接指定网址

把题库站点的 `/embed.html` 设为 WebView 的顶层地址。这个页面已包含铺满窗口的 iframe，子页面使用同一站点的 `/app/login`，沿用原有登录会话。不要再给这个顶层页面套 iframe。

### 已有网页外壳

在外壳里使用以下片段，示例假定题库和外壳同源。使用不同端口时，把 `src` 写成题库登录页的完整地址。

```html
<iframe title="研发部题库" src="/app/login" allow="fullscreen" allowfullscreen
        style="display:block;width:100%;height:100%;border:0"></iframe>
```

默认只允许同源嵌入。外壳在其他来源时，在题库服务的外部配置里将 `examxx.embed.origins` 设为可信外层页面的来源，多个来源用英文逗号分隔。示例为 `http://localhost:5173,http://localhost:8088`。每个来源只含协议、主机和可选端口。使用嵌套 iframe 时，所有上级都要满足来源限制。配置变更需重启应用。

外壳要给 iframe 留出高度，考试时还需要 WebView 支持全屏。如果外壳是 HTTPS 页面，应使用同源代理，避免浏览器拦截 HTTP 子页面。

### 登录和权限

页面可以显示，登录仍需要浏览器接受题库的会话 Cookie。HTTP 部署建议让外壳和题库使用相同的协议与主机名，允许端口不同。跨站外壳应改为直接加载顶层入口，或把 `/app/`、`/resources/app/`、`/api/app/`、`/files/` 一起代理到外壳站点，保留原路径并转发会话 Cookie。

前端仍从题库页面同源调用 API。接口继续校验会话和角色，不向外壳开放读取权限。嵌入时无需把账号、密码或会话标识放进 URL。
