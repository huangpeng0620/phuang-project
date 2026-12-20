package com.phuang.agent.tool.model;

import com.alibaba.fastjson2.annotation.JSONField;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 行程冲突检查报告
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ConflictReport {

    /** 是否有任何冲突（severity 任意级别均算） */
    @JSONField(name = "has_conflict")
    private boolean hasConflict;

    /** 冲突总数 */
    @JSONField(name = "total_conflicts")
    private int totalConflicts;

    /** 冲突明细列表（按严重等级降序） */
    @JSONField(name = "conflicts")
    private List<ConflictItem> conflicts = new ArrayList<>();

    /** 一句话摘要，便于 LLM 在长对话中保留关键信息 */
    @JSONField(name = "summary")
    private String summary;
}
