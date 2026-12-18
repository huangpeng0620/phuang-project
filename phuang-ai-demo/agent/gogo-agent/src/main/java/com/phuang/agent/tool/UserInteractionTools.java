package com.phuang.agent.tool;

import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import io.agentscope.core.tool.ToolSuspendException;

import java.util.List;
import java.util.Map;

/**
 * HITL 交互工具
 */
public class UserInteractionTools {

    public static final String TOOL_NAME = "ask_user";

    /**
     * 此方法始终抛出 {@link ToolSuspendException} 以暂停智能体,框架会将其转换为一个待处理的 {@code ToolResultBlock}，并带有
     * {@code GenerateReason.TOOL_SUSPENDED},从而允许前端提取该工具的输入参数并渲染相应的 UI 组件
     *
     * @param question    展示给用户的问题，例如「你打算从哪个城市出发？」
     * @param uiType 决定控件类型: text 自由输入、select 单选、multi_select 多选、confirm 是/否、form 多字段表单、date 日期选择、number 数字输入等,省略时前端按 text 渲染
     * @param options 单选或多选的选项列表，直接传字符串数组，例如 ["北京", "上海", "杭州"]
     * @param fields form 的字段定义列表。name 是提交结果里的键，label 是显示名称，type 决定控件，可选 text、number、date、select、textarea。还可以配置 required、placeholder、下拉的 options，以及输入框的 min、max、step。
     * @param defaultValue 输入框的预填值。工具说明要求传字符串，例如 "500"。当前前端只在 text、date、number 中使用它，给 select 传这个字段不会预选选项
     * @param allowOther 设为 true 时，单选或多选会多一个「其他」选项。用户选中后可以自己填写，提交的是填写的内容
     * @return
     */
    @Tool(
            name = TOOL_NAME,
            description = """ 
                    Ask the user for clarification or additional information when the request is
                    ambiguous or missing required details. Choose the appropriate ui_type:
                    'text' for free-form input, 'select' for choosing one from a list
                    (provide options), 'multi_select' for choosing multiple from a list,
                    'confirm' for yes/no questions, 'form' for collecting multiple fields
                    at once (provide fields), 'date' for date selection, 'number' for
                    numeric input.""")
    public String askUser(
            @ToolParam(name = "question", description = "The question to ask the user")
            String question,
            @ToolParam(name = "ui_type",
                    description = "UI component type: text, select, multi_select, confirm, form, date, number. Defaults to 'text'.",
                    required = false)
            String uiType,
            @ToolParam(
                    name = "options",
                    description = "Options for select/multi_select. Simple string array, e.g. [\"Beijing\", \"Shanghai\", \"Tokyo\"]",
                    required = false)
            List<String> options,
            @ToolParam(
                    name = "fields",
                    description = "Field definitions for 'form' ui_type. Array of objects with name, label, type (text/number/date/select/textarea), placeholder, required, options, min, max, step.",
                    required = false)
            List<Map<String, Object>> fields,
            @ToolParam(
                    name = "default_value",
                    description = "Default value for the input field (string only)",
                    required = false)
            Object defaultValue,
            @ToolParam(
                    name = "allow_other",
                    description = "If true, adds an 'Other' option with a free-text input so users can enter custom values not in the predefined list. Use with select or multi_select.",
                    required = false)
            Boolean allowOther) {
        String reason = question != null ? question : "Waiting for user input";
        throw new ToolSuspendException(reason);
    }
}
