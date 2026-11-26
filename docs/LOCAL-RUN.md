# 本地学习版使用说明

## 配置用哪一份

只使用项目原有配置链：

```text
application.yml
→ application-dev.yml
→ agent/only-one-agent.yml
```

额外新增的 application-local.yml、agent/local-agent.yml 已删除。原来的模型名、模型地址、百度搜索 MCP、插件和数据库设置保留，没有另建纯聊天 Agent，也没有暗中禁用 MCP。

页面由 dev 配置下的 Spring Boot 直接提供，不需要单独启动 Nginx。仅监听 127.0.0.1，演示登录不用于公网部署。

## 先配置凭据

| 环境变量 | 用途 | 什么时候需要 |
|---|---|---|
| AI_API_KEY | 你自己的模型服务 Key；当前模型地址为 https://api.edgefn.net，模型为 GLM-5.3-Flash。 | 运行后端或独立 ApiTest 示例时。 |
| BAIDU_SEARCH_API_KEY | 原百度搜索 MCP 使用的 API Key，与模型 Key 不是一回事。 | 当前 only-one-agent.yml 已配置百度搜索，启动时需要。 |
| BAIDU_MAP_AK | 百度地图 MCP 的 AK。 | 仅在启用原 test-agent.yml 的地图工具时需要。 |
| DB_PASSWORD | 本地 MySQL 密码；Compose 中的 MySQL 同样从这里读取。 | 使用数据库功能或启动对应 Compose 服务时。 |
| MCP_HTTP_PASSWORD | Compose 中 HTTP MCP 服务的访问密码。 | 启动该 Compose 服务时。 |

密钥不写入 Java、YAML、网页或提交到 Git。页面会使用后端进程中的凭据，真实聊天消耗该凭据所属账号的配额或余额；演示账号 admin/admin 不提供模型额度。

模型名称和地址仍在原 only-one-agent.yml 修改，不再由另一份 local 配置覆盖。需要数据库业务时，使用你自己的数据库，并通过 IDEA 或终端为后端进程设置 `DB_PASSWORD`。

## 方式一：启动脚本

在项目根目录打开 PowerShell。当前配置启用了百度搜索，先以隐藏输入方式提供它的凭据：

```powershell
$env:BAIDU_SEARCH_API_KEY = [Net.NetworkCredential]::new('', (Read-Host '百度搜索 API Key' -AsSecureString)).Password
.\tools\start-local.ps1
```

脚本会隐藏询问模型 AI_API_KEY，然后使用 Java 17 构建、以 dev 启动并打开浏览器。不会再从 ApiTest.java 或其他文件寻找真实密钥。

Java 或 Maven 未配置到环境变量时，传实际安装目录：

```powershell
.\tools\start-local.ps1 -JavaHome "你的 JDK 17 目录" -MavenHome "你的 Maven 目录"
```

打开 http://127.0.0.1:8091/login.html，演示账号、密码均为 admin。选择智能体后发送问题，同一对话复用上下文；新建对话会从下一条消息开始创建新会话。

端口占用时使用 -Port 8092；仅确认产物已更新时使用 -SkipBuild。停止本脚本启动的服务：

```powershell
.\tools\start-local.ps1 -Stop
Remove-Item Env:AI_API_KEY, Env:BAIDU_SEARCH_API_KEY -ErrorAction SilentlyContinue
```

PID 和启动输出位于 AI-Agent-Scaffold-app/target/local-run。日志只供本地排错，分享前仍应检查第三方异常中是否包含带凭据的 URL。

## 方式二：IDEA

1. 运行主类 com.AI.Application，JDK 选择 17。
2. 工作目录选择本项目根目录，确保 docs/dev-ops/nginx/html 可被读取。
3. 在运行配置的“环境变量”中填写 AI_API_KEY 和 BAIDU_SEARCH_API_KEY。默认 profile 已是 dev，不要填 local。
4. 启动后访问同一登录地址。不要把包含真实值的运行配置导出或提交。

独立运行 ApiTest.main 时只需要模型 AI_API_KEY；该示例自身会实际调用模型，也会消耗你的额度。未提供 Key 时现在会直接报清晰错误，不自动复用任何密钥。

百度 MCP 初始化失败应检查自己的 MCP 凭据和网络；本次没有通过删除工具或新建配置绕过。若你自己决定只学纯聊天，可在原 only-one-agent.yml 把 tool-mcp-list 改成空列表，并同步去掉提示词中的搜索要求，不需要新建 YAML。

## 密钥检查结果与处理

- ApiTest.java 中的完整模型 Key 已移除，改为 System.getenv("AI_API_KEY")。
- only-one-agent.yml、test-agent.yml、parallel-research-app.yml 中的密钥占位符统一改为环境变量；百度搜索和地图的服务地址、工具结构保留。
- AI-Agent-Scaffold-app/data/log 下的 log-info-2026-11-11.0.log、log-info-2026-11-15.0.log、log_info.log 已原位脱敏模型/MCP 密钥片段，没有删除日志或其他本地数据。
- 本地可见 Git 历史中，b09da840 的 test-agent.yml 含过完整百度 MCP 凭据；没有擅自改写历史、暂存区或远程仓库。
- .gitignore 增加本地 .env、IDEA 工作区/缓存及运行日志忽略规则；忽略规则不等于删除历史。
- 旧构建产物中的 local YAML 副本已清理；重新编译测试源码与打包，避免继续使用旧的硬编码或独立配置。

**已经出现过的完整模型 Key 和 MCP 凭据应在服务商后台撤销或轮换。删除当前文件里的值，不能让已泄露的值失效，也不能抹掉历史副本。**

本次扫描范围是当前项目源码、配置、文档、本地文本日志、构建文件及本地可见的相关 Git 历史；不代表已清理远程历史、IDE Local History、系统备份或其他目录。

## 本轮改动文件

- 删除：app/src/main/resources/application-local.yml、app/src/main/resources/agent/local-agent.yml。
- 修改：app/src/main/resources/application-dev.yml；agent/only-one-agent.yml、agent/test-agent.yml、agent/parallel-research-app.yml。
- Java：app/src/test/java/com/AI/test/ApiTest.java；先前新增的 app/src/test/java/com/AI/test/domain/agent/LocalChatRegressionTest.java。本轮未再修改生产 Java 类。
- 其他：tools/start-local.ps1、.gitignore、本说明、prompt/README.md、prompt/nginx-html-api-integration.md，以及上述 3 个旧日志。
- 上述 app 简写指项目中的 AI-Agent-Scaffold-app 模块；此前已完成的页面和必要业务修复保留。

## 验证边界

本轮 Java 17 全模块构建和 8 项离线回归通过；当前工作文件、暂存区、HEAD 和新 JAR 未检出完整模型/MCP 密钥，JAR 内也没有遗留 local 配置。不启动真实模型或百度 MCP，不使用旧密钥，也不产生真实模型 token 消耗。此前的两轮浏览器真实聊天使用的是已撤销的 local 配置，不能当作当前 dev + 百度 MCP 已联调通过。

服务当前保持停止。你提供自己的新凭据后，再按上面步骤启动和验证。演示登录不是正式鉴权，没有新增数据库持久化、历史会话或流式页面。
