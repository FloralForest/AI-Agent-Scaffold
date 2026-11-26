# 静态页面与后端接口对接说明

## 1. 范围与证据

本说明对应 `docs/dev-ops/nginx/html` 的学习页面。已撤销额外的 local 配置，当前沿用 `application.yml → application-dev.yml → agent/only-one-agent.yml`。原有模型、百度 MCP 和数据库设置保留；启动步骤及验证范围见[本地运行说明](../LOCAL-RUN.md)。不需要单独部署 Nginx。

先读[使用说明](README.md)。另外两份文件是开发要求：[登录页提示词](login-prompt.md)、[对话页提示词](chat-prompt.md)；它们的验收项不能直接当作现有能力。

| 代码位置 | 用途 |
|---|---|
| [login.html](../dev-ops/nginx/html/login.html)、[login.js](../dev-ops/nginx/html/js/login.js) | 演示账号比较、Cookie 写入及跳转。 |
| [index.html](../dev-ops/nginx/html/index.html)、[chat.js](../dev-ops/nginx/html/js/chat.js) | 列表加载、创建会话、普通聊天和消息展示。 |
| [common.js](../dev-ops/nginx/html/js/common.js)、[config.js](../dev-ops/nginx/html/js/config.js) | 共享请求、登录标记、API 地址及超时配置。 |
| [AgentServiceController.java](../../AI-Agent-Scaffold-trigger/src/main/java/com/AI/trigger/http/AgentServiceController.java) | 对外 HTTP 路径、字段转换与异常包装。 |
| [IAgentService.java](../../AI-Agent-Scaffold-api/src/main/java/com/AI/api/IAgentService.java) | 对外接口声明。 |
| [DTO 目录](../../AI-Agent-Scaffold-api/src/main/java/com/AI/api/dto/) | 当前请求、响应字段边界。 |
| [Response.java](../../AI-Agent-Scaffold-api/src/main/java/com/AI/api/response/Response.java) | `code/info/data` 包装。 |
| [ResponseCode.java](../../AI-Agent-Scaffold-types/src/main/java/com/AI/types/enums/ResponseCode.java) | 业务成功码与错误码。 |
| [ChatService.java](../../AI-Agent-Scaffold-domain/src/main/java/com/AI/domain/agent/service/chat/ChatService.java) | 会话缓存和 Runner 调用。 |

路径均相对本文件，文档换机器后不依赖某个用户的磁盘目录。

## 2. 当前真实行为

- 登录没有调用服务器：前端比较 `admin/admin` 后写入演示标记，不能阻止别人绕过页面直接请求后端。
- Cookie 名为 `ai_agent_login`，URL 编码前的数据为 `{user, ts}`；当前写入 7 天有效期、Path=/、SameSite=Lax。
- 当前页面校验标记结构和 7 天有效期，无效时跳转并停止接口请求；标记仍可伪造，不属于后端鉴权。
- 对话页首次发送调用 `create_session`，后续消息复用 sessionId。支持“新建对话”，不提供历史会话查询。
- 页面切换智能体会清空当前对话；后端默认会话按 userId 和 agentId 隔离，显式会话也核对归属。
- 当前页面使用普通聊天接口，没有调用 `chat_stream`。页面没有图片上传接口。
- `ChatService` 使用 InMemoryRunner；进程重启会失去内存会话，浏览器保留记录不等于服务端会话仍有效。

## 3. 地址配置

当前 [config.js](../dev-ops/nginx/html/js/config.js)：

```javascript
window.APP_CONFIG = {
    API_BASE: "",
    REQUEST_TIMEOUT_MS: 180000
};
```

- `API_BASE` 是根地址，不再附加 `/api/v1`；页面自己拼接完整接口路径。
- 空 API_BASE 表示请求当前页面所在服务；dev 配置由后端同时提供静态页面和接口，默认端口为 8091。
- `127.0.0.1` 指访问页面的浏览器所在电脑。部署给其他人使用时，不代表后端服务器地址。
- 页面应通过 HTTP/HTTPS 静态服务打开，不以 `file://` 方式联调。
- 需要分离部署时可填写后端根地址，但必须自行验证网络和跨域；本地学习无需修改。
- HTTPS 页面不能直接请求不受信任的 HTTP 后端；优先通过同源 HTTPS 入口代理。

## 4. 普通接口的共同约定

- 前缀：`/api/v1/`。JSON 请求使用 `Content-Type: application/json`。
- 成功响应：字符串 `code === "0000"`。HTTP 200 不等于业务成功；Controller 也可能返回失败 code。
- `info` 是提示信息，`data` 是页面需要的数据。失败时 data 可能为空，不直接展示堆栈。
- agentId、userId、sessionId 均按字符串处理，避免编号精度丢失或格式改变。
- 当前没有登录、注册、Token 刷新或会话历史接口；显式调用 create_session 即创建新会话，不另造路径。
- 前端不应获得模型密钥、MCP 凭据、完整 Agent YAML、Runner 内部对象、数据库配置或工具内部参数。

| code | 当前含义 |
|---|---|
| `0000` | 成功 |
| `0001` | 未知失败 |
| `0002` | 非法参数 |
| `0003` | 不存在的方法 |
| `E0001` | 智能体不存在 |
| `E0002` | 智能体 MCP 配置不可加载 |

这是枚举中的含义，不表示每个入口都已完成这些校验。

### 4.1 智能体列表

`GET /api/v1/query_ai_agent_config_list`，无请求体。

页面只读取以下三个字段。名称用于显示，编号用于发请求，不暴露完整配置。

```json
{
  "code": "0000",
  "info": "成功",
  "data": [
    {"agentId": "100003", "agentName": "单一智能体", "agentDesc": "学习助手"}
  ]
}
```

### 4.2 创建新会话

`POST /api/v1/create_session`：

```json
{"agentId": "100003", "userId": "admin"}
```

```json
{"code": "0000", "info": "成功", "data": {"sessionId": "session-demo"}}
```

也存在 GET 兼容入口：`/api/v1/create_session?agentId=100003&userId=admin`。GET 使用查询参数，不携带 JSON 请求体；页面默认仍用 POST。

显式调用每次返回新 sessionId。后续发送应复用该编号，不能每条消息都创建。旧的三参数 Java 聊天方法仍按 userId 和 agentId 复用默认会话；这与 HTTP 显式创建的语义不同。

### 4.3 普通聊天

`POST /api/v1/chat`：

```json
{
  "agentId": "100003",
  "userId": "admin",
  "sessionId": "session-demo",
  "message": "你好，请介绍一下你能做什么。"
}
```

```json
{"code": "0000", "info": "成功", "data": {"content": "智能体回复内容。"}}
```

- DTO 只有上述四个字段。当前 HTTP 接口不接收领域对象里的 files、inlineDatas 等附件字段。
- sessionId 缺省时，Controller 会再次调用创建会话；前端默认仍显式取得并传入 sessionId。
- content 是服务端收集的可显示文本，会跳过用户事件、部分事件和思考内容，不序列化内部工具参数。它仍可能包含多段回答，页面按不可信纯文本展示。
- 没有可显示文本时返回失败 code；不把空内容当成成功。
- 不自动重试聊天请求。失败或超时可能发生在服务器已经执行之后，重复请求可能产生费用或重复工具操作。

### 4.4 流式聊天：存在入口，协议尚未完整约定

`POST /api/v1/chat_stream`，使用与普通聊天相同的四个请求字段；前端应先确保 sessionId 有效。

当前 Controller 使用 `ResponseBodyEmitter`，发送 `event.stringifyContent()`，超时设置为 180000 毫秒；没有显式的 SSE 帧、事件名、结束标记或 NDJSON 分隔约定。

因此不能把它写成“已支持标准 SSE”。也不能把 fetch 的一个网络数据块当成一条完整事件，或把流式响应按 `{code, info, data}` 一次性解析。浏览器原生 EventSource 不能直接按这里的 POST JSON 方式调用。

正式接入前应另行约定 Content-Type、编码、消息边界、完成与错误信号、断线/超时策略、代理缓冲和取消行为。Spring 对原始流与 SSE 使用不同的接口，见[Spring MVC 异步响应说明](https://docs.spring.io/spring-framework/reference/6.2/web/webmvc/mvc-ann-async.html)。

## 5. 当前页面的实际调用顺序

```text
login.html：校验演示账号 → 写 Cookie → 跳转 index.html
index.html：读 Cookie → 读 API_BASE → GET 智能体列表
首次发送：POST create_session → 保存 sessionId → POST chat → 展示 data.content
后续发送：复用 sessionId → POST chat → 展示 data.content
新建或切换智能体：清空当前对话 → 下次发送创建独立会话
失败：就地显示错误 → 用户手动重试，不自动重复提交
```

会话列表和持久化历史尚未实现；刷新页面开始新的页面对话，后端重启会清空内存会话。

## 6. Nginx 与跨域建议

本地学习直接由 Spring Boot 提供页面，无需 Nginx。以下仅供将来分离部署时参考，尚未做 Nginx 部署验证；需放入已有 server 并按实际网络验证：

```nginx
location /api/ {
    # proxy_pass 不附加 URI，保留 /api/v1/... 原路径。
    proxy_pass http://127.0.0.1:8091;
    proxy_http_version 1.1;
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_connect_timeout 5s;
    proxy_read_timeout 180s;
    # 流式接入前需确认事件协议；关闭缓冲本身不等于支持 SSE。
    proxy_buffering off;
    # 不让代理在模型请求失败后自动向其他上游重试。
    proxy_next_upstream off;
}
```

- 若写成 `proxy_pass http://127.0.0.1:8091/;`，会改变路径替换行为，应防止丢失 /api/ 前缀。见[NGINX 代理模块说明](https://nginx.org/en/docs/http/ngx_http_proxy_module.html#proxy_pass)。
- Docker 中的 127.0.0.1 是 Nginx 容器自身，后端不在同一容器时必须改成可达的上游地址。
- 上例 read_timeout 是两次上游读取之间的等待限制，不是整次请求一定能运行 180 秒；还需核对浏览器、网关、Servlet 和模型超时。
- 跨域 POST JSON 可能先发 OPTIONS。当前 Controller 的 `@CrossOrigin(origins = "*")` 只是跨域策略，不是身份校验。
- 当前演示 Cookie 由页面自己读取并用于请求体，不需要为此直接加 `credentials: "include"`。将来用服务端 Cookie 鉴权时，必须单独配置允许的来源和凭据；携带凭据的跨域响应不能使用通配来源，见[MDN CORS 说明](https://developer.mozilla.org/en-US/docs/Web/HTTP/Guides/CORS)。

## 7. 已知限制与排查顺序

| 现象或风险 | 先核对什么 | 处理边界 |
|---|---|---|
| 接口返回 0001 | 看脱敏后端异常和模型认证、权限。 | Controller 已改 jakarta 注入并通过回归；不要仅凭 0001 猜注入失败。 |
| 会话不存在或失效 | sessionId 是否属于当前 userId、agentId，服务是否重启。 | 新建对话重试，不混用旧编号。 |
| 新建仍返回同一编号 | 是否访问旧服务或旧构建。 | 当前显式创建已验证返回不同编号。 |
| 未登录也能请求后端 | 前端演示标记可伪造，后端未实现对应鉴权。 | 不能对公网当成已完成的账号系统。 |
| 模型图片能力异常 | HTTP DTO 仅支持文本；补丁还会把多轮用户附件集中补到一条用户消息。 | 区分 HTTP 契约与领域能力；不能仅改页面宣称解决。 |
| 断流、文本粘连或无法解析 | 当前流式接口未定义稳定的事件边界。 | 不按网络分块切消息，先补协议。 |
| 接口没有内容 | 查看模型是否返回文本以及业务错误。 | 页面严格检查 code 和必要字段；后端拒绝空成功。 |
| 页面无法连接 | Network 中的最终 URL、HTTP 状态、OPTIONS、响应正文、浏览器 Console。 | 不把所有 fetch 错误统称“后端未启动”。 |

诊断顺序：页面实际地址 → config.js 是否加载 → API_BASE 最终值 → 请求路径和方法 → HTTP/业务码 → 脱敏服务端日志 → 会话归属和模型/MCP 状态。不要把密钥、完整 YAML 或聊天敏感内容贴进排错报告。

## 8. 验收与验证边界

1. Java 17 全模块构建及离线回归用于验证本轮配置收敛和密钥清理，不发起真实模型或 MCP 请求。
2. 此前 Chrome 的两轮真实聊天是在现已撤销的 local 配置下完成，不能作为当前 dev + 百度 MCP 的联调证明；当前配置需由用户提供新凭据后再验证。
3. 连续两次显式创建返回不同编号；桌面和手机页面无横向溢出。
4. 业务失败、空列表、重复提交、手动重试、切换智能体、HTML 文本展示、中文输入法和退出通过 Mock 检查；Mock 不冒充真实模型验证。
5. 前端中止、代理断开或退出登录，不等于后端执行已经取消；当前没有完整的取消确认协议。

本次实际改动了页面、必要 Java 类、本地配置和正式回归测试。未实现正式鉴权、历史存储或流式页面；没有验证 Nginx 部署。完整文件清单见[本地运行说明](../LOCAL-RUN.md)。
