# Trae Agent 代码 Wiki

> 分析对象：[bytedance/trae-agent](https://github.com/bytedance/trae-agent)
> 分析提交：`e839e559ac61bdd0e057c375dd1dee391fee797d`（2026-02-05）
> 文档语言：中文
> 说明：本 Wiki 基于仓库源码静态分析编写，路径均相对于仓库根目录。

---

## 1. 项目速览

| 项 | 内容 |
|---|---|
| 项目定位 | 基于 LLM 的通用软件工程任务 Agent（命令行工具 + 研究友好框架） |
| 主语言 | Python `>= 3.12` |
| 包管理 / 构建 | `uv` + `hatchling`，入口脚本 `trae-cli = trae_agent.cli:main` |
| 版本 | `0.1.0` |
| 核心抽象 | `Agent` / `BaseAgent` / `TraeAgent`、`Tool`、`LLMClient`、`Config`、`TrajectoryRecorder`、`CLIConsole` |
| 支持 LLM | OpenAI、Anthropic、Azure OpenAI、OpenRouter、Doubao（豆包）、Ollama、Google Gemini |
| 内置工具 | `bash`、`str_replace_based_edit_tool`、`json_edit_tool`、`sequentialthinking`、`task_done`、`ckg`（代码知识图谱），另支持 MCP 动态工具 |
| 运行模式 | 单任务 `run`、交互式 `interactive`（简易 / Rich Terminal UI）、Docker 容器模式 |
| 观测能力 | 轨迹 JSON 记录（LLM 交互 + Agent 步骤）、Lakeview 步骤摘要、Token 统计 |
| 评测体系 | SWE-bench / SWE-bench-Live / Multi-SWE-bench 评测脚本 + Patch Selection（Selector Agent） |

### 一句话架构

> `cli.py` 解析命令与配置 → `Agent` 装配 `TraeAgent` + `LLMClient` + `ToolExecutor` + `TrajectoryRecorder` + `CLIConsole` → `TraeAgent`（继承 `BaseAgent`）以「LLM 思考 → 调用工具 → 记录/展示 → 下一轮」循环执行，直至调用 `task_done` 或达到 `max_steps`。

---

## 2. 文档目录

| 文档 | 内容 | 适合谁 |
|---|---|---|
| [01-project-overview.md](01-project-overview.md) | 项目定位、特性、目录结构、技术栈、请求生命周期总览 | 所有人（先读） |
| [02-architecture.md](02-architecture.md) | 分层架构、模块依赖图、核心执行流程时序、扩展点 | 架构理解 |
| [03-agent-runtime.md](03-agent-runtime.md) | Agent 核心：`Agent` / `BaseAgent` / `TraeAgent` / 状态机 / 任务完成判定 / Patch 生成 | 二次开发 Agent 逻辑 |
| [04-tools-system.md](04-tools-system.md) | 工具框架：`Tool` / `ToolExecutor` / 内置工具 / MCP / CKG / Docker 工具执行 | 新增或修改工具 |
| [05-llm-clients.md](05-llm-clients.md) | LLM 客户端层：Provider 分发、消息格式转换、重试、轨迹挂钩 | 接入新模型供应商 |
| [06-cli-and-console.md](06-cli-and-console.md) | CLI 命令、交互循环、Simple/Rich Console、Lakeview | CLI / UI 使用与改造 |
| [07-configuration.md](07-configuration.md) | YAML / 旧版 JSON 配置、优先级、环境变量、MCP 配置、校验规则 | 部署与配置 |
| [08-trajectory-observability.md](08-trajectory-observability.md) | 轨迹记录器、JSON 结构、Lakeview 摘要、Token 统计 | 调试 / 研究 / 审计 |
| [09-docker-mode.md](09-docker-mode.md) | Docker 运行模式：容器生命周期、路径翻译、PyInstaller 工具二进制 | 隔离环境运行 |
| [10-evaluation.md](10-evaluation.md) | 基准评测脚本（SWE-bench 系）与 Patch Selection（Selector Agent） | 评测 / 论文复现 |
| [11-development-guide.md](11-development-guide.md) | 安装、配置、运行、测试、Lint、CI、二次开发指南 | 贡献者 |
| [12-dependency-map.md](12-dependency-map.md) | 模块依赖矩阵、关键类/函数索引、第三方依赖清单、已知限制 | 查阅索引 |

---

## 3. 推荐阅读路线

- **只想跑起来**：01 → 07 → 11
- **想改 Agent 行为**：02 → 03 → 04 → 05
- **想做研究 / 评测**：02 → 08 → 10
- **想接新模型或新工具**：04 / 05 → 11
- **想查类与函数**：直接看 12（索引表）

---

## 4. 快捷命令（取自 README / Makefile）

```bash
# 安装
uv sync --all-extras
source .venv/bin/activate

# 运行
trae-cli run "Create a hello world Python script"
trae-cli interactive
trae-cli show-config
trae-cli tools

# 测试 / 格式
make test
make fix-format
```

---

## 5. 关键事实卡片（便于快速回忆）

1. **对话历史由 LLM 客户端内部维护**：`BaseAgent` 每轮只把「新增消息」（工具结果 / 反思 / 提醒）传给 `LLMClient.chat()`，各 Provider 客户端通过 `reuse_history=True` 累加到自身 `message_history`。
2. **任务结束条件由工具调用触发**：`TraeAgent.llm_indicates_task_completed()` 判定「响应里是否包含 `task_done` 工具调用」；当 `must_patch=true` 时，还要求 `git diff`（剔除测试文件变更）非空。
3. **工具参数 schema 会按 Provider 适配**：`openai` 走严格模式（所有参数 required、可选参数转 nullable、`additionalProperties: false`），其余 Provider 按 `required` 字段输出。
4. **配置优先级**：命令行参数 > 环境变量 > 配置文件 > 代码默认值（`resolve_config_value()`）。
5. **所有 Provider 均支持同步重试**：`retry_with()` 以 3–30 秒随机退避重试 `max_retries + 1` 次。
6. **轨迹持续落盘**：每记录一次 LLM 交互或 Agent 步骤都会立即重写 JSON 文件，默认写入 `trajectories/trajectory_YYYYMMDD_HHMMSS.json`。
7. **MCP 目前仅实现 stdio 传输**：`url`（SSE/WebSocket）与 `http_url` 字段存在但会抛 `NotImplementedError`。
8. **Docker 模式下部分工具在容器外执行**：仅 `bash`、`str_replace_based_edit_tool`、`json_edit_tool` 被转发进容器，其余工具（如 `sequentialthinking`、`task_done`、MCP）仍在宿主本地执行。
