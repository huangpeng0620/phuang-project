package com.phuang.agent.service;

import com.alibaba.fastjson2.JSON;
import com.phuang.agent.IntentRecognitionAgent;
import com.phuang.agent.MasterAgent;
import com.phuang.agent.QueryRewritingAgent;
import com.phuang.agent.common.ChatSseNotifier;
import com.phuang.agent.common.SensitiveMasker;
import com.phuang.agent.context.AgentSessionContext;
import com.phuang.agent.context.SessionReactorContext;
import com.phuang.agent.registry.AgentExecutionRegistry;
import com.phuang.agent.registry.AgentRegistry;
import com.phuang.agent.registry.SseEmitterRegistry;
import com.phuang.agent.session.AgentInterruptBroadcast;
import com.phuang.agent.session.AgentSession;
import com.phuang.agent.session.AgentSessionManager;
import com.phuang.agent.session.PendingToolSessionStore;
import com.phuang.agent.session.record.PendingToolState;
import com.phuang.agent.tool.UserInteractionTools;
import com.phuang.bussiness.chat.service.ChatHistoryService;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.agent.Agent;
import io.agentscope.core.message.*;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 聊天 Agent 执行器
 */
@Slf4j
@Service
public class ChatAgentExecutor {

    /**
     * SSE 连接超时时间（毫秒）- 30 分钟，覆盖最长规划任务
     */
    private static final long SSE_EMITTER_TIMEOUT_MILLIS = 1_800_000L;

    @Resource
    private SseEmitterRegistry emitterRegistry;

    @Resource
    private AgentExecutionRegistry executionRegistry;

    @Resource
    private AgentPipelineService agentPipelineService;

    @Resource
    private AgentInterruptBroadcast agentInterruptBroadcast;

    @Resource
    private QuestionRecommendationService questionRecommendationService;

    @Resource
    private ChatSseNotifier sseNotifier;

    @Resource
    private ChatHistoryService chatHistoryService;

    @Resource
    private AgentSessionManager agentSessionManager;

    @Resource
    private PendingToolSessionStore pendingToolSessionStore;

    @Resource
    private MasterAgent masterAgentConfiguration;

    @Resource
    private AgentRegistry agentRegistry;

    /**
     * 创建新的 SseEmitter 实例（统一超时配置）
     */
    public SseEmitter createEmitter() {
        return new SseEmitter(SSE_EMITTER_TIMEOUT_MILLIS);
    }

    /**
     * 执行 Agent 并将结果通过 SSE 流推送给前端
     *
     * @param agent         目标 Agent (null 表示走完整 Pipeline 由 MasterAgent 协调, 可以是 {@link ReActAgent}, 也可以是意图识别 / 问题改写这类流水线 Agent)
     * @param inputMessages 用户输入消息列表
     * @param latestUserText 用户最新输入文本（用于推荐问题生成）
     * @param emitter       SSE 发射器
     * @param sessionCtx    本次执行的会话上下文（与 Agent 工具持有的同一实例）
     */
    public void executeAgent(Agent agent, List<Msg> inputMessages, String latestUserText,
                             SseEmitter emitter, AgentSessionContext sessionCtx) {
        String sessionId = sessionCtx.getSessionId();
        String userId = sessionCtx.getUserId();
        emitterRegistry.register(sessionId, emitter);
        long start = System.currentTimeMillis();
        AtomicBoolean suspended = new AtomicBoolean(false);
        AtomicReference<Msg> lastResult = new AtomicReference<>();
        AtomicReference<String> lastMaskedText = new AtomicReference<>();

        Mono<Msg> execution;
        if (agent == null) {
            execution = agentPipelineService.executeFullPipeline(inputMessages, sessionCtx);
        } else {
            log.info("[EXECUTOR] 会话 {} 命中 continuation 信号, 继续使用 Agent: {}", sessionId, agent.getName());
            if (Set.of(MasterAgent.NAME, QueryRewritingAgent.NAME, IntentRecognitionAgent.NAME).contains(agent.getName())) {
                execution = agentPipelineService.executePipeline(inputMessages, sessionCtx, agent.getName());
            } else {
                executionRegistry.register(sessionId, agent);
                execution = agent.call(inputMessages)
                        .doFinally(signal -> executionRegistry.remove(sessionId))
                        .contextWrite(SessionReactorContext.of(sessionCtx));
            }
        }

        execution.subscribe(
                result -> {
                    long cost = System.currentTimeMillis() - start;
                    GenerateReason reason = result.getGenerateReason();
                    log.info("[EXECUTOR] Agent 执行完成, 耗时{}ms, reason={}, 返回长度={}", cost, reason, result.getTextContent().length());
                    lastResult.set(result);
                    suspended.set(handleAgentResult(agent, result, emitter, sessionId, userId, lastMaskedText));
                },
                error -> {
                    long cost = System.currentTimeMillis() - start;
                    log.error("[EXECUTOR] Agent 执行失败, 耗时{}ms: {}", cost, error.getMessage(), error);
                    sseNotifier.sendError(emitter, error.getMessage());
                },
                () -> {
                    log.info("[EXECUTOR] SSE 流主流程完成 sessionId={}", sessionId);
                    if (!suspended.get() && lastResult.get() != null) {
                        /**
                         * 生成推荐问题并通过 SSE 推送给前端,最后关闭流
                         */
                        sendSuggestionsThenComplete(latestUserText, lastResult.get(), lastMaskedText.get(), emitter, sessionId);
                    } else {
                        emitter.complete();
                    }
                });
    }

    /**
     * 恢复 ask_user 暂停的 Agent 执行（用户回复 Tool Suspend）
     *
     * <p>
     *     集群支持：优先从本节点 {@link AgentSessionManager} 取已有实例,若本地未命中，则从共享 {@link PendingToolSessionStore} 读取 agentName 并重建实例。
     * </p>
     *
     * @param sessionCtx  本次执行的会话上下文（与 Agent 工具持有的同一实例）
     * @param toolUseId   对应 ToolUseBlock 的 id
     * @param response    用户回复内容
     * @return SSE 发射器
     */
    public SseEmitter resume(AgentSessionContext sessionCtx, String toolUseId, Object response) {
        String sessionId = sessionCtx.getSessionId();
        String userId = sessionCtx.getUserId();
        /**
         * 安全预中断: 防止因前端竞态导致同一 session 仍有 Agent 在运行，避免并发执行 (仅做本地中断、不广播: 广播会清理 pendingToolSessionStore, 而 resume 依赖它来恢复状态)
         * <p>
         *     由于当前接口是卡片点击触发的,若用户点击了卡片,前端提交后因为网络慢又重试了一次,两次 /respond 都落在同一台服务器,可能导致同一会话的两次执行重叠
         * </p>
         */
        executionRegistry.interruptLocal(sessionId);

        // --- 第一步：解析 Agent 实例 ---
        AgentSession localSession = agentSessionManager.getBySessionId(sessionId);
        ReActAgent agent;
        // 记录这次续跑是否从共享 Session 重建了 Agent, 它决定调用前要不要加载已保存的会话记忆
        boolean recoveredFromSession;
        if (localSession != null && localSession.getAgent() != null && toolUseId.equals(localSession.getPendingToolUseId())) {
            agent = localSession.getAgent();
            recoveredFromSession = false;
            log.info("[EXECUTOR] respond 命中本地 AgentSession, sessionId={}, toolUseId={}", sessionId, toolUseId);
        } else {
            /**
             * 多节点集群部署场景下可能存在一种情况: 本地缓存(agentSessionManager)中存储的 ToolUseId 是旧的,而共享存储中存储的 ToolUseId 才是最新的、正确的
             * 比如这种场景: 同一会话连续两次 ask_user，且续跑请求换了节点，就可能出现这种情况
             * 1. 节点 A 处理一次 /respond，续跑后再次提问，生成 call_001, A 把 Agent 实例和 call_001 放进本地缓存，同时把 call_001 写入共享存储
             * 2. 用户回复 call_001，这次请求落到节点 B, B 读取共享记录并重建 Agent, 续跑后又需要追问, 生成 call_002，于是 B 更新自己的本地缓存和共享记录
             * 3. /respond 的续跑只操作当前节点的缓存, 这次更新没有让 A 的缓存失效，所以 A 仍可能持有 call_001，共享存储里已经是 call_002
             *
             * 目前 agentSessionManager 的设计可能冗余了,后期可以考虑去掉本地缓存机制, 统一从共享存储中读取接口 todo
             */
            if (localSession != null && localSession.getAgent() != null) {
                log.info("[EXECUTOR] 本地 AgentSession 已过期(pendingToolUseId 不匹配: local={}, request={}),将从共享存储恢复, sessionId={}", localSession.getPendingToolUseId(), toolUseId, sessionId);
                agentSessionManager.remove(sessionId);
            }
            PendingToolState pending = pendingToolSessionStore.get(sessionId);
            if (pending == null) {
                SseEmitter emitter = new SseEmitter(0L);
                sseNotifier.sendError(emitter, "会话已过期或不存在，请重新开始对话");
                return emitter;
            }
            if (!Objects.equals(toolUseId, pending.toolUseId())) {
                SseEmitter emitter = new SseEmitter(0L);
                sseNotifier.sendError(emitter, "当前交互已失效，请使用最新的交互卡片");
                return emitter;
            }
            agent = MasterAgent.NAME.equals(pending.agentName()) ? masterAgentConfiguration.buildFromSessionState() : agentRegistry.getAgent(pending.agentName(), ReActAgent.class);
            if (agent == null) {
                SseEmitter emitter = new SseEmitter(0L);
                sseNotifier.sendError(emitter, "无法恢复会话：未知的 Agent 类型 " + pending.agentName());
                return emitter;
            }
            recoveredFromSession = true;
            log.info("[EXECUTOR] respond 跨节点恢复, sessionId={}, agent={}, toolUseId={}", sessionId, pending.agentName(), pending.toolUseId());
        }

        // --- 第二步：持久化用户回复 ---
        try {
            String userResponseText = response == null ? "" : (response instanceof String s ? s : JSON.toJSONString(response));
            chatHistoryService.saveUserMessage(sessionId, userId, userResponseText);
        } catch (Exception e) {
            log.error("[EXECUTOR] 保存用户回复失败 sessionId={}: {}", sessionId, e.getMessage());
        }

        // --- 第三步：构建 ToolResultBlock ---
        String responseText;
        if (response == null) {
            responseText = "";
        } else if (response instanceof String s) {
            responseText = s;
        } else {
            responseText = JSON.toJSONString(response);
        }
        ToolResultBlock resultBlock = new ToolResultBlock(
                toolUseId,
                UserInteractionTools.TOOL_NAME,
                List.of(TextBlock.builder().text(responseText).build()));
        Msg toolResultMsg = Msg.builder()
                .role(MsgRole.TOOL)
                .name("user")
                .content(resultBlock)
                .build();

        // --- 第四步：续跑 Agent ---
        SseEmitter emitter = new SseEmitter(SSE_EMITTER_TIMEOUT_MILLIS);
        emitterRegistry.register(sessionId, emitter);
        executionRegistry.register(sessionId, agent);
        AtomicBoolean suspended = new AtomicBoolean(false);
        AtomicReference<Msg> lastResult = new AtomicReference<>();
        AtomicReference<String> lastMaskedText = new AtomicReference<>();
        final ReActAgent finalAgent = agent;
        final String finalResponseText = responseText;

        agent.call(List.of(toolResultMsg))
                // 跨节点重建的实例内存为空，需要加载历史；本地命中的则要跳过，否则覆盖 pending tool 状态
                .contextWrite(SessionReactorContext.of(sessionCtx, !recoveredFromSession))
                .doFinally(signal -> executionRegistry.remove(sessionId))
                .subscribe(
                        result -> {
                            lastResult.set(result);
                            suspended.set(handleAgentResult(finalAgent, result, emitter, sessionId, userId, lastMaskedText));
                        },
                        error -> {
                            log.error("[EXECUTOR] 恢复 Agent 执行失败 sessionId={}: {}", sessionId, error.getMessage(), error);
                            agentSessionManager.remove(sessionId);
                            pendingToolSessionStore.clear(sessionId);
                            sseNotifier.sendError(emitter, error.getMessage());
                        },
                        () -> {
                            log.info("[EXECUTOR] 恢复执行 SSE 流完成 sessionId={}", sessionId);
                            if (!suspended.get()) {
                                agentSessionManager.remove(sessionId);
                                pendingToolSessionStore.clear(sessionId);
                            }
                            if (!suspended.get() && isMasterAgent(finalAgent) && lastResult.get() != null) {
                                sendSuggestionsThenComplete(finalResponseText, lastResult.get(), lastMaskedText.get(), emitter, sessionId);
                            } else {
                                emitter.complete();
                            }
                        });
        return emitter;
    }

    /**
     * 中断指定 session 正在执行的 Agent
     *
     * <p>
     * 优先本地中断, 本地未命中时通过 Redis Pub/Sub 广播到其他节点,同时清理 pending tool 状态与本地 Agent 缓存
     * </p>
     *
     * @return true 表示中断指令已发出
     */
    public boolean interrupt(String sessionId) {
        boolean interrupted = agentInterruptBroadcast.interruptLocalSession(sessionId);
        if (!interrupted) {
            agentInterruptBroadcast.broadcastInterrupt(sessionId);
        }
        return true;
    }

    /**
     * 新请求到达前的预中断: 优雅停止本节点可能残留的同一 session 执行流, 并通过 Redis Pub/Sub 广播到其他节点
     */
    public void interruptPrevious(String sessionId) {
        executionRegistry.interruptLocal(sessionId);
        agentInterruptBroadcast.broadcastInterrupt(sessionId);
    }

    // ===================== 内部方法 =====================

    /**
     * 处理 Agent 执行结果：如果是 TOOL_SUSPENDED，则缓存 Agent 实例并向前端推送 user_interaction 事件,否则直接推送最终文本回复
     *
     * @param maskedTextRef 输出参数：非 TOOL_SUSPENDED 时存放脱敏后的文本，供推荐问生成使用
     * @return true 表示当前结果触发了暂停，需要等待用户回复
     */
    private boolean handleAgentResult(Agent agent, Msg result, SseEmitter emitter,
                                      String sessionId, String userId,
                                      AtomicReference<String> maskedTextRef) {
        if (result.getGenerateReason() == GenerateReason.TOOL_SUSPENDED) {
            ToolUseBlock toolUse = sseNotifier.extractAskUserToolUse(result);
            if (toolUse != null) {
                String agentName = agent != null ? agent.getName() : MasterAgent.NAME;
                log.info("[EXECUTOR] Agent 执行结果触发工具调用暂停, sessionId={}, agent={}, toolUseId={}", sessionId, agentName, toolUse.getId());
                // 本地缓存（同节点快速恢复）；仅 ReActAgent 支持工具暂停后的续跑
                ReActAgent resumableAgent = agent instanceof ReActAgent reActAgent ? reActAgent : null;
                agentSessionManager.register(new AgentSession(sessionId, resumableAgent, toolUse.getId()));
                // 持久化到共享 Session（集群任意节点恢复）
                pendingToolSessionStore.save(sessionId, agentName, toolUse.getId(), UserInteractionTools.TOOL_NAME);
                // sse 通知前端
                sseNotifier.sendUserInteraction(emitter, toolUse, sessionId);
                return true;
            }
        }
        // 返回给前端的最终答案做敏感信息脱敏
        String text = SensitiveMasker.mask(result.getTextContent());
        maskedTextRef.set(text);
        String agentName = agent != null ? agent.getName() : MasterAgent.NAME;
        String messageId = null;
        try {
            messageId = chatHistoryService.saveAssistantMessage(sessionId, userId, text, agentName, null);
        } catch (Exception e) {
            log.error("[EXECUTOR] 保存AI回复失败 sessionId={}: {}", sessionId, e.getMessage());
        }
        sseNotifier.sendMessage(emitter, text);
        // 先发正文再发 messageId，前端拿到后回填到刚渲染出的这条消息上
        sseNotifier.sendMessageId(emitter, messageId);
        return false;
    }

    /**
     * 在 Agent 返回最终答案后，调用问题推荐智能体生成推荐问题, 通过 SSE 推送给前端，然后关闭流
     */
    private void sendSuggestionsThenComplete(String latestUserText, Msg finalResult,
                                             String maskedAssistantText,
                                             SseEmitter emitter, String sessionId) {
        if (finalResult.getGenerateReason() == GenerateReason.TOOL_SUSPENDED
                || finalResult.getGenerateReason() == GenerateReason.INTERRUPTED) {
            emitter.complete();
            return;
        }
        questionRecommendationService.recommend(latestUserText, maskedAssistantText)
                .subscribe(
                        suggestions -> {
                            if (!suggestions.isEmpty()) {
                                sseNotifier.sendSuggestions(emitter, suggestions, sessionId);
                            }
                        },
                        error -> log.error("[EXECUTOR] 推荐问题生成失败 sessionId={}: {}", sessionId, error.getMessage()),
                        emitter::complete);
    }

    private boolean isMasterAgent(Agent agent) {
        if (agent == null) {
            return true;
        }
        return MasterAgent.NAME.equals(agent.getName());
    }
}
