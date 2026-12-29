# 简历下钻洞察（Drill-down Insights）设计

> 配套主 SKILL：`SKILL.md`。本文件只定义"下钻"阶段的指标、信号、工作流和报告扩展；不重复 `extraction-schema.md` / `scoring-rubric.md` 的字段约束。

## 0. 背景与定位

现有 skill 的能力边界：

- **能做**：从简历文本抽取信号、计算总分、产出推荐语。
- **不能做**：验证简历里**指向外部世界的硬证据**——开源仓库、Demo、性能数字、声称的"全链路"是否在仓库里真实存在。

这导致某些简历（"个人开源 AI 全栈作品 4 套"）这种**为了面试突击提交的项目**能轻松拿到 `ai_application_experience` 加分。本设计新增"下钻"层，强制把这类硬证据拉到与简历文字同一张桌子上对账。

## 1. 触发条件与下钻数量上限

### 1.1 触发条件

模型在 `Step 2` 抽取 JSON 时，一旦发现以下任一模式，**必须**进入下钻流程（不能跳过）：

| 触发模式 | 证据形态 |
| --- | --- |
| 简历含 GitHub/Gitee/GitLab 仓库 URL | `https://github.com/...` `https://gitee.com/...` |
| 简历含 Demo 链接 | `http://...` `https://demo...` |
| 简历含具体业务数字 + 来源项目 | "100 张图由 15 天缩短为 3 小时" |
| 简历"个人作品"区含 2+ 项目且都属同一种叙事 | 4 个"AI 全栈"项目 |
| 候选人主业时间线与作品时间线重叠但密度不匹配 | 同期在职 996 还产出 4 个 100+ commit 仓库 |

不触发下钻的简历仍按原流程评分；下钻是**加强信号**，不是**必做项**。

### 1.2 只下钻"第一层"，最多 3 个

为了控制 agent token / 时间成本，**只下钻第一层**（即简历里直接列出的仓库 / Demo，不深挖子模块），并且一次**最多处理 3 个**链接。

当简历出现的可下钻链接 > 3 时，按以下 rerank 规则打分排序、取 top 3：

| 排序因子 | 权重 | 说明 |
| --- | ---: | --- |
| 简历中是否被强调（粗体 / 独立段落 / 自我评价引用） | 3 | 候选人最想让面试官看到的项目 |
| 距离 `target_role` 的语义相似度 | 2 | 与"AI 全栈"目标的契合度 |
| 出现顺序 | 1 | 越靠前越重要（简历写作惯例） |
| 是否带 Demo URL | 1 | 可双向验证（仓库 + 线上） |
| 仓龄 < 6 个月 | 1 | 突击概率高，更需要下钻 |

> 兜底规则：若 rerank 后仍有同分候选，**优先选简历中第一个出现的**。

## 2. 下钻指标体系

按"代码事实 - 行为信号 - 业务闭环"三段分类。每条都标注数据源和派生逻辑，agent loop 内只能用 `WebFetch` / `Bash(curl, jq, gh)` / `WebSearch` 完成。

### 2.1 代码事实（API 一次性拉取）

| 指标 | 数据源 | 派生/含义 |
| --- | --- | --- |
| `repo_age_days` | GitHub/Gitee API | 仓库从 `created_at` 到当下的天数 |
| `first_commit_at` | API | 第一次 commit 时间（注意与 `repo_age_days` 区分：有的仓库晚几周才首次提交） |
| `last_commit_at` | API | 最后一次 commit 时间 |
| `commit_count` | API | 总 commit 数 |
| `default_branch_size_loc` | API | 默认分支总行数（用 `languages` 端点粗估） |
| `file_count` | API | 仓库文件数 |
| `test_file_count` | 派生 | 匹配 `*test*` / `*.spec.*` / `__tests__/` 的文件数 |
| `readme_word_count` | `WebFetch` | README.md 字符数（去 markdown 标记后） |
| `star_count` / `fork_count` / `watcher_count` | API | 影响半径 |
| `external_contributor_count` | API | 非 owner 的贡献者数（去除自己） |
| `issue_open_count` / `pr_open_count` | API | 未关闭的 issue/PR 数 |
| `release_count` | API | 是否有 release 标签 |
| `ci_status` | API（GitHub Actions） | `.github/workflows/` 是否存在 + 最近运行结果 |
| `description_field` | API | 仓库自描述（很多 OSS 直接写"面试作品"） |

### 2.2 行为信号（commit 序列派生）

| 指标 | 派生逻辑 | 阈值参考 |
| --- | --- | --- |
| `burst_score` | 把 commit 按天聚合，找出最小连续时间窗覆盖 80% commit 的天数 / 总跨度天数 | > 0.6 = 高蓬蓬，> 0.8 = 面试突击强信号 |
| `weekday_offhour_ratio` | 工作日 22:00-08:00 + 周末 commit 占比 | 突击项目常见 > 0.6 |
| `single_commit_oversize_ratio` | 单 commit > 1000 行的 commit 数 / 总数 | AI Coding 一次性生成常见 > 0.3 |
| `ai_coauthor_ratio` | commit message 含 `Co-authored-by: Cursor\|Claude\|Copilot\|Trae\|Windsurf` 的比例 | 100% AI 协助 = 候选人**没有真正理解**代码 |
| `commit_msg_descriptiveness` | 平均 commit message 长度 + 是否含 `feat:/fix:/chore:` 等结构化前缀 | 突击项目常用 `update` / `init` / `feat: 完善` |
| `commit_msg_language_consistency` | 中英文混杂 / 全 emoji / 全是 `✨ feat: ...` 模板化 | |

### 2.3 业务闭环反向计算（关键创新点）

针对每个项目，把简历声称的能力逐条映射到**仓库内可观察的实现事实**。模型先用 `WebFetch` 拉取 `README.md` + 目录结构（`tree --depth=2` 或 API `contents`），再对照简历。

**映射模板**（以 lcarus-magic 为例）：

| 简历声称 | 仓库应当出现 | L0 全无 | L1 仅有 stub | L2 半成品 | L3 完整 |
| --- | --- | --- | --- | --- | --- |
| 基于 Coze 工作流 | `coze-sdk` / `workflow.json` | ❌ | TODO 注释 | 部分调用 | 完整工作流文件 |
| TTS 语音生成 | `cosyvoice` / `tts` 模块 | ❌ | stub 函数 | 调用 SDK 但无错误处理 | 完整模块 + 测试 |
| FFmpeg 视频合成 | `ffmpeg` 命令组装代码 | ❌ | 注释 | 调用但无异常分支 | 完整命令模板 + 输出 |
| OSS 存储 | `@alicloud/oss` 依赖 + 上传代码 | ❌ | 占位 | 有但缺重试 | 完整上传 + 进度回调 |
| 全链路 | 端到端脚本 / Dockerfile / 一键启动 | ❌ | README 提一句 | 有部分脚本 | Docker compose + README 完整步骤 |

**计算方式**：

```
闭环得分 = sum(L_i) / 4N   (N = 简历声称的子能力数)
```

- `>= 0.75`：业务闭环可信
- `0.5-0.75`：简历有水分，需追问
- `< 0.5`：夸大/造假，触发 `repo_claims_mismatch`

> **关键提醒**：业务闭环**不**等于"代码覆盖率"，而是"声称的关键能力是否在仓库里有非 stub 实现"。一个 README 写得天花乱坠但 `src/` 只有 `index.ts: console.log('hello')` 的仓库，闭环得分直接为 0。

## 3. 业务闭环"工作日 vs 突击"叠加分析

仅看仓库数据不够，必须**与候选人工作日叠加**：

- 候选人简历 `2025.08 - 2026.4` 在"焦点视界"全职做项目负责人，HRBP / 团队 leader / 协作后端
- 但同期 4 个开源仓库 burst_score = 0.9，单仓库 100+ commit
- **物理上不可能**有这么多时间同时维护 4 套 AI 全栈
- → 触发 `output_density_mismatch`（现有信号）+ 建议面试追问"工作期间如何同时产出 4 套全栈作品"

**叠加公式**：

```
work_overlap_commits = sum(commits in [job_start, job_end] for each repo)
work_overlap_density = work_overlap_commits / 总工作日
```

> 50 commits/工作日 是明显不合理的；同期维护 2 个传统项目的人再产出 50 commits/工作日 几乎可以判定突击。

## 4. 新增风险信号

需要在 `extraction-schema.md` 的 `risk_signals` 增加以下字段，并在 `scoring-rubric.md` + `score_resume.py` 同步加 penalty / cap：

| signal | 触发条件 | penalty | cap | 备注 |
| --- | --- | ---: | ---: | --- |
| `oss_interview_prep_burst` | `burst_score >= 0.8` 且 命中 1 个其他行为信号 | 0.55 | 5.5 | 强证据：蓬蓬式提交 |
| `repo_claims_mismatch` | 业务闭环得分 < 0.5 | 0.65 | 5.0 | 简历硬证据对不上 |
| `demo_dead_unverifiable` | 关键项目 demo URL HTTP != 200 且仓库无截图/录屏 | 0.35 | 6.5 | 弱信号，需叠加 |
| `commit_signature_ai_only` | `ai_coauthor_ratio >= 0.8` 且 `commit_msg_descriptiveness` 低 | 0.45 | 6.0 | 候选人**没有**真正理解代码 |
| `personal_project_inflation` | `personal_project_inflation` 已有 + 下钻证据 | 0.55 | 5.5 | 与现有 `personal_project_as_production` 区分：现有看简历文本，本信号看仓库外部证据 |
| `work_overlap_density_mismatch` | `work_overlap_density` 超过合理上限 | 0.45 | 6.0 | 物理上不可能的产出 |

> **设计原则**：新信号**不**完全替代现有 `poc_or_demo_inflation` / `personal_project_as_production` / `output_density_mismatch` / `tech_buzzword_stacking`。它们仍然从简历文本识别，新信号提供外部证据。两者**叠加**而非替代。

## 5. 工作流变化

### 原流程（SKILL.md）

```
1. 读简历 + JD
2. 抽 JSON（extraction-schema.md）
3. 公司性质核验（搜索）
4. 写 candidate-signals-*.json
5. 跑 score_resume.py
6. 输出报告
```

### 新流程

```
1. 读简历 + JD
2. 抽 JSON（extraction-schema.md）—— 同时识别可下钻项
3. **新增 3.5：开源 / Demo / 业务数字下钻**（本文件第 2-3 节）
4. 公司性质核验（搜索）
5. **新增 4.5：把下钻结果合并进 JSON**
   - 顶层加 `oss_drilldown_evidence` 字段
   - 更新相关 risk_signals
6. 写 candidate-signals-*.json
7. 跑 score_resume.py
8. 输出报告（含下钻小节）
```

### 5.1 下钻执行：agent 工具链为主

下钻**不**依赖额外的 Python 脚本，完全用 agent loop 自带能力：

| 用途 | 工具 | 说明 |
| --- | --- | --- |
| 拉仓库元数据 | `Bash(curl)` | `https://api.github.com/repos/{owner}/{repo}` 拿 JSON |
| 拉 commit 列表 | `Bash(curl + jq)` | `?per_page=100&page=N` 翻页，jq 抽 `sha/commit/author/stats` |
| 拉 README | `WebFetch` | `https://raw.githubusercontent.com/{owner}/{repo}/{branch}/README.md` |
| 探测 Demo | `Bash(curl -I --max-time 5)` | 状态码 + 响应体大小 |
| 检索仓库自描述 | `WebFetch` | 仓库主页 / `description` 字段 |
| 兜底 | `WebSearch` | 搜"<repo 名> 面试"看是否被标记为面试作品 |

> agent 工具对 Gitee / 自建 Gitlab 同样适用（API 形态不同但 curl 通用）；不要假定 GitHub 一定可访问。

### 5.2 下钻阶段的 agent 执行步骤

1. 解析简历里的所有 URL，过滤 rerank 出 top 3（见 §1.2）
2. **GitHub / Gitee 仓库**：
   - `curl https://api.github.com/repos/{owner}/{repo}` 拿元数据
   - `curl "https://api.github.com/repos/{owner}/{repo}/commits?per_page=100"` 拉 commit 列表
   - `WebFetch` 拉 README.md
3. **Demo URL**：`curl -I --max-time 5` 探测状态码
4. 算出第 2-3 节所有指标，落到 `oss_drilldown_evidence`
5. 联动更新 `risk_signals` 和 `notes`

> **不** clone 完整仓库——既慢又占上下文，API + WebFetch 足够。

## 6. 报告输出扩展

`score_resume.py` 输出 Markdown 报告时，在"主要风险证据"前插入新一节：

```markdown
## 开源 / 业务闭环下钻核验

### 仓库 <name> — ⚠️ 高度疑似面试突击
- 仓龄 X 天，commit 总数 Y，80% 集中在 5 天内（burst_score=0.92）
- 业务闭环得分 0.25/1.0，简历声称"完整 AI 视频生成全链路"，仓库实际仅有：
  - Coze 工作流：L1（仅 TODO 注释）
  - TTS 模块：L2（有 SDK 调用但无错误处理）
  - FFmpeg 视频合成：L0（全无实现）
  - OSS 存储：L2（依赖有但缺重试）
- Demo 链接 `http://...:3000` HTTP 状态：404
- AI 协助提交占比 100%，无 commit message 描述

### 仓库 <name> — ✅ 较为可信
- ...

### 工作时间线叠加
- 焦点视界 2025.08-2026.04 期间，4 个仓库合计 327 commit
- 平均 1.6 commit/工作日（含周末），但同期任职"项目负责人"维护传统项目
- 物理产出密度：medium-high，建议面试追问

## 主要风险证据
...
```

`--format json` 时新增顶层字段 `oss_drilldown_evidence` 数组，供外部系统消费。

## 7. 字段落地清单（避免丢东西）

| 现有文件 | 改动 |
| --- | --- |
| `SKILL.md` | 工作流新增 Step 3.5 / 4.5；输出报告结构加"下钻核验"小节；引用本文件 |
| `references/extraction-schema.md` | 顶层加 `oss_drilldown_evidence`；`risk_signals` 加 6 个新键；明确它们与现有信号**叠加**而非替代 |
| `references/scoring-rubric.md` | 加 6 个新信号的 penalty + cap；解释为何与现有 `poc_or_demo_inflation` 等共存 |
| `references/drilldown-insights.md`（本文件） | 操作手册 + 指标表 + 闭环映射模板 |
| `scripts/score_resume.py` | `RISK_PENALTIES` 和 `CAP_RULES` 同步加 6 个新键；`build_result` 输出加 `oss_drilldown_evidence` 字段；`format_markdown` 加新小节 |
| `examples/output-example.json` | 新增 `oss_drilldown_evidence` 示例 + `risk_signals` 含新键 |
| `examples/input-example.md` | 简历示例含 1 个开源项目，触发下钻 |
| `evals/evals.json` | 新增 1-2 个 eval case 覆盖"开源突击"和"demo 全死"两种模式 |

## 8. 实施优先级

**P0（必做，没这些不算下钻）**：
- `SKILL.md` 工作流 + 报告结构
- `extraction-schema.md` 加 `oss_drilldown_evidence` + 6 个新 risk_signals
- `scoring-rubric.md` + `score_resume.py` 加 penalty/cap

**P1（强烈建议，做了能闭环）**：
- `references/drilldown-insights.md`（本文件）
- `examples/output-example.json` 补一个含下钻的完整示例

**P2（可选）**：
- 抽出一个 `scripts/github_drilldown.py` 把第 2 节指标计算标准化，减少 agent 重复劳动
- `evals/evals.json` 增加自动评测用例

## 9. 与周文杰简历的预演

按本设计走一遍周文杰简历，预期产出：

- `oss_interview_prep_burst`：level 3（4 个仓库均 burst_score > 0.9）
- `repo_claims_mismatch`：level 3（lcarus-magic 闭环得分 < 0.4，简历声称"完整全链路"）
- `demo_dead_unverifiable`：level 2（lcarus-magic demo 404，无 backup）
- `commit_signature_ai_only`：level 2（高度疑似 AI 协助，commit message 模板化）
- `work_overlap_density_mismatch`：level 2（焦点视界 8 个月 + 4 个仓库 100+ commit）
- `personal_project_inflation`：level 3（4 个个人项目被并入"项目经历"式叙事）

→ 触发多个 cap（最低 5.0），**强烈不建议面试**。

> 现有 skill 在不跑下钻的情况下，**很可能**给周文杰 7.0+ 分并推荐面试——这正是本设计要堵的洞。

## 10. 边界与不做什么

- **不**替代公司核验：云瞳智算、焦点视界、博彦系公司的主营业务核验仍走原搜索流程
- **不**替代人工判断：下钻只提供**可量化的硬证据**，候选人如何在面试里讲故事仍由面试官决定
- **不**下载整个仓库：agent 走 API + WebFetch，**不** clone 完整仓库（既慢又占上下文）
- **不**评估代码风格 / 命名：超出"判断是否造假"的范围
- **不**对私有仓库下钻：能下钻的只有公开可访问的开源项目
- **不**为每次评分都跑下钻：只在触发条件命中时跑；纯内推、传统业务岗、纯前端岗可跳过
- **不**超过 3 个链接：rerank 后只下钻 top 3，剩下写进 notes 由面试官自行判断

## 11. 附：常用下钻 curl 模板

agent 在 Step 3.5 可直接复用，节省 prompt 时间。

```bash
# GitHub 仓库元数据
curl -sS "https://api.github.com/repos/{owner}/{repo}" | jq '{created_at, updated_at, pushed_at, stargazers_count, forks_count, open_issues_count, default_branch, description, size}'

# GitHub commit 列表（最近 100 条）
curl -sS "https://api.github.com/repos/{owner}/{repo}/commits?per_page=100&page=1" | jq '.[] | {sha: .sha[:7], msg: .commit.message, date: .commit.author.date, author: .commit.author.name, additions: .stats.additions, deletions: .stats.deletions}'

# Gitee 仓库元数据
curl -sS "https://gitee.com/api/v5/repos/{owner}/{repo}" | jq '{created_at, updated_at, pushed_at, stargazers_count, forks_count, open_issues_count, size, description}'

# Gitee commit 列表
curl -sS "https://gitee.com/api/v5/repos/{owner}/{repo}/commits?per_page=100&page=1" | jq '.[] | {sha: .sha[:7], msg: .commit.message, date: .commit.author.date}'

# 探测 Demo
curl -sS -I --max-time 5 "http://demo-url/" | head -1

# 拉 README
curl -sS "https://raw.githubusercontent.com/{owner}/{repo}/{default_branch}/README.md"
```

> 上述命令在 agent loop 内**默认无认证**，遵守 GitHub 60 req/h 匿名限流；下钻 3 个仓库一般不会触发限流，**不要**为下钻去申请 token。
