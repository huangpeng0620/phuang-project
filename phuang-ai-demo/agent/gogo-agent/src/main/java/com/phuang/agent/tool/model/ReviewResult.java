package com.phuang.agent.tool.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 单个审核处理器（客观校验器或主观评估器）的结构化输出
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class ReviewResult {

    /** 处理器标识：objective / experience / resilience / preference / arbitrator */
    private String source;

    /** 综合判定：pass / warning / fail */
    private String verdict;

    /** 发现的问题列表（自然语言） */
    private List<String> issues;

    /** 改进建议列表（自然语言，必须是可执行的具体动作） */
    private List<String> suggestions;

    /** 处理器特有的详细信息（各评估器自由填充） */
    private Map<String, Object> details;

    public ReviewResult(String source, String verdict, List<String> issues, List<String> suggestions) {
        this.source = source;
        this.verdict = verdict;
        this.issues = issues;
        this.suggestions = suggestions;
    }

    /**
     * 快捷工厂方法：无 details 的 ReviewResult
     */
    public static ReviewResult of(String source, String verdict,
                                  List<String> issues, List<String> suggestions) {
        return new ReviewResult(source, verdict, issues, suggestions);
    }

    /**
     * 快捷工厂方法：带 details 的 ReviewResult
     */
    public static ReviewResult of(String source, String verdict,
                                  List<String> issues, List<String> suggestions,
                                  Map<String, Object> details) {
        return new ReviewResult(source, verdict, issues, suggestions, details);
    }
}
