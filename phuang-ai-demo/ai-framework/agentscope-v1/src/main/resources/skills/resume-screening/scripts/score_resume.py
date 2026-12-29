#!/usr/bin/env python3
"""Score a structured resume screening JSON."""

from __future__ import annotations

import argparse
import json
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Any


DIMENSION_WEIGHTS = {
    "ai_application_and_tooling": 3.5,
    "engineering_fundamentals": 1.0,
    "business_system_experience": 2.0,
    "complexity_and_ownership": 1.5,
    "resume_credibility": 1.0,
    "startup_fit": 1.0,
}

POSITIVE_BONUSES = {
    "top_company_or_school": 0.15,
    "good_experience_length": 0.15,
    "ai_application_experience": 0.20,
    "complex_business_system": 0.20,
    "ai_coding_and_tool_proficiency": 0.20,
    "curiosity": 0.10,
}

RISK_PENALTIES = {
    "typos_or_format_noise": 0.25,
    "work_project_mismatch": 0.55,
    "jd_mismatch": 0.65,
    "frequent_short_tenure": 0.45,
    "exaggeration_risk": 0.75,
    "tech_history_mismatch": 0.65,
    "middleware_only_experience": 0.55,
    "outsourcing_or_vendor_project": 0.50,
    "consecutive_recent_outsourcing": 0.0,
    "career_switch_risk": 0.45,
    "recent_big_tech_low_intent": 0.25,
    "poc_or_demo_inflation": 0.55,
    "personal_project_as_production": 0.65,
    "output_density_mismatch": 0.45,
    "tech_buzzword_stacking": 0.35,
    "oss_interview_prep_burst": 0.55,
    "repo_claims_mismatch": 0.65,
    "demo_dead_unverifiable": 0.35,
    "commit_signature_ai_only": 0.45,
    "personal_project_inflation": 0.55,
    "work_overlap_density_mismatch": 0.45,
}

NON_SCORING_RISK_SIGNALS = {
    "unexplained_timeline_gap": "时间线空白只用于面试追问，不参与扣分",
}

CAP_RULES = {
    "exaggeration_risk": (3, 4.0, "明显造假或严重夸大"),
    "poc_or_demo_inflation": (
        3,
        5.5,
        "多个 AI 类项目为 PoC / Demo 而非生产落地",
    ),
    "personal_project_as_production": (
        3,
        5.0,
        "个人学习或探索项目被写成公司级业绩",
    ),
    "output_density_mismatch": (
        3,
        6.0,
        "单人 / 一带一产出明显超出物理极限",
    ),
    "tech_buzzword_stacking": (
        3,
        6.5,
        "大量技术名词堆砌且无 trade-off 与踩坑",
    ),
    "tech_history_mismatch_lvl2": (
        2,
        5.5,
        "候选人经历与技术发展历史事实不匹配",
    ),
    "tech_history_mismatch_lvl3": (
        3,
        5.0,
        "候选人经历与技术发展历史事实严重不匹配",
    ),
    "jd_mismatch": (3, 5.5, "与 JD 核心业务方向完全不匹配"),
    "middleware_only_experience": (
        3,
        6.5,
        "没有真实业务系统经验，只有组件或中间件",
    ),
    "outsourcing_or_vendor_project": (
        3,
        7.0,
        "多段外包、驻场或供应商项目，缺少一方业务 ownership",
    ),
    "consecutive_recent_outsourcing": (
        3,
        0.0,
        "最近连续两份工作都是外包/供应商/驻场，直接不通过",
    ),
    "frequent_short_tenure": (3, 6.5, "多段短经历且原因不清"),
    "work_project_mismatch": (
        3,
        5.5,
        "简历时间线或项目归属严重对不上",
    ),
    "typos_or_format_noise": (
        3,
        6.0,
        "简历质量极差、错别字多或表达混乱",
    ),
    # 下钻层 cap，与现有文本层 cap 叠加生效（脚本只取最低）
    "oss_interview_prep_burst": (
        3,
        5.5,
        "开源仓库呈蓬蓬式提交，疑似面试突击",
    ),
    "repo_claims_mismatch": (
        3,
        5.0,
        "业务闭环反向计算得分过低，简历硬证据对不上",
    ),
    "demo_dead_unverifiable": (
        3,
        6.5,
        "关键项目 Demo 全死且无 backup",
    ),
    "commit_signature_ai_only": (
        3,
        6.0,
        "100% AI 协助提交且 commit message 模板化",
    ),
    "personal_project_inflation": (
        3,
        5.5,
        "2+ 个个人开源项目被并入项目经历叙事",
    ),
    "work_overlap_density_mismatch": (
        3,
        6.0,
        "工作时间线叠加 commit 物理密度不可能",
    ),
}


@dataclass(frozen=True)
class CapResult:
    score_cap: float
    reasons: list[str]


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Score structured resume screening signals."
    )
    parser.add_argument(
        "--input",
        required=True,
        help="Path to candidate signal JSON produced by the model.",
    )
    parser.add_argument(
        "--format",
        choices=("json", "markdown"),
        default="markdown",
        help="Output format.",
    )
    return parser.parse_args()


def load_json(path: Path) -> dict[str, Any]:
    try:
        with path.open("r", encoding="utf-8") as input_file:
            data = json.load(input_file)
    except FileNotFoundError as exc:
        raise ValueError(f"Input file does not exist: {path}") from exc
    except json.JSONDecodeError as exc:
        raise ValueError(f"Input file is not valid JSON: {exc}") from exc

    if not isinstance(data, dict):
        raise ValueError("Input JSON root must be an object.")
    return data


def signal_level(signals: dict[str, Any], key: str) -> int:
    value = signals.get(key, {})
    if not isinstance(value, dict):
        return 0

    raw_level = value.get("level", 0)
    if isinstance(raw_level, bool):
        return int(raw_level)
    if not isinstance(raw_level, int):
        return 0
    return max(0, min(3, raw_level))


def signal_evidence(signals: dict[str, Any], key: str) -> list[str]:
    value = signals.get(key, {})
    if not isinstance(value, dict):
        return []

    evidence = value.get("evidence", [])
    if not isinstance(evidence, list):
        return []
    return [str(item) for item in evidence if str(item).strip()]


def month_index(year: Any, month: Any) -> int | None:
    if isinstance(year, bool) or isinstance(month, bool):
        return None
    if not isinstance(year, int) or not isinstance(month, int):
        return None
    if month < 1 or month > 12:
        return None
    return year * 12 + month


def event_label(event: dict[str, Any]) -> str:
    organization = str(event.get("organization") or "未知组织").strip()
    title = str(event.get("title") or "").strip()
    if title:
        return f"{organization}（{title}）"
    return organization


def event_interval(event: Any) -> dict[str, Any] | None:
    if not isinstance(event, dict):
        return None

    start = month_index(event.get("start_year"), event.get("start_month"))
    if start is None:
        return None

    if event.get("is_current") is True:
        end = sys.maxsize
    else:
        end = month_index(event.get("end_year"), event.get("end_month"))
    if end is None or end < start:
        return None

    return {
        "start": start,
        "end": end,
        "label": event_label(event),
    }


def format_gap_duration(months: int) -> str:
    years, remainder = divmod(months, 12)
    if years and remainder:
        return f"{years} 年 {remainder} 个月"
    if years:
        return f"{years} 年"
    return f"{remainder} 个月"


def timeline_gap_level(max_gap_months: int) -> int:
    if max_gap_months >= 12:
        return 3
    if max_gap_months >= 6:
        return 2
    if max_gap_months >= 3:
        return 1
    return 0


def collect_timeline_gap_risk(data: dict[str, Any]) -> dict[str, Any] | None:
    events = data.get("timeline_events", [])
    if not isinstance(events, list):
        return None

    intervals = []
    for event in events:
        interval = event_interval(event)
        if interval is not None:
            intervals.append(interval)
    if len(intervals) < 2:
        return None

    intervals.sort(key=lambda item: (item["start"], item["end"]))
    previous = intervals[0]
    evidence = []
    max_gap_months = 0
    for current in intervals[1:]:
        gap_months = current["start"] - previous["end"]
        if gap_months >= 3:
            max_gap_months = max(max_gap_months, gap_months)
            duration = format_gap_duration(gap_months)
            evidence.append(
                f"{previous['label']}结束到{current['label']}开始之间"
                f"约 {duration}未说明"
            )

        if current["end"] > previous["end"]:
            previous = current

    if not evidence:
        return None

    return {
        "level": timeline_gap_level(max_gap_months),
        "evidence": evidence,
    }


def merge_timeline_gap_risk(
    risk_signals: dict[str, Any],
    data: dict[str, Any],
) -> dict[str, Any]:
    timeline_gap_risk = collect_timeline_gap_risk(data)
    if timeline_gap_risk is None:
        return risk_signals

    merged = dict(risk_signals)
    existing = merged.get("unexplained_timeline_gap", {})
    existing_level = signal_level(merged, "unexplained_timeline_gap")
    existing_evidence = []
    if isinstance(existing, dict):
        existing_evidence = signal_evidence(merged, "unexplained_timeline_gap")

    merged["unexplained_timeline_gap"] = {
        "level": max(existing_level, int(timeline_gap_risk["level"])),
        "evidence": existing_evidence + list(timeline_gap_risk["evidence"]),
    }
    return merged


def score_dimensions(data: dict[str, Any]) -> tuple[float, list[dict[str, Any]]]:
    dimensions = data.get("dimension_scores", {})
    if not isinstance(dimensions, dict):
        dimensions = {}

    score = 0.0
    breakdown = []
    for key, weight in DIMENSION_WEIGHTS.items():
        level = signal_level(dimensions, key)
        points = round(weight * level / 3, 2)
        score += points
        breakdown.append(
            {
                "key": key,
                "level": level,
                "weight": weight,
                "points": points,
                "evidence": signal_evidence(dimensions, key),
            }
        )
    return score, breakdown


def score_positive_bonus(signals: dict[str, Any]) -> tuple[float, list[str]]:
    bonus = 0.0
    reasons = []
    for key, unit_bonus in POSITIVE_BONUSES.items():
        level = signal_level(signals, key)
        if level == 0:
            continue

        points = unit_bonus * level
        bonus += points
        reasons.append(f"{key}: +{points:.2f}")

    return min(0.8, bonus), reasons


def score_risk_penalty(signals: dict[str, Any]) -> tuple[float, list[str]]:
    penalty = 0.0
    reasons = []
    for key, unit_penalty in RISK_PENALTIES.items():
        level = signal_level(signals, key)
        if level == 0:
            continue

        points = unit_penalty * level
        penalty += points
        reasons.append(f"{key}: -{points:.2f}")

    return penalty, reasons


def apply_caps(
    score: float,
    risk_signals: dict[str, Any],
    oss_drilldown_evidence: list[dict[str, Any]],
) -> tuple[float, CapResult]:
    score_cap = 10.0
    reasons = []

    # 1. 静态扣分封顶规则
    for key, (threshold, cap, reason) in CAP_RULES.items():
        sig_key = key
        if key.startswith("tech_history_mismatch_lvl"):
            sig_key = "tech_history_mismatch"
        
        level = signal_level(risk_signals, sig_key)
        if level >= threshold and cap < score_cap:
            score_cap = cap
            reasons = [reason]
        elif level >= threshold and cap == score_cap:
            reasons.append(reason)

    # 2. 动态/复合下钻封顶规则
    # 2.1 2+ 个下钻仓库属于面试突击（verdict = interview_prep_burst）或闭环得分过低（closed_loop_score < 0.3） -> 封顶 4.5
    burst_or_low_score_count = 0
    for repo in oss_drilldown_evidence:
        if not isinstance(repo, dict):
            continue
        verdict = repo.get("verdict")
        closed_loop = repo.get("closed_loop_score")
        
        is_burst = verdict == "interview_prep_burst"
        is_low_score = False
        if isinstance(closed_loop, (int, float)) and closed_loop < 0.3:
            is_low_score = True
            
        if is_burst or is_low_score:
            burst_or_low_score_count += 1

    if burst_or_low_score_count >= 2:
        comp_cap = 4.5
        comp_reason = "2+ 个下钻仓库属于面试突击或业务闭环得分极低"
        if comp_cap < score_cap:
            score_cap = comp_cap
            reasons = [comp_reason]
        elif comp_cap == score_cap:
            reasons.append(comp_reason)

    # 2.2 关键项目 Demo 全死（demo_url_status ∈ {404, timeout} 或 verdict = dead_demo）+ 闭环得分 < 0.5 -> 封顶 5.0
    has_dead_demo_low_score = False
    for repo in oss_drilldown_evidence:
        if not isinstance(repo, dict):
            continue
        verdict = repo.get("verdict")
        closed_loop = repo.get("closed_loop_score")
        demo_status = str(repo.get("demo_url_status") or "").strip()
        
        is_dead = verdict == "dead_demo" or demo_status in ("404", "timeout")
        is_low_score = False
        if isinstance(closed_loop, (int, float)) and closed_loop < 0.5:
            is_low_score = True
            
        if is_dead and is_low_score:
            has_dead_demo_low_score = True
            break

    if has_dead_demo_low_score:
        comp_cap = 5.0
        comp_reason = "关键项目 Demo 全死且业务闭环得分低"
        if comp_cap < score_cap:
            score_cap = comp_cap
            reasons = [comp_reason]
        elif comp_cap == score_cap:
            reasons.append(comp_reason)

    return min(score, score_cap), CapResult(score_cap=score_cap, reasons=reasons)


def recommendation(score: float) -> str:
    if score >= 8:
        return "强烈推荐面试"
    if score >= 7:
        return "推荐面试"
    if score >= 6:
        return "谨慎面试"
    return "不建议"


def risk_level(score: float, penalty: float, cap_result: CapResult) -> str:
    if cap_result.score_cap <= 5.5 or penalty >= 2.5 or score < 6:
        return "high"
    if cap_result.score_cap <= 6.5 or penalty >= 1.2 or score < 7:
        return "medium"
    return "low"


def collect_evidence(signals: dict[str, Any]) -> list[dict[str, Any]]:
    evidence_items = []
    for key, value in signals.items():
        if not isinstance(value, dict):
            continue
        level = signal_level(signals, key)
        if level == 0:
            continue
        evidence_items.append(
            {
                "key": key,
                "level": level,
                "evidence": signal_evidence(signals, key),
                "scoring": key not in NON_SCORING_RISK_SIGNALS,
            }
        )
    return evidence_items


def build_result(data: dict[str, Any]) -> dict[str, Any]:
    positive_signals = data.get("positive_signals", {})
    risk_signals = data.get("risk_signals", {})
    if not isinstance(positive_signals, dict):
        positive_signals = {}
    if not isinstance(risk_signals, dict):
        risk_signals = {}
    risk_signals = merge_timeline_gap_risk(risk_signals, data)

    dimension_score, dimension_breakdown = score_dimensions(data)
    bonus, bonus_reasons = score_positive_bonus(positive_signals)
    penalty, penalty_reasons = score_risk_penalty(risk_signals)

    raw_score = dimension_score + bonus - penalty
    bounded_score = max(0.0, min(10.0, raw_score))

    oss_drilldown_evidence = data.get("oss_drilldown_evidence", [])
    if not isinstance(oss_drilldown_evidence, list):
        oss_drilldown_evidence = []

    capped_score, cap_result = apply_caps(
        bounded_score, risk_signals, oss_drilldown_evidence
    )
    final_score = round(max(0.0, min(10.0, capped_score)), 1)

    return {
        "score": final_score,
        "recommendation": recommendation(final_score),
        "risk_level": risk_level(final_score, penalty, cap_result),
        "raw_score": round(raw_score, 2),
        "dimension_score": round(dimension_score, 2),
        "positive_bonus": round(bonus, 2),
        "risk_penalty": round(penalty, 2),
        "cap": {
            "applied": bool(cap_result.reasons),
            "score_cap": cap_result.score_cap,
            "reasons": cap_result.reasons,
        },
        "dimension_breakdown": dimension_breakdown,
        "positive_evidence": collect_evidence(positive_signals),
        "risk_evidence": collect_evidence(risk_signals),
        "oss_drilldown_evidence": oss_drilldown_evidence,
        "recommended_questions": data.get("recommended_questions", []),
        "notes": data.get("notes", []),
        "candidate_profile": data.get("candidate_profile", {}),
        "calculation_notes": {
            "positive_bonus_reasons": bonus_reasons,
            "risk_penalty_reasons": penalty_reasons,
        },
    }


def format_markdown(result: dict[str, Any]) -> str:
    profile = result.get("candidate_profile", {})
    if not isinstance(profile, dict):
        profile = {}

    lines = [
        "## 简历初筛结论",
        "",
        f"- 总分：{result['score']:.1f} / 10",
        f"- 结论：{result['recommendation']}",
        f"- 风险等级：{result['risk_level']}",
        f"- 原始分：{result['raw_score']:.2f}",
    ]

    if profile.get("target_role"):
        lines.append(f"- 目标岗位：{profile['target_role']}")
    if result["cap"]["applied"]:
        reasons = "；".join(result["cap"]["reasons"])
        lines.append(f"- 封顶原因：{reasons}")

    lines.extend([
        "",
        "## 推荐语",
        "",
        "[模型根据初筛结果补充的 2-4 句核心判定语，请在此处填写]",
    ])

    lines.extend(["", "## 维度得分", ""])
    for item in result["dimension_breakdown"]:
        lines.append(
            f"- {item['key']}：level {item['level']}，"
            f"{item['points']:.2f} / {item['weight']:.2f}"
        )

    lines.extend(["", "## 主要加分证据", ""])
    append_evidence(lines, result["positive_evidence"])

    lines.extend(["", "## 主要风险证据", ""])
    append_evidence(lines, result["risk_evidence"])

    # 下钻核验小节：仅在 oss_drilldown_evidence 非空时输出
    drilldown = result.get("oss_drilldown_evidence", [])
    if drilldown:
        lines.extend(["", "## 开源 / 业务闭环下钻核验", ""])
        for repo in drilldown:
            if not isinstance(repo, dict):
                continue
            verdict = repo.get("verdict", "inconclusive")
            label_map = {
                "credible": "✅ 可信",
                "shrunk": "⚠️ 缩水",
                "interview_prep_burst": "❌ 高度疑似面试突击",
                "dead_demo": "❌ Demo 全死",
                "inconclusive": "❓ 无法判定",
            }
            label = label_map.get(verdict, f"❓ {verdict}")
            lines.append(f"### 仓库 {repo.get('repo', 'unknown')} — {label}")
            lines.append(f"- 平台：{repo.get('platform', '?')}；URL：{repo.get('url', '?')}")
            lines.append(f"- 状态：{repo.get('drilldown_status', '?')}")
            metrics = [
                f"仓龄 {repo.get('repo_age_days', '?')} 天",
                f"commit {repo.get('commit_count', '?')}",
                f"burst_score={repo.get('burst_score', '?')}",
                f"AI 协助占比={repo.get('ai_coauthor_ratio', '?')}",
                f"单 commit 超大行占比={repo.get('single_commit_oversize_ratio', '?')}",
                f"工作日外时段占比={repo.get('weekday_offhour_ratio', '?')}",
            ]
            lines.append(f"- 关键指标：{'; '.join(metrics)}")
            lines.append(
                f"- 影响力：star={repo.get('star_count', '?')}, "
                f"fork={repo.get('fork_count', '?')}, "
                f"外部贡献者={repo.get('external_contributor_count', '?')}, "
                f"open issue={repo.get('issue_open_count', '?')}, "
                f"open PR={repo.get('pr_open_count', '?')}, "
                f"CI={repo.get('has_ci', '?')}"
            )
            lines.append(f"- Demo 状态：{repo.get('demo_url_status', 'n/a')}")
            lines.append(
                f"- 业务闭环得分：{repo.get('closed_loop_score', '?')}"
            )
            claim_evidence = repo.get("claim_evidence", [])
            if isinstance(claim_evidence, list) and claim_evidence:
                lines.append("- 业务闭环映射：")
                for claim in claim_evidence:
                    if not isinstance(claim, dict):
                        continue
                    lines.append(
                        f"  - L{claim.get('level', '?')} | {claim.get('claim', '?')} | {claim.get('evidence', '?')}"
                    )
            overlap = repo.get("work_overlap_density_per_workday")
            if overlap is not None:
                lines.append(
                    f"- 工作日叠加：{repo.get('work_overlap_commits', '?')} commit "
                    f"/ 工作日 密度 {overlap}"
                )
            for line_text in repo.get("evidence", []):
                lines.append(f"- 摘要：{line_text}")
            lines.append("")

    questions = result.get("recommended_questions", [])
    if questions:
        lines.extend(["", "## 面试追问", ""])
        for question in questions:
            lines.append(f"- {question}")

    notes = result.get("notes", [])
    if notes:
        lines.extend(["", "## 备注", ""])
        for note in notes:
            lines.append(f"- {note}")

    return "\n".join(lines).strip() + "\n"


def append_evidence(lines: list[str], items: list[dict[str, Any]]) -> None:
    if not items:
        lines.append("- 无明显证据")
        return

    for item in items:
        evidence = item.get("evidence") or ["未提供具体证据"]
        joined_evidence = "；".join(str(text) for text in evidence)
        suffix = "" if item.get("scoring", True) else "，不参与扣分"
        lines.append(
            f"- {item['key']}（level {item['level']}{suffix}）："
            f"{joined_evidence}"
        )


def main() -> int:
    args = parse_args()
    try:
        data = load_json(Path(args.input))
        result = build_result(data)
    except ValueError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1

    if args.format == "json":
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        print(format_markdown(result), end="")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
