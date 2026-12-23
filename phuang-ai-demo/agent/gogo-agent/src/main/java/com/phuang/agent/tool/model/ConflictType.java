package com.phuang.agent.tool.model;

/**
 * 行程冲突类型
 */
public enum ConflictType {

    /** 时间重叠且同城: 重复提交 */
    TIME_OVERLAP_SAME_CITY,

    /** 时间重叠且跨城: 物理不可能同时身处两地 */
    TIME_OVERLAP_DIFF_CITY,

    /** 同日跨城衔接时间不足 */
    TRANSIT_TOO_TIGHT,

    /** 相邻日跨城路径断裂 / 衔接不足 */
    DISCONNECTED_ROUTE
}
