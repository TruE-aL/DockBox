# 02 · 整体架构与执行流程

## 2.1 分层架构

```mermaid
flowchart TB
    subgraph Entry["入口层"]
        CLI["cli.py<br/>Click 命令 / 交互循环"]
    end

    subgraph AgentLayer["Agent 层"]
        AgentFacade["Agent 门面<br/>装配 & run()"]
        BaseAgent["BaseAgent<br/>主循环 / 工具调用 / 反思"]
        TraeAgent["TraeAgent<br/>系统提示词 / 完成判定 / Patch"]
        Basics["agent_basics<br/>AgentStep / AgentExecution / 状态"]
    end

    subgraph ToolLayer["工具层"]
        ToolBase["Tool / ToolExecutor<br/>Schema / 串行并行执行"]
        BuiltinTools["内置工具<br/>bash / edit / json_edit / sequentialthinking / task_done / ckg"]
        MCPTool["MCPTool + MCPClient"]
        DockerExec["DockerToolExecutor + DockerManager"]
    end

    subgraph LLMLayer["LLM 客户端层"]
        LLMClient["LLMClient 分发器"]
        Providers["OpenAI / Anthropic / Azure / OpenRouter /<br/>Doubao / Ollama / Google"]
        Retry["retry_with 重试"]
    end

    subgraph Support["支撑层"]
        Config["Config / ModelConfig / ServerConfig<br/>YAML + Legacy JSON"]
        Console["CLIConsole<br/>Simple / Rich + Lakeview"]
        Trajectory["TrajectoryRecorder"]
        Prompt["System Prompt"]
    end

    subgraph Aux["辅助"]
        Eval["evaluation/<br/>Benchmark & Selector"]
    end

    CLI --> Config
    CLI --> AgentFacade
    CLI --> Console
    AgentFacade --> BaseAgent
    AgentFacade --> Trajectory
    BaseAgent --> TraeAgent
    BaseAgent --> Basics
    BaseAgent --> LLMClient
    BaseAgent --> ToolBase
    BaseAgent --> Console
    BaseAgent --> DockerExec
    TraeAgent --> Prompt
    ToolBase --> BuiltinTools
    ToolBase --> MCPTool
    BuiltinTools --> DockerExec
    LLMClient --> Providers
    Providers --> Retry
    Providers --> Trajectory
    Console --> Trajectory
    Console --> Support
    Eval -.直接复用.-> Config
    Eval -.直接复用.-> LLMClient
```

### 依赖方向约束（源码中的实际 import 关系）

- `cli.py` 依赖 `agent`、`utils.cli`、`utils.config` 与 `tools`（仅 `tools` 子命令展示注册表）。
- `agent/*` 依赖 `tools/*`、`utils.config`、`utils.llm_clients`、`utils.cli`、`utils.trajectory_recorder`。
- `tools/*` 依赖 `tools.base`，不依赖 `agent`（`docker_tool_executor` 依赖 `agent.docker_manager`，形成单点耦合）。
- `utils/llm_clients/*` 依赖 `tools.base`（`Tool`、`ToolCall`、`ToolResult`）与 `utils.config`；这是「客户端层 → 工具层」的反向引用，仅用于类型与 schema 生成。
- `evaluation/` 通过 `from trae_agent...` 复用核心包，独立运行。

## 2.2 核心对象关系

```mermaid
classDiagram
    class Agent {
        +AgentType agent_type
        +TraeAgent agent
        +AgentConfig agent_config
        +TrajectoryRecorder trajectory_recorder
        +run(task, extra_args, tool_names)
    }
    class BaseAgent {
        <<abstract>>
        +LLMClient _llm_client
        +list~Tool~ _tools
        +ToolExecutor|DockerToolExecutor _tool_caller
        +new_task(task, extra_args, tool_names)*
        +execute_task() AgentExecution
        +_run_llm_step()
        +_tool_call_handler()
        +reflect_on_result()
        +llm_indicates_task_completed()
    }
    class TraeAgent {
        +str project_path
        +str must_patch
        +str|None patch_path
        +list~MCPClient~ mcp_clients
        +new_task()
        +execute_task()
        +get_git_diff()
        +remove_patches_to_tests()
        +initialise_mcp()
    }
    class LLMClient {
        +LLMProvider provider
        +BaseLLMClient client
        +chat(messages, model_config, tools, reuse_history)
    }
    class ToolExecutor {
        +execute_tool_call(call)
        +parallel_tool_call(calls)
        +sequential_tool_call(calls)
    }
    class DockerToolExecutor {
        +sequential_tool_call(calls)
        +parallel_tool_call(calls)
    }
    class CLIConsole {
        <<abstract>>
        +start()
        +update_status(step, execution)
        +print_task_details(details)
        +get_task_input()
    }
    class TrajectoryRecorder {
        +start_recording()
        +record_llm_interaction()
        +record_agent_step()
        +finalize_recording()
        +save_trajectory()
    }

    Agent --> BaseAgent : 持有 TraeAgent
    BaseAgent <|-- TraeAgent
    BaseAgent --> LLMClient
    BaseAgent --> ToolExecutor
    BaseAgent --> CLIConsole
    Agent --> TrajectoryRecorder
    LLMClient "." --> TrajectoryRecorder : 可选设置
    DockerToolExecutor --> ToolExecutor : 包装原执行器
```

## 2.3 一次任务的执行时序

```mermaid
sequenceDiagram
    autonumber
    participant CLI as cli.py
    participant Facade as Agent
    participant Ag as TraeAgent (BaseAgent)
    participant LLM as LLMClient / Provider
    participant Tool as ToolExecutor
    participant Console as CLIConsole
    participant Rec as TrajectoryRecorder

    CLI->>CLI: Config.create + resolve_config_values
    CLI->>Facade: Agent(config, console, docker...)
    Facade->>Rec: 创建/绑定 TrajectoryRecorder
    Facade->>Ag: 构造 TraeAgent（创建 LLMClient 与 Tools）
    Ag->>LLM: set_trajectory_recorder(rec)

    CLI->>Facade: asyncio.run(agent.run(task, task_args))
    Facade->>Ag: new_task(task, extra_args, tool_names)
    Ag->>Rec: start_recording(...)
    Facade->>Ag: initialise_mcp()（若配置了 allow_mcp_servers）
    Facade->>Console: print_task_details(...)
    Facade->>Console: create_task(console.start())

    loop step_number = 1..max_steps
        Ag->>Console: update_status(step=THINKING)
        Ag->>LLM: chat(messages, model_config, tools)
        LLM->>Rec: record_llm_interaction(...)
        LLM-->>Ag: LLMResponse
        Ag->>Ag: _update_llm_usage()
        alt 响应含 task_done
            Ag->>Ag: _is_task_completed()（must_patch 校验）
            Ag->>Ag: state=COMPLETED, success=True, 返回
        else 普通响应 / 工具调用
            alt 无 tool_calls
                Ag->>Ag: 追加「任务未完成」用户消息
            else 有 tool_calls
                Ag->>Console: update_status(CALLING_TOOL)
                Ag->>Tool: parallel / sequential_tool_call(calls)
                Tool-->>Ag: ToolResult 列表
                Ag->>Ag: 生成 user 消息（tool_result）
                Ag->>Ag: reflect_on_result()（TraeAgent 禁用）
            end
            Ag->>Rec: record_agent_step(...)
            Ag->>Console: update_status(step=COMPLETED)
        end
    end

    Ag->>Ag: 关闭工具 / 清理 MCP / 停容器（可选）
    Ag-->>Facade: AgentExecution
    Facade->>Console: await console_task
    Facade-->>CLI: AgentExecution
```

> 说明：上图中 `record_llm_interaction` 由各 Provider 客户端在执行 `chat()` 时调用（前提是绑定了 `trajectory_recorder`）；`record_agent_step` 在 `BaseAgent._finalize_step()` 中调用。

## 2.4 消息流与对话历史机制（重要）

Agent 主循环与 LLM 客户端之间采用「**增量消息 + 客户端内部历史**」模式：

1. `TraeAgent.new_task()` 构造两条初始消息：`system`（系统提示词）+ `user`（项目路径 + 问题描述），存入 `_initial_messages`。
2. `BaseAgent.execute_task()` 以 `messages = self._initial_messages` 起步。
3. 每轮 `_run_llm_step()` 调用 `self._llm_client.chat(messages, self._model_config, self._tools)`，其中 `reuse_history` 默认 `True`：
   - Provider 客户端把传入消息解析后追加到自身 `message_history`；
   - 在收到响应后，再把 assistant 内容 / tool_calls 追加进 `message_history`。
4. `_run_llm_step()` 返回的 `messages` 只是**下一轮需要追加的新消息**：
   - 工具执行结果：`LLMMessage(role="user", tool_result=...)`；
   - 反思（若启用）：`LLMMessage(role="assistant", content=reflection)`；
   - 无工具调用：`LLMMessage(role="user", content="It seems that you have not completed the task.")`；
   - `task_done` 但 patch 不满足要求：`LLMMessage(role="user", content=self.task_incomplete_message())`。
5. 因此 Agent 侧的 `messages` 变量始终是「增量列表」，完整上下文保存在 Provider 客户端的 `message_history` 中。`set_chat_history()`（各客户端均实现）用于显式替换历史，但主循环未调用。

```text
Agent 每轮传入:  [delta messages]
                      │ 解析（parse_messages）
                      ▼
Provider.message_history = message_history + parsed(delta)
                      │
                      ▼
调用模型 → 响应 → 把 assistant 输出/工具调用追加到 message_history
```

## 2.5 工具调用 Schema 适配

`Tool.get_input_schema()`（`trae_agent/tools/base.py:127-175`）按 Provider 生成 JSON Schema：

| 特性 | `model_provider == "openai"` | 其他 Provider |
|---|---|---|
| 参数 required 列表 | **全部参数**都加入 `required` | 仅 `required=True` 的参数 |
| 可选参数表示 | 类型改为 `[type, "null"]`（nullable） | 保持原类型 |
| 嵌套对象 | `additionalProperties: false` | 不追加 |
| 顶层 | `additionalProperties: false` | 不追加 |
| enum / items | 原样输出 | 原样输出 |

这解释了为什么 `BashTool.get_parameters()` 里 `restart` 参数的 `required` 取值依赖 `self.model_provider == "openai"`。

## 2.6 状态模型

Agent 与步骤两级状态（`trae_agent/agent/agent_basics.py`）：

```mermaid
stateDiagram-v2
    state AgentState {
        [*] --> IDLE
        IDLE --> RUNNING
        RUNNING --> COMPLETED
        RUNNING --> ERROR
    }
    state AgentStepState {
        [*] --> THINKING
        THINKING --> CALLING_TOOL : 存在 tool_calls
        CALLING_TOOL --> REFLECTING : 存在失败结果且 reflect_on_result 返回内容
        THINKING --> COMPLETED : task_done / 无工具
        CALLING_TOOL --> COMPLETED : _finalize_step
        REFLECTING --> COMPLETED : _finalize_step
        THINKING --> ERROR : 异常
    }
```

> 注意：`BaseAgent._finalize_step()` 会无条件把 `step.state` 设为 `COMPLETED`（即使此前处于 `REFLECTING`；异常分支在调用 `_finalize_step()` 前设置了 `ERROR`，但随后同样被覆盖为 `COMPLETED`，错误信息仍保留在 `step.error`）。阅读时以 `step.error` 与 `execution.agent_state` 判断失败更可靠。

## 2.7 配置到运行的装配链路

```text
trae_config.yaml
   ├── model_providers ──► ModelProvider(api_key, provider, base_url, api_version)
   ├── models ───────────► ModelConfig(model, model_provider, temperature/top_p/top_k, max_retries, ...)
   ├── lakeview ─────────► LakeviewConfig(model)
   ├── mcp_servers ──────► dict[str, MCPServerConfig]
   ├── allow_mcp_servers ► list[str]
   └── agents.trae_agent ► TraeAgentConfig(max_steps, tools, enable_lakeview, model)
                                │
CLI 参数 / 环境变量 ──resolve_config_values──► 覆盖 provider / model / base_url / api_key / max_steps
                                │
                                ▼
                         Agent / TraeAgent / LLMClient / Tools / Console
```

## 2.8 扩展点一览（源码中预留或可自然扩展的位置）

| 扩展目标 | 方式 | 关键位置 |
|---|---|---|
| 新增工具 | 继承 `Tool`，实现 `get_name/get_description/get_parameters/execute`，在 `tools_registry` 注册 | `trae_agent/tools/__init__.py:27-34` |
| 新增 Agent 类型 | 继承 `BaseAgent`，在 `AgentType` 枚举与 `Agent.__init__` 的 `match` 中分支 | `agent/agent.py:10-49` |
| 新增 LLM Provider | 实现 `BaseLLMClient`（或复用 `OpenAICompatibleClient` + `ProviderConfig`），在 `LLMProvider` 与 `LLMClient.__init__` 中分支 | `utils/llm_clients/llm_client.py:15-62` |
| 新增 Console | 继承 `CLIConsole`，在 `ConsoleType` 与 `ConsoleFactory` 注册 | `utils/cli/console_factory.py` |
| 自定义完成判定 / 反思 | 覆写 `TraeAgent` 的 `llm_indicates_task_completed`、`_is_task_completed`、`reflect_on_result`、`task_incomplete_message` | `agent/trae_agent.py:228-249` |
| 接入外部工具生态 | 通过 MCP 配置 stdio server，自动发现并包装为 `MCPTool` | `utils/mcp_client.py`、`tools/mcp_tool.py` |
| 新评测基准 | 在 `evaluation/utils.py` 的 `BENCHMARK_CONFIG` 添加 `BenchmarkConfig` | `evaluation/utils.py:181-276` |
