# 抽取 JSON Schema

模型必须先按此结构抽取候选人信号，再交给 `scripts/score_resume.py` 计算分数。

## 顶层结构

```json
{
  "candidate_profile": {},
  "timeline_events": [],
  "dimension_scores": {},
  "positive_signals": {},
  "risk_signals": {},
  "oss_drilldown_evidence": [],
  "recommended_questions": [],
  "notes": []
}
```

> `oss_drilldown_evidence` 是下钻层新增字段：当简历含开源仓库 / Demo / 业务数字时，模型在 `Step 3.5`（见 SKILL.md 工作流）跑完下钻后填入；为空数组表示该简历未触发下钻或 rerank 后无可下钻项。具体结构见本文档末尾"下钻证据结构"。

## 完整示例

```json
{
  "candidate_profile": {
    "name": "候选人",
    "target_role": "资深后端开发工程师",
    "total_years": 5,
    "primary_languages": ["Go", "Java"],
    "recent_company_type": "startup",
    "delivery_model": "first_party_product",
    "education_signal": "985_211",
    "jd_summary": "懂 Golang 的资深开发工程师，偏 AI 应用和复杂业务系统"
  },
  "timeline_events": [
    {
      "type": "education",
      "organization": "某 211 大学",
      "title": "计算机科学与技术本科",
      "start_year": 2015,
      "start_month": 9,
      "end_year": 2019,
      "end_month": 7,
      "is_current": false,
      "evidence": "2015.09-2019.07，某 211 大学，计算机科学与技术，本科"
    },
    {
      "type": "work",
      "organization": "某电商公司",
      "title": "后端工程师",
      "start_year": 2019,
      "start_month": 7,
      "end_year": 2021,
      "end_month": 6,
      "is_current": false,
      "evidence": "2019.07-2021.06，某电商公司，后端工程师"
    },
    {
      "type": "work",
      "organization": "某 AI 创业公司",
      "title": "高级后端工程师",
      "start_year": 2021,
      "start_month": 7,
      "end_year": null,
      "end_month": null,
      "is_current": true,
      "evidence": "2021.07-至今，某 AI 创业公司，高级后端工程师"
    }
  ],
  "dimension_scores": {
    "ai_application_and_tooling": {
      "level": 2,
      "evidence": ["参与 RAG 客服系统落地", "使用 Cursor 辅助重构服务"]
    },
    "engineering_fundamentals": {
      "level": 2,
      "evidence": ["系统设计经验丰富", "独立负责订单服务架构设计与部署"]
    },
    "business_system_experience": {
      "level": 2,
      "evidence": ["负责支付回调与对账链路"]
    },
    "complexity_and_ownership": {
      "level": 2,
      "evidence": ["独立负责订单中心重构"]
    },
    "resume_credibility": {
      "level": 2,
      "evidence": ["时间线完整，项目与岗位对应"]
    },
    "startup_fit": {
      "level": 1,
      "evidence": ["有创业公司经历，但最近两段工作较短"]
    }
  },
  "positive_signals": {
    "top_company_or_school": {"level": 1, "evidence": ["本科 211"]},
    "good_experience_length": {"level": 2, "evidence": ["5 年后端开发经验"]},
    "ai_application_experience": {"level": 2, "evidence": ["RAG 客服系统"]},
    "complex_business_system": {"level": 2, "evidence": ["支付和订单系统"]},
    "ai_coding_and_tool_proficiency": {"level": 2, "evidence": ["熟练使用 Cursor 辅助开发，提升交付效率"]},
    "curiosity": {"level": 1, "evidence": ["主动尝试 Agent 工作流"]}
  },
  "risk_signals": {
    "typos_or_format_noise": {"level": 0, "evidence": []},
    "work_project_mismatch": {"level": 0, "evidence": []},
    "jd_mismatch": {"level": 0, "evidence": [], "note": "开发语言不匹配不计入 jd_mismatch"},
    "frequent_short_tenure": {"level": 0, "evidence": []},
    "exaggeration_risk": {"level": 0, "evidence": []},
    "tech_history_mismatch": {"level": 0, "evidence": []},
    "middleware_only_experience": {"level": 0, "evidence": []},
    "outsourcing_or_vendor_project": {"level": 0, "evidence": []},
    "consecutive_recent_outsourcing": {"level": 0, "evidence": [], "note": "最近连续两份工作都是外包/供应商/驻场时 level=3，直接 0 分"},
    "career_switch_risk": {"level": 0, "evidence": []},
    "recent_big_tech_low_intent": {"level": 0, "evidence": []},
    "poc_or_demo_inflation": {"level": 0, "evidence": []},
    "personal_project_as_production": {"level": 0, "evidence": []},
    "output_density_mismatch": {"level": 0, "evidence": []},
    "tech_buzzword_stacking": {"level": 0, "evidence": []},
    "oss_interview_prep_burst": {"level": 0, "evidence": []},
    "repo_claims_mismatch": {"level": 0, "evidence": []},
    "demo_dead_unverifiable": {"level": 0, "evidence": []},
    "commit_signature_ai_only": {"level": 0, "evidence": []},
    "personal_project_inflation": {"level": 0, "evidence": []},
    "work_overlap_density_mismatch": {"level": 0, "evidence": []}
  },
  "oss_drilldown_evidence": [
    {
      "repo": "owner/repo",
      "platform": "github",
      "url": "https://github.com/owner/repo",
      "drilldown_status": "completed",
      "repo_age_days": 120,
      "first_commit_at": "2025-09-01T10:00:00Z",
      "last_commit_at": "2025-12-30T08:00:00Z",
      "commit_count": 87,
      "burst_score": 0.92,
      "ai_coauthor_ratio": 0.85,
      "single_commit_oversize_ratio": 0.4,
      "weekday_offhour_ratio": 0.65,
      "star_count": 3,
      "fork_count": 0,
      "external_contributor_count": 0,
      "issue_open_count": 0,
      "pr_open_count": 0,
      "release_count": 0,
      "has_ci": false,
      "demo_url_status": "404",
      "closed_loop_score": 0.25,
      "claim_evidence": [
        {"claim": "完整 AI 视频生成全链路", "level": 0, "evidence": "仓库 src/ 仅有 index.ts 与 README，无 ffmpeg / cosyvoice / coze 模块代码"}
      ],
      "verdict": "interview_prep_burst",
      "work_overlap_commits": 78,
      "work_overlap_density_per_workday": 0.6,
      "evidence": ["<用于风险信号 evidence 的一行摘要>"]
    }
  ],
  "recommended_questions": [
    "请展开最近一个 AI 应用项目的真实上线范围、指标和你的具体贡献。",
    "[设计] 请讲解一个你做过的系统设计决策，为什么这样设计，踩过什么坑？",
    "[抽象] 给你一个复杂业务场景，你会怎么抽象出核心模型和接口？",
    "[沟通] 请用非技术人员能听懂的方式讲解你最近做的一个技术方案。"
  ],
  "notes": [
    "JD 信息较粗略，已按创业型资深后端默认画像评估。"
  ]
}
```

## 字段约束

- `level` 必须是 `0`、`1`、`2`、`3`。
- `level > 0` 时，`evidence` 必须至少包含一条简历原文或接近原文的证据。
- 不允许输出最终分数；分数由脚本计算。
- `recent_company_type` 可选值：`big_tech`、`startup`、`traditional`、`outsourcing_vendor`、`unknown`。
- `delivery_model` 可选值：`first_party_product`、`outsourcing_vendor`、`staff_augmentation`、`consulting_project`、`unknown`。
- `education_signal` 可选值：`top_school`、`985_211`、`normal`、`unknown`。
- `timeline_events` 必须覆盖简历中明确写出的求学和工作经历；只抽取原文存在的经历，不要脑补备考、待业或自由职业。
- `timeline_events[].type` 可选值：`education`、`work`。
- `timeline_events` 的年月字段使用整数；原文缺少月份时填 `null`，不要猜测月份。
- 当前仍在进行的经历：`is_current` 填 `true`，`end_year` 和 `end_month` 填 `null`。
- 模型不要在 `risk_signals` 中输出 `unexplained_timeline_gap`；脚本会基于 `timeline_events` 计算 `>=3` 个月的求学/工作空白，并生成该风险证据。该风险只展示，不参与扣分、封顶或风险等级计算。

## 下钻证据结构（`oss_drilldown_evidence`）

下钻层字段，仅在 SKILL.md 工作流 `Step 3.5` 触发时填入。数组每个元素对应一个被下钻的仓库（最多 3 个）。

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `repo` | string | ✓ | `owner/repo` 形态 |
| `platform` | string | ✓ | `github` / `gitee` / `gitlab` |
| `url` | string | ✓ | 简历原文出现的 URL |
| `drilldown_status` | string | ✓ | `completed` / `partial` / `failed` / `skipped` |
| `repo_age_days` | int | ✓ | 仓库从创建到当下的天数 |
| `first_commit_at` / `last_commit_at` | string | - | ISO 8601 时间；可获取则填 |
| `commit_count` | int | - | 抽样估算或精确 |
| `burst_score` | float | - | 0-1，0.6 起高蓬蓬，0.8 起疑似面试突击 |
| `ai_coauthor_ratio` | float | - | 0-1，含 `Co-authored-by: Cursor/Claude/Copilot/Trae/Windsurf` 的 commit 比例 |
| `single_commit_oversize_ratio` | float | - | 0-1，单 commit > 1000 行的 commit 占比 |
| `weekday_offhour_ratio` | float | - | 0-1，工作日 22:00-08:00 + 周末 commit 占比 |
| `star_count` / `fork_count` / `issue_open_count` / `pr_open_count` / `release_count` | int | - | API 拉取 |
| `external_contributor_count` | int | - | 排除 owner 后的贡献者数 |
| `has_ci` | bool | - | `.github/workflows/` 是否存在 |
| `demo_url_status` | string | - | `200` / `404` / `timeout` / `n/a` |
| `closed_loop_score` | float | - | 0-1，简历声称能力 L0-L3 映射后的归一化得分 |
| `claim_evidence` | array | ✓ | 每条 `{"claim", "level", "evidence"}` |
| `verdict` | string | ✓ | `credible` / `shrunk` / `interview_prep_burst` / `dead_demo` / `inconclusive` |
| `work_overlap_commits` | int | - | 与最近工作 timeline 重叠期间的 commit 数 |
| `work_overlap_density_per_workday` | float | - | 重叠 commit / 工作日 |
| `evidence` | array | ✓ | 用于风险信号 `risk_signals[*].evidence` 的一行摘要列表 |

`verdict` 取值说明：
- `credible`：闭环得分 ≥ 0.75 且 burst_score < 0.6
- `shrunk`：闭环得分 0.5-0.75 或轻度 burst
- `interview_prep_burst`：burst_score ≥ 0.8 或闭环得分 < 0.5
- `dead_demo`：demo_url_status ∈ {`404`, `timeout`} 且无 backup
- `inconclusive`：API 失败、仓库私有、404 等无法判定

## 维度含义

- `ai_application_and_tooling`：AI 应用落地与 AI 编程工具适配，权重最高。候选人不一定要有 AI 应用开发经验，熟练使用 Cursor、Claude Code、Trae、Windsurf 等任意 AI IDE 进行日常开发也算有效证据（可计 level 1-2）。
- `engineering_fundamentals`：工程基础能力，包括系统设计、API 设计、部署运维、性能优化、CI/CD、全栈工程能力。不限开发语言。
- `business_system_experience`：真实业务系统经验，而非纯基础设施经验。
- `complexity_and_ownership`：复杂问题处理能力与 owner 意识。
- `resume_credibility`：履历可信度、时间线、表达质量。
- `startup_fit`：稳定性、创业公司节奏、动机与自驱。

## 风险信号含义

- `typos_or_format_noise`：错别字多、格式混乱、表达粗糙。
- `work_project_mismatch`：工作经历与项目经历时间、职责、技术栈对不上；或公司主营 / 规模 / 行业与项目复杂度明显不匹配。
- `jd_mismatch`：与 JD 核心业务方向明显不匹配。注意：开发语言不匹配不计入此风险。
- `frequent_short_tenure`：多段短工作经历且缺少合理解释。
- `exaggeration_risk`：成果、指标、职责明显夸大或前后矛盾（兜底信号，与下列新信号并存时各自计分）。
- `tech_history_mismatch`：候选人经历（职位职称、工作内容）或项目中所用技术（如 LangGraph, MinerU, GRPO, MCP 等）的起止时间与该技术行业发布、成熟事实里程碑明显不匹配或穿越。
- `middleware_only_experience`：项目主要是基础组件、中间件、平台治理，缺少业务系统。
- `outsourcing_or_vendor_project`：外包、驻场、人力供应商、乙方交付，或以供应商身份承接大厂/客户项目但简历包装成一方业务经历。
- `consecutive_recent_outsourcing`：最近连续两份工作都是外包/供应商/驻场。当模型判定最近两份工作均为外包/供应商/驻场时，设 level=3；脚本会将分数封顶为 0，直接不通过。
- `career_switch_risk`：真实跨行业转开发的年限风险，不包括技术栈迁移。
- `recent_big_tech_low_intent`：最近一份为大厂，可能对创业公司意向弱或预期不匹配。
- `poc_or_demo_inflation`：PoC / Demo / 预研 / 验证类项目被描述成「生产落地」，或仅有离线指标被说成业务效果。识别关键词见 SKILL.md 风险模式一节。
- `personal_project_as_production`：个人学习 / 探索项目被写成公司级项目。识别要点：nano/mini 命名、团队规模为 0、用「N 项测试全绿」作 KPI、无业务方 / 用户、和主业无关。
- `output_density_mismatch`：单位时间内单人 / 一带一产出超出合理物理极限（同时维护传统系统 + 多个高复杂度 AI 系统），或简历自述「AI Coding 辅助」但无架构深度。
- `tech_buzzword_stacking`：技术名词堆砌，每个概念只有一句话，没有 trade-off 与踩坑；A/B/C/D 全列上但说不清取舍。
- `oss_interview_prep_burst`（**下钻层**）：开源仓库呈现蓬蓬式提交（`burst_score >= 0.8`）+ 至少 1 个其他行为信号（`ai_coauthor_ratio >= 0.8` / `single_commit_oversize_ratio >= 0.3` / `weekday_offhour_ratio >= 0.6`）。**与**现有 `poc_or_demo_inflation` 文本识别**叠加**生效。
- `repo_claims_mismatch`（**下钻层**）：业务闭环反向计算得分 < 0.5——简历声称的多个关键能力在仓库里找不到非 stub 实现。**与**现有 `personal_project_as_production` 文本识别**叠加**生效。
- `demo_dead_unverifiable`（**下钻层**）：简历列出的关键 Demo URL HTTP 状态 ∈ {`404`, `timeout`}，且仓库无 screenshot / recording / 本地启动文档 backup。
- `commit_signature_ai_only`（**下钻层**）：`ai_coauthor_ratio >= 0.8` + commit message 平均长度低于 30 字符或全模板化（"update" / "fix" / "完善"），说明候选人**没有真正理解**自己提交的代码。
- `personal_project_inflation`（**下钻层**）：2+ 个个人开源项目被并入"项目经历"叙事，且下钻发现 `closed_loop_score < 0.6`——与现有 `personal_project_as_production` 区分：现有看简历文本，本信号看仓库外部证据。
- `work_overlap_density_mismatch`（**下钻层**）：候选人最近工作 timeline 期间，多个下钻仓库累计 `work_overlap_density_per_workday` ≥ 0.3（每天 0.3 个 commit），物理上不可能的产出。与现有 `output_density_mismatch` 区分：现有看简历项目密度，本信号看 commit 与工作日的精确交叉。

## 脚本派生风险信号

- `unexplained_timeline_gap`：求学和工作经历之间存在 `>=3` 个月未说明空白；例如 2023 年 7 月毕业，2024 年 9 月入读硕士，中间约 14 个月未说明。该信号用于面试追问，不参与扣分。

## 外包/供应商项目识别

不要只看公司名，要把“任职公司、项目客户、项目描述、职责边界”关联起来判断：

- 明显供应商公司：中科软、人瑞、软通动力、中软国际、文思海辉、博彦科技、法本信息、诚迈科技、佰钧成、润和软件、东软等。
- 隐性供应商模式：任职公司叫“xx 信息科技 / xx 软件 / xx 数字技术 / xx 咨询”，但项目长期是阿里、百度、腾讯、字节、京东、银行、运营商等客户项目。
- 公司画像信号：公司公开定位是 IT 运维、系统集成、售后服务、技术支持、人力外包、驻场服务、第三方交付、客户成功实施，或大集团旗下服务子公司向第三方 IT 外包转型。例如某硬件厂商旗下售后服务子公司，业务从原厂售后延伸到企业 IT 运维、系统集成和第三方技术外包。
- 简历表达模式：工作经历公司不是大厂，但项目名写“阿里 xxx”“腾讯 xxx”“百度 xxx”；职责多为按客户需求开发、驻场、交付、实施、二开、接口对接、报表/后台 CRUD。
- 最近两份工作强制核验：除非任职公司明显是一方业务公司或持牌主体，例如阿里、腾讯、字节、美团、拼多多、快手、B 站、银行总行/持牌金融机构等，否则必须用搜索工具核验公司性质。
- 联网核验关键词：搜索“公司名 外包 / IT 服务 / 系统集成 / 驻场 / 技术服务 / 官网”等关键词；搜索结论写入 `notes`，不要只凭记忆放过。
- 风险分级：`level 1` 为弱外包迹象；`level 2` 为公司或项目模式明显；`level 3` 为多段外包/驻场，且把客户项目包装成一方核心业务或 owner 职责。
- 外包经历不等于能力差，但会降低对一方业务 ownership、产品判断、复杂业务闭环和创业公司自驱的置信度；如果证据不足，降低 level 并放入面试追问。
