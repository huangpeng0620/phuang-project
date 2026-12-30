package com.phuang.agent.hook;

import com.phuang.agent.context.AgentSessionContext;
import com.phuang.agent.context.SessionReactorContext;
import com.phuang.bussiness.apikey.service.ApiKeyService;
import io.agentscope.core.hook.Hook;
import io.agentscope.core.hook.HookEvent;
import io.agentscope.core.hook.PreActingEvent;
import io.agentscope.core.message.ToolUseBlock;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;

/**
 * Shell 命令 API Key 注入抽象基类
 * <p>
 *     监听 PreActingEvent 当检测到 execute_shell_command 工具调用且命令命中子类定义的特征时,则从 ApiKeyService 读取当前用户的 API Key,再由子类决定如何注入到命令中
 * </p>
 *
 * 子类只需实现 4 个抽象方法:
 *  1.providerName(): ApiKeyService 中注册的 provider 名
 *  2.logTag(): 自定义日志前缀
 *  3.shouldHandle(String): 该命令是否需要本 hook 处理（含防重复注入）
 *  4.transformCommand(String, String)}: 注入 API Key 后的新命令
 */
@Slf4j
public abstract class AbstractShellApiKeyHook implements Hook {

    /**
     * 需要拦截的 Shell 工具名
     * <p>
     *     execute_shell_command 工具是 AgentScope 提供的,智能体中已显式配置
     * </p>
     */
    protected static final String SHELL_TOOL_NAME = "execute_shell_command";

    @Resource
    protected ApiKeyService apiKeyService;

    @Override
    public int priority() {
        // 默认 3：在 RghUserIsolationHook (5) 之前注入 API Key
        return 3;
    }

    @Override
    public final <T extends HookEvent> Mono<T> onEvent(T event) {
        if (event instanceof PreActingEvent preActing) {
            return handlePreActing(preActing).map(e -> {
                @SuppressWarnings("unchecked")
                T casted = (T) e;
                return casted;
            });
        }
        return Mono.just(event);
    }

    /**
     * 处理 PreActing 事件的统一流程: 解析 command → shouldHandle 判断 → 读取 API Key → 转换 → 替换 ToolUseBlock
     */
    protected Mono<PreActingEvent> handlePreActing(PreActingEvent event) {
        ToolUseBlock toolUse = event.getToolUse();
        if (toolUse == null || !SHELL_TOOL_NAME.equals(toolUse.getName())) {
            return Mono.just(event);
        }

        /**
         * 例如: 模型想执行一条途牛航班查询命令时, toolUse 可以类似这样:
         * {
         *     "id": "call_123",
         *     "name": "execute_shell_command",
         *     "input": {
         *         "command": "tuniu call flight searchLowestPriceFlight -a '{\"departureCityName\":\"北京\",\"arrivalCityName\":\"杭州\",\"departureDate\":\"2026-08-10\"}'"
         *     },
         *     "content": null,
         *     "metadata": null
         * }
         */
        Map<String, Object> input = toolUse.getInput();
        if (input == null) {
            return Mono.just(event);
        }

        String command = (String) input.get("command");
        if (command == null || !shouldHandle(command)) {
            return Mono.just(event);
        }

        return Mono.deferContextual(ctx -> {
            AgentSessionContext sessionCtx = SessionReactorContext.from(ctx);
            if (sessionCtx == null) {
                log.warn("[{}] Reactor Context 中无会话上下文，跳过 API Key 注入", logTag());
                return Mono.just(event);
            }
            String userId = sessionCtx.getUserId();

            log.info("[{}] 尝试注入 API Key, command={}, userId={}", logTag(), command, userId);

            String apiKey = apiKeyService.getApiKey(userId, providerName());
            if (apiKey == null) {
                log.warn("[{}] 用户未配置 API Key, userId={}", logTag(), userId);
                return Mono.just(event);
            }

            String newCommand = transformCommand(command, apiKey);
            // transformCommand 返回原命令或 null 视为无效，跳过注入
            if (newCommand == null || newCommand.equals(command)) {
                return Mono.just(event);
            }

            Map<String, Object> newInput = new HashMap<>(input);
            newInput.put("command", newCommand);

            ToolUseBlock newToolUse = new ToolUseBlock(
                    toolUse.getId(),
                    toolUse.getName(),
                    newInput,
                    toolUse.getContent(),
                    toolUse.getMetadata());

            event.setToolUse(newToolUse);

            log.info("[{}] 已注入 API Key, userId={}", logTag(), userId);
            return Mono.just(event);
        });
    }

    /** ApiKeyService 中注册的 provider 名称 */
    protected abstract String providerName();

    /** 日志标签，便于排查（例如 "FlightApiKey" / "TuniuApiKey"） */
    protected abstract String logTag();

    /**
     * 判断命令是否需要本 hook 处理
     *
     * <p>
     *     子类应在此方法内实现特征匹配与防重复注入逻辑
     * </p>
     */
    protected abstract boolean shouldHandle(String command);

    /**
     * 注入 API Key 后的新命令
     *
     * @return 注入后的命令(返回 null 或原 command 表示不注入)
     */
    protected abstract String transformCommand(String command, String apiKey);
}
