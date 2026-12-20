package com.phuang.agent.tool.model;

import com.alibaba.fastjson2.annotation.JSONField;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单条行程冲突明细
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ConflictItem {

    /** 冲突类型 */
    @JSONField(name = "type")
    private ConflictType type;

    /** 严重等级：HIGH / MEDIUM / LOW */
    @JSONField(name = "severity")
    private ConflictSeverity severity;

    /** 冲突的已有差旅单 ID */
    @JSONField(name = "order_id")
    private String orderId;

    /** 已有差旅单的简要描述（出发→到达 + 日期） */
    @JSONField(name = "order_summary")
    private String orderSummary;

    /** 人类可读的冲突原因 */
    @JSONField(name = "description")
    private String description;

    /** 调整建议（自动生成） */
    @JSONField(name = "suggestion")
    private String suggestion;
}
