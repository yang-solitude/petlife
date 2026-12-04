# Docker 本地一键启动（2026-11-28）

本次仅新增部署覆盖配置、启动/停止脚本和文档，不修改 Java/Vue 业务代码，不改写已有部署文件及未提交的业务改动。

## 使用

1. 安装并启动 Docker Desktop，使用 Linux 容器及 Docker Compose v2。无需本机安装 Java、Maven、Node 或 MySQL；首次构建需要网络和足够磁盘空间。
2. 在仓库根目录双击 `start-docker.bat`。首次下载镜像、编译前后端可能较慢。完成后访问 http://localhost:8088 。
3. 首次自动生成 `deploy/.env.local`，店长为 `owner`，密码为其中的 `OWNER_PASSWORD`；顾客 `user_a` / `user_b` 使用 `DEMO_USER_PASSWORD`。脚本不输出密码。请用编辑器查看并妥善保管，不上传或分享该文件。
4. 双击 `stop-docker.bat` 停止容器，保留数据库及上传数据。再次启动不会重新生成密码。
5. 修改代码后，在根目录终端执行 `./start-docker.bat -Rebuild` 重新构建。

状态及日志：

```powershell
./scripts/docker-local.ps1 -Action Status
./scripts/docker-local.ps1 -Action Logs
```

默认端口仅绑定本机 8088。端口冲突时同时修改 `deploy/.env.local` 的 `HTTP_PORT` 和 `CORS_ALLOWED_ORIGINS`，使用新端口访问；脚本成功提示的 URL 固定为默认端口。启动失败不会删除数据，可查看日志后重试。Compose 需要支持 `up --wait`。

## 隔离、安全与边界

- 项目名 `petlife-local`，数据库、Redis、上传使用独立 Docker 数据卷；不导入、不覆盖宿主现有 MySQL 和 uploads。
- MySQL、Redis、后端不映射宿主端口；浏览器通过 Nginx 同源访问 API 和 WebSocket。
- 保留已有 `compose.app.yml`，叠加 `compose.local.yml` 使用 dev 模式，因为当前支付实现明确拒绝非 dev/test 环境。**仅供学习演示，不是生产部署或真实支付。** 直接使用原生产配置仍受这一限制。
- 覆盖 Spring 数据源变量，防止 dev 配置指向本机数据库；关闭 MyBatis SQL 输出。镜像仍包含源码中的现有 dev 配置，不得公开发布镜像；本次不改源码配置。
- 首次成功后自动关闭初始化开关，并重新应用配置。演示种子继续启用以刷新排班（也可能按现有逻辑补齐/开放演示门店），不要用于真实经营数据；需要纯手工数据时自行关闭 `PETLIFE_DEMO`。
- 不要删除 `.env.local` 或使用 `down -v`。前者会丢失数据库密码/解密密钥，后者会删除数据卷；仅改环境文件不等于更改已有数据库/账号密码。
- 密钥文件受现有 `.gitignore` 和 `.dockerignore` 排除，但未额外设置 Windows 文件权限，需自行保护本机账号和目录。备份时同时保管密钥文件、数据库和上传数据。

## 验证

### Windows PowerShell 编码兼容修复（2026-11-28）

用户双击启动时出现 MissingEndCurlyBrace。已用 Windows PowerShell 的 `Parser.ParseFile` 复现：UTF-8 无 BOM 脚本中的中文注释在本机旧编码读取时破坏了解析。此前模拟测试使用 .NET ReadAllText 后再创建 ScriptBlock，绕过了真实文件编码检测，因此漏检。

将两个 PowerShell 脚本中的注释改为 ASCII，不改业务代码、密码或现有数据。新增真实文件 ParseFile 回归；Windows PowerShell 执行模拟测试通过，包含首次启动、再次启动、初始化关闭、密钥保持与安全停止。直接 `powershell.exe -File scripts/docker-local.ps1 -Action Status` 已不再有解析错误，正常报告未安装/未找到 Docker，并返回失败码 1。尚未验证真实容器，下一步需要安装并启动 Docker Desktop。

本机未检测到 Docker CLI/Desktop，未运行真实镜像构建、Compose 启动、数据库初始化及 HTTP/WebSocket 验证。PowerShell 语法检查通过；`scripts/test-docker-local.ps1` 模拟验证首次启动、重建参数、关闭初始化、密钥保持、再次启动、状态、日志和不删除卷的停止流程。第一次测试发现临时目录清理路径判断异常，已修正后复测。模拟检查不能等同实际容器可用。

回退：执行停止脚本后，移除本次新增脚本和本地覆盖配置即可；保留 `.env.local` 与 Docker 数据卷以便恢复。不需要回退业务源码。未提交、未推送。
