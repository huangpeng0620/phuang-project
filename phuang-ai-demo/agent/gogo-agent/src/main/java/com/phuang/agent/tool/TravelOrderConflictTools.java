package com.phuang.agent.tool;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 行程冲突检测工具集。
 *
 * <p>提供 {@code check_travel_order_conflicts} 工具，覆盖两类检查：</p>
 * <ol>
 *   <li><b>同一员工时间重叠</b>：检测日期范围重叠的差旅单，区分同城（重复提交，LOW）和跨城（物理不可能，HIGH）。</li>
 *   <li><b>跨城市交通衔接合理性</b>：检测相邻差旅单之间的城市衔接，分为"同日衔接时间不足"（MEDIUM/HIGH）和"路径断裂"（MEDIUM）。</li>
 * </ol>
 *
 * <p>该工具为"建议"性质——是否真的阻断提交由 MasterAgent / LLM 决定；
 * ItineraryManageAgent 仍可在告知用户冲突后由用户确认后继续提交。</p>
 */
@Slf4j
@Component
public class TravelOrderConflictTools {
}
