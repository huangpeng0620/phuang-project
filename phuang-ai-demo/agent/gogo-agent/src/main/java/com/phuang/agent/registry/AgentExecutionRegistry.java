package com.phuang.agent.registry;

import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.memory.Memory;
import io.agentscope.core.session.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按会话记录 Agent 实例的本地执行表
 * <p>
 * 核心作用: 用户发来新消息时, 系统怎么找到上一轮还在执行的 Agent, 并把它停下来
 * 工作流程:
 * 1. 开始执行时登记: 执行链调用 register(sessionId, agent)，把实际执行的 Agent 实例放进本机内存, 同一个会话可以登记多个实例，比如 MasterAgent 和它调用的子 Agent
 * 2. 收到新消息时中断上一轮, ChatController 调用 interruptPrevious(sessionId)，执行器按会话找到本地已登记的实例，逐个调用 agent.interrupt()，并尝试保存可访问的对话记忆。执行器还会通过 Redis 广播，让其他节点检查各自的本地执行表
 * 3. 执行结束时清理登记: Agent 调用结束后，Hook 会移除对应实例, 整条执行链结束时，doFinally 会清理这个会话的登记
 * </p>
 */
@Component
public class AgentExecutionRegistry {

    @Autowired
    private Session agentSession;

    private static final Logger logger = LoggerFactory.getLogger(AgentExecutionRegistry.class);

    private final Map<String, Set<Agent>> localAgents = new ConcurrentHashMap<>();

    /**
     * 每个 sessionId 最后一次 register 的时间戳
     *
     * <p>
     * 用于集群广播中断时的时序校验: 若广播消息的时间戳早于本地 Agent 的注册时间，说明该 Agent 是广播之后新启动的，不应被中断
     * </p>
     */
    private final Map<String, Long> registerTimeMap = new ConcurrentHashMap<>();

    /**
     * 将指定 session 当前正在执行的 Agent 注册到本地表
     */
    public void register(String sessionId, Agent agent) {
        if (sessionId == null || agent == null) {
            return;
        }
        Set<Agent> agents = localAgents.computeIfAbsent(sessionId, k -> ConcurrentHashMap.newKeySet());
        boolean added = agents.add(agent);
        if (added) {
            registerTimeMap.put(sessionId, System.currentTimeMillis());
            logger.info("[EXEC_REGISTRY] session={} Agent={} 已注册到本地执行表", sessionId, agent.getName());
        }
    }

    /**
     * 查询本地注册表中指定 session 的任意一个 Agent
     */
    public Agent getLocalAgent(String sessionId) {
        Set<Agent> agents = localAgents.get(sessionId);
        if (agents == null || agents.isEmpty()) {
            return null;
        }
        return agents.iterator().next();
    }

    /**
     * 本地优雅中断指定 session 的所有 Agent（无时序校验，用于本地直接调用）
     *
     * @return true 表示本地命中并执行了 interrupt；false 表示本地没有该 session 的执行实例。
     */
    public boolean interruptLocal(String sessionId) {
        return interruptLocal(sessionId, Long.MAX_VALUE);
    }

    /**
     * 本地优雅中断指定 session 的所有 Agent, 带广播时序校验
     * <p>
     *  当 broadcastTime 早于本地 Agent 的注册时间时, 说明该 Agent 是在中断广播发出之后才启动的新执行流, 不应被中断, 避免异步广播回环误杀新 Agent
     * </p>
     *
     * @param sessionId     会话 ID
     * @param broadcastTime 中断广播发出的时间戳（毫秒）[传 {@link Long#MAX_VALUE} 表示不做时序过滤]
     * @return true 表示本地命中并执行了 interrupt
     */
    public boolean interruptLocal(String sessionId, long broadcastTime) {
        Long registerTime = registerTimeMap.get(sessionId);
        if (registerTime != null && registerTime > broadcastTime) {
            logger.info("[EXEC_REGISTRY] session={} Agent 注册时间({})晚于广播时间({}), 跳过中断（新执行流）", sessionId, registerTime, broadcastTime);
            return false;
        }
        Set<Agent> agents = localAgents.remove(sessionId);
        registerTimeMap.remove(sessionId);
        if (agents == null || agents.isEmpty()) {
            logger.info("[EXEC_REGISTRY] session={} 本地无运行中 Agent", sessionId);
            return false;
        }
        boolean interrupted = false;
        for (Agent agent : agents) {
            try {
                agent.interrupt();
                logger.info("[EXEC_REGISTRY] 优雅中断 session={} 的 Agent: {}", sessionId, agent.getName());
                interrupted = true;
            } catch (Exception e) {
                logger.error("[EXEC_REGISTRY] 本地中断 Agent 失败 session={} agent={}", sessionId, agent.getName(), e);
            }
            // AgentScope 优雅中断路径会跳过 PostCallEvent，SessionPersistenceHook 无法自动保存。
            // 在中断发生时立即把当前 memory 写入 Session，避免子智能体被打断后记忆丢失。
            persistInterruptedMemory(agent, sessionId);
        }
        return interrupted;
    }

    /**
     * 持久化被中断 Agent 的当前对话记忆
     *
     * <p>AgentScope 的优雅中断路径通过 {@code onErrorResume} 直接返回恢复消息，
     * 不会触发 {@code PostCallEvent}，因此 {@link SessionPersistenceHook}
     * 无法自动保存。这里在调用 {@link Agent#interrupt()} 后手动把 memory_messages 写入
     * Session，保证被中断轮次的用户输入不会丢失。</p>
     *
     * <p>不同 Agent 实现 memory 入口不同：
     * <ul>
     *   <li>{@link ReActAgent}：自身持有 {@code Memory}，直接调用 {@code getMemory()}；</li>
     *   <li>{@code IntentRecognitionAgent}：无状态的一次性识别器，不持有 memory，跳过持久化；</li>
     *   <li>其它自定义 Agent：若未提供 memory 访问入口则跳过持久化。</li>
     * </ul>
     */
    private void persistInterruptedMemory(Agent agent, String sessionId) {
        try {
            String agentName = agent.getName();
            String sessionKey = sessionId + ":" + agentName;
            Memory memory = resolveMemory(agent);
            if (memory == null) {
                logger.info("[SessionPersistence] Agent {} 不暴露 memory 入口，跳过被中断时的记忆保存", agentName);
                return;
            }
            memory.saveTo(agentSession, sessionKey);
            logger.info("[SessionPersistence] 已保存被中断 Agent 的对话记忆: sessionId={}, agent={}", sessionId, agentName);
        } catch (Exception e) {
            logger.error("[SessionPersistence] 保存被中断 Agent 的对话记忆失败 sessionId={} agent={}: {}", sessionId, agent.getName(), e.getMessage());
        }
    }

    /**
     * 从不同 Agent 实现中解析 {@link Memory}
     */
    private Memory resolveMemory(Agent agent) {
        if (agent instanceof ReActAgent reAct) {
            return reAct.getMemory();
        }
        return null;
    }

    /**
     * 移除指定 session 下的某个 Agent 实例
     */
    public void remove(String sessionId, Agent agent) {
        if (sessionId == null || agent == null) {
            return;
        }
        Set<Agent> agents = localAgents.get(sessionId);
        if (agents == null) {
            return;
        }
        if (agents.remove(agent)) {
            logger.info("[EXEC_REGISTRY] session={} Agent={} 已从本地执行表移除", sessionId, agent.getName());
        }
        if (agents.isEmpty()) {
            localAgents.remove(sessionId, Collections.emptySet());
        }
    }

    /**
     * 执行流自然结束时移除该 session 下的所有注册
     */
    public void remove(String sessionId) {
        localAgents.remove(sessionId);
        registerTimeMap.remove(sessionId);
        logger.info("[EXEC_REGISTRY] session={} 已从本地执行表移除", sessionId);
    }
}
