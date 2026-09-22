# 智能体真流式输出（SSE）+ Markdown 显示优化

## Summary

借鉴 `C:\Users\29602\Desktop\aichat` 模板（FastAPI SSE 流式 + 自适应打字机 + marked 自定义渲染），将本项目 AI 智能体从「一次性返回 + 前端伪打字机」升级为**真流式**：

- 后端：DeepSeek `stream:true` 逐 delta 转发，新增 SSE 端点（SseEmitter），帧协议照搬模板：`thought` / `message` / `done`
- Web 前端：fetch + getReader 手写 SSE 解析（模板同款 async generator），自适应打字机替换固定速率打字机
- **范围一期只做店主端 + 服务员端 Web 抽屉**（全链路打通验证后，小程序二期接入）
- Markdown：代码块语言角标 + code-block-wrapper（模板样式），流式期间增量渲染

## Current State Analysis（调研确认）

- `DeepSeekChatClient.chat()`（106行）：OkHttp 同步调用，`response_format=json_object`，**未传 stream**，20s callTimeout
- `BiAgentOrchestrator.run()`：while 轮次循环（max 8 轮），每轮 `chatClient.chat()` 拿整段 JSON → 解析 thought/tool/arguments → 执行工具 → thoughtSteps 构建点 L126/L139/L147-152；最终 narrative 在 reply_directly 分支 L134-143；返回 `OwnerCopilotChatResponse{steps,widgets,deepLinks,lineage}`
- `WaiterAgentOrchestrator.run()`：同构但无 thoughtSteps，异常在 run 内 catch 返回降级 response（L153-172）
- Controller：`/api/owner/copilot/chat`、`/api/waiter/copilot/command` 返回 `Result<T>`；**全仓无 SseEmitter 先例**；Servlet MVC（非 webflux）
- STOMP `/ws` 已有，但前端抽屉是纯 HTTP 调用 → **选 SSE 端点**（与模板协议一一对应，请求即流）
- 前端 axios（baseURL `/api`，token 从 Pinia auth store）；`startTypewriter` 为固定 24ms/2-3 字符（Owner L492 / Waiter L358）
- 小程序无 enableChunked → 二期
- 服务器 Nginx `/api/` 无 `proxy_buffering off` → **不改则线上退化为伪流式**
- 测试全部直调 service/orchestrator 旧签名 → **旧签名保留即零测试改动**

### 关键设计决策（两级流式粒度）

**风险点1的解法**：DeepSeek 强制 JSON mode 下，FC 循环「每一轮」的输出是 `{thought,tool,arguments}` 整段 JSON，不能边收边推（半截 JSON 无法解析）。因此：

- **轮次 thought 帧**：每轮 JSON 解析成功后**整帧**推送（event: thought）——用户实时看到「正在调用 query_sales_aggregation…」逐步出现
- **最终 narrative 逐字流式**：reply_directly 的 narrative 改为单独一次**非 JSON 约束**的流式调用？——否。narrative 也是 JSON 字段，无法单独流式。
  **最终方案**：reply_directly 轮收到完整 JSON 后，将其 narrative 字段**在服务端以本地速率模拟逐字推送**（event: message，约 20ms/2字符，服务端推送）？——这也退化成伪流式。
  
  **正解**：接受「narrative 在一轮内完成」的现实，**流式的收益点是思维链逐步实时化**（现在前端是收完全部再 350ms/步「演」点亮；改造后每轮真实工具执行完立刻推帧，轮间隔 2-20s，用户看着智能体真实工作）。narrative 保持整帧 `message` 到达后，前端用**自适应打字机**平滑播出（数据已在本地，动画跟手不卡顿）。
  
  即：**后端帧协议 = thought（每轮一帧，真实实时） + message（narrative 整帧） + done（携带 widgets/deepLinks/intent 等完整 payload）**；前端打字机仍是本地动画但换成自适应版。这比模板的单轮 chat 场景（真正逐 token）少了 token 级流式，但受 JSON mode 架构约束，是正确取舍。

## Proposed Changes

### 后端（3 个文件修改 + 0 新文件）

1. **`DeepSeekChatClient.java`**：不改（每轮仍同步 chat()，JSON mode 保留）。流式发生在 orchestrator 轮与轮之间。

2. **`BiAgentOrchestrator.java`**：
   - 新增函数式接口内部类 `StreamListener { void onThought(ThoughtStepVO step); void onMessage(String narrative); void onComplete(OwnerCopilotChatResponse resp); void onError(String msg); }`
   - `run(request)` 保持签名不变，内部委托 `run(request, null)`
   - `run(request, StreamListener listener)`：每轮 `steps.add(stepVO(...))` 后 `if (listener != null) listener.onThought(step)`；reply_directly 后 `listener.onMessage(narrative)`；末尾 `listener.onComplete(resp)`；catch 内 `listener.onError(...)`（替代静默降级 response）
3. **`WaiterAgentOrchestrator.java`**：同上（thought 从每轮 `turn.path("thought")` + 工具名构造 step）

4. **新建 `CopilotStreamController.java`**（controller 包）：
   - `POST /api/owner/copilot/chat/stream` → `SseEmitter`（timeout 180_000），`@PreAuthorize OWNER/ADMIN` 同现有
   - `POST /api/waiter/copilot/command/stream` → `SseEmitter`
   - 内部：`executor.submit(() -> orchestrator.run(req, listener桥接到 emitter.send(SseEmitter.event().name("thought").data(json))))`；name 取 `thought/message/done/error`；JSON 序列化用 ObjectMapper；onError 推 error 帧后 complete
   - 注意：POST body 读完再开 emitter（Spring MVC POST+SSE 可行）；鉴权走现有 JWT filter（Authorization header，fetch 方案兼容）

### Web 前端（3 个文件修改）

5. **`src/api/index.js`**：新增 `export async function* streamCopilotSSE(url, body)` —— fetch（baseURL + Pinia token 同现有拦截器逻辑），getReader + TextDecoder + buffer 按行解析 `event:`/`data:`，yield `{type, content}`，`data:"[DONE]"` 终止；非 ok 时读 JSON 抛错（复刻模板 api.stream L51-100）

6. **`OwnerCopilotDrawer.vue`**：
   - `sendMessage` 改：先 push 空消息占位（含 thoughtSteps 数组）；`for await (const chunk of streamCopilotSSE(...))` —— `thought` 帧直接 push 进该消息 thoughtSteps 并触发点亮动画类；`message` 帧启动**自适应打字机**；`done` 帧落地 widgets/deepLinks/conversationId；`error` 帧显示降级文案
   - 新增 `createAdaptiveTypewriter`（抄模板：16ms tick，缓冲 ≤8→2字 / >20→4 / >50→8 / >100→全吐，flush()）
   - 删除旧 `startTypewriter` 固定版（旧 `startStepReveal` 的 350ms 定时点亮保留给降级路径/历史消息，新流式路径收到即推即亮）
   - 保留非流式 `sendOwnerCopilotChat` 作为 fetch 流式异常时的 fallback（catch 里降级调旧接口）

7. **`WaiterCopilotDrawer.vue`**：同 6（无 widgets，done 帧含 intent/actionType/suggestions；新增简版思维链展示区——每帧 thought 显示「已执行：换桌工具」单行徽标）

### Markdown 显示优化（含在 6/7 内）

8. `src/utils/markdown.js`：renderer 定制代码块 → `<div class="code-block-wrapper"><span class="code-lang">js</span><pre>...`（抄模板 useMarkdown L16-22）；两抽屉 `.md-body` 样式补 `.code-block-wrapper`（相对定位圆角容器）与 `.code-lang`（右上角语言角标）

### 运维（服务器一次性）

9. Nginx `/etc/nginx/sites-enabled/food.hynu.site` 的 `location /api/` 增补：`proxy_buffering off; proxy_cache off; proxy_read_timeout 300s; proxy_http_version 1.1;`（SSE 必需，否则帧被攒到结束一次性发）

## 范围外（明确不做）

- 小程序流式（enableChunked）→ 二期
- 顾客端 dining Copilot → 二期
- DeepSeek narrative token 级流式（受 JSON mode 架构约束，见上方决策）
- 旧非流式端点保留不动（小程序/测试/降级路径都在用）

## Assumptions & Decisions

| 决策 | 理由 |
|---|---|
| SSE 而非 STOMP 推流 | 请求即流、与模板帧协议一一对应、前端无需引入 STOMP 客户端 |
| thought 整帧 / narrative 本地打字机 | JSON mode 下每轮输出必须整段解析（风险1的取舍）；真实收益=思维链实时化（轮间 2-20s 真实等待可见） |
| 新增 stream 端点保留旧端点 | 测试零改动、小程序兼容、流式异常降级有退路 |
| SseEmitter timeout 180s | FC 8轮×20s 最坏 160s < 180s；Nginx read_timeout 300s 兜底 |
| fetch 而非 EventSource | POST body + Authorization header 必需（模板同款） |

## Verification

1. 后端单测：新增 `CopilotStreamControllerTest`（MockMvc asyncDispatch 或直接 service 层断言 listener 回调序：N×thought → message → done）；`mvn test` 全绿（旧 855 用例零改动）
2. 本地起后端，curl -N POST stream 端点观察帧序（thought 多帧间隔到达，最后 done 携带 widgets）
3. 前端 `npm run lint && npm run build`；本地连后端实测：思维链逐条实时亮起（非 350ms 演示节奏）、narrative 自适应打字机、代码块语言角标渲染
4. 部署服务器 + 改 Nginx + reload；线上 curl -N 验证帧未被缓冲（逐帧到达）；浏览器实测全链路
5. 提交推送 xt（git 身份 starflowerH，精确 add）
