package com.phuang.agent.registry;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

/**
 * Agent 注册表
 * <p>
 * 由于 所有 Agent Bean 都是 prototype scope (多例),如果直接在各 Service 中使用 @Autowired 注解注入 Agent Bean 的话,
 * Spring 会在创建这个 Service 时注入一个 Agent,后续所有请求都会用同一个实例,因而无法保证多例;
 * 因此统一调用 AgentRegistry.getAgent(name) 从容器获取 Agent Bean 全新实例, 从而保证不同 session 之间内存完全隔离
 * </p>
 *
 * @author huangpeng
 */
@Slf4j
@Component
public class AgentRegistry {

    @Resource
    private ApplicationContext context;

    /**
     * 获取一个全新的 agent 实例（prototype scope）
     * 兼容 {@link ReActAgent} 与 {@code IntentRecognitionAgent} / {@code QueryRewritingAgent} 这类直接继承{@link io.agentscope.core.agent.AgentBase} 的 Agent。
     */
    public Agent getAgent(String name) {
        return getAgent(name, Agent.class);
    }

    /**
     * 按指定类型获取一个全新的 agent 实例（prototype scope）
     *
     * @param name 首字母大写的 Agent 名，如 MasterAgent
     * @param type 期望的 Agent 类型；类型不匹配时返回 {@code null}
     */
    public <T extends Agent> T getAgent(String name, Class<T> type) {
        String beanName = Character.toLowerCase(name.charAt(0)) + name.substring(1);
        try {
            return context.getBean(beanName, type);
        } catch (Exception e) {
            log.error("[AgentRegistry] 获取 Agent bean 失败: name={}, beanName={}, type={}", name, beanName, type.getSimpleName(), e);
            return null;
        }
    }
}
