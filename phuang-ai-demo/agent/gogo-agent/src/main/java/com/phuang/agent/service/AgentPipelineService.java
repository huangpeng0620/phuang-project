package com.phuang.agent.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.phuang.agent.IntentRecognitionAgent;
import com.phuang.agent.MasterAgent;
import com.phuang.agent.QueryRewritingAgent;
import com.phuang.agent.context.AgentSessionContext;
import com.phuang.agent.context.AgentSessionContextHolder;
import com.phuang.agent.tool.planner.MultiIntentPlan;
import com.phuang.agent.context.SessionReactorContext;
import com.phuang.agent.intent.IntentRecognitionRouter;
import com.phuang.agent.tool.planner.MultiIntentPlanFactory;
import com.phuang.agent.registry.AgentExecutionRegistry;
import com.phuang.agent.registry.AgentRegistry;
import com.phuang.agent.tool.UserInteractionTools;
import com.phuang.bussiness.chat.entity.ChatMessage;
import com.phuang.bussiness.chat.service.ChatHistoryService;
import com.phuang.bussiness.chat.service.ConversationTitleService;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.message.*;
import io.agentscope.core.plan.PlanNotebook;
import io.agentscope.core.session.Session;
import io.agentscope.core.state.SimpleSessionKey;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * @author huangpeng
 * @description AgentPipelineService
 * @since 2026/12/12
 */
@Slf4j
@Service
public class AgentPipelineService {

    /**
     * 问题改写智能体加载最近多少条 chat_message 作为上下文
     */
    private static final int RECENT_MESSAGE_LIMIT = 10;

    /**
     * AgentScope 默认的英文中断恢复提示文本
     */
    private static final String DEFAULT_INTERRUPT_RECOVERY_TEXT = "I noticed that you have interrupted me. What can I do for you?";

    /**
     * 被中断后返回给前端的中文提示文本
     */
    private static final String CHINESE_INTERRUPT_RECOVERY_TEXT = "已停止生成，请告诉我接下来有什么可以帮您的？";

    @Resource
    private ChatHistoryService chatHistoryService;

    @Resource
    private IntentRecognitionRouter intentRecognitionRouter;

    @Resource
    private ConversationTitleService conversationTitleService;

    @Resource
    private AgentRegistry agentRegistry;

    @Resource
    private MasterAgent masterAgentConfiguration;

    @Resource
    private AgentExecutionRegistry executionRegistry;

    @Resource
    private MultiIntentPlanFactory multiIntentPlanFactory;

    @Resource
    private Session session;

    public Mono<Msg> executePipeline(List<Msg> inputMessages, AgentSessionContext sessionCtx, String activeAgentName) {
        if (activeAgentName == null) {
            return executeFullPipeline(inputMessages, sessionCtx);
        }
        if (MasterAgent.NAME.equals(activeAgentName)) {
            // 明确继续/确认信号: 直接续跑 MasterAgent, 不做意图重识别
            return executeMasterAgentDirectly(inputMessages, sessionCtx);
        } else if (IntentRecognitionAgent.NAME.equals(activeAgentName)) {
            // 对于 MasterAgent 等需要重新识别意图的 Agent, 走从意图识别开始的流水线
            return executeFromIntentRecognition(inputMessages, sessionCtx);
        } else {
            // 其他情况: 直接续跑完整流水线
            return executeFullPipeline(inputMessages, sessionCtx);
        }
    }

    /**
     * 执行完整流水线
     *
     * @param inputMessages 用户原始消息列表
     * @param sessionCtx    本次执行的会话上下文
     * @return MasterAgent 的最终回复
     */
    public Mono<Msg> executeFullPipeline(List<Msg> inputMessages, AgentSessionContext sessionCtx) {
        String sessionId = sessionCtx.getSessionId();
        String userId = sessionCtx.getUserId();
        String originalQuestion = extractLatestUserText(inputMessages);

        // 第一步: 先用原始问题做 L1/L2 快速意图识别（不触发 L3 LLM）
        return Mono.fromCallable(() -> intentRecognitionRouter.route(originalQuestion))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(fastHit -> {
                    if (fastHit.isPresent()) {
                        // L1/L2 命中: 无需问题改写，直接进入后续调度  todo 命中L1/L2 跳过改写存在问题!!!
                        String intentJson = JSON.toJSONString(fastHit.get().toJsonMap());
                        log.info("[PIPELINE] L1/L2 命中，跳过问题改写，直接调度: {}", intentJson);
                        // 异步更新对话标题
                        conversationTitleService.updateTitleAsync(sessionId, userId, originalQuestion, intentJson);
                        return dispatchByIntent(intentJson, inputMessages, originalQuestion, sessionCtx);
                    }
                    // L1/L2 未命中: 先做问题改写, 再重新走 L1/L2/L3 及后续流程
                    log.info("[PIPELINE] L1/L2 未命中，进入问题改写后重新识别流程");
                    return rewriteThenRecognizeAndDispatch(inputMessages, sessionCtx);
                })
                .doFinally(signal -> executionRegistry.remove(sessionId))
                .contextWrite(SessionReactorContext.of(sessionCtx));
    }

    /**
     * L1/L2 未命中时的降级流程：问题改写（QueryRewritingAgent）→ 重新意图识别
     * （IntentRecognitionAgent，此时走完整 L1/L2/L3）→ 调度
     */
    private Mono<Msg> rewriteThenRecognizeAndDispatch(List<Msg> inputMessages, AgentSessionContext sessionCtx) {
        String sessionId = sessionCtx.getSessionId();
        String userId = sessionCtx.getUserId();
        // 此处无需投递上下文：QueryRewritingAgent / IntentRecognitionAgent 都是 AgentBase 子类，
        // 构造时不读会话上下文；真正要读的 MasterAgent 由 dispatchByIntent 自己投影。
        QueryRewritingAgent queryRewritingAgent = agentRegistry.getAgent(QueryRewritingAgent.NAME, QueryRewritingAgent.class);
        IntentRecognitionAgent intentRecognitionAgent = agentRegistry.getAgent(IntentRecognitionAgent.NAME, IntentRecognitionAgent.class);

        // 从 chat_message 表加载最近 N 条对话历史, 用于问题改写
        List<Msg> rewriteInput = buildRewriteInput(sessionId);

        return queryRewritingAgent.call(rewriteInput)
                .doOnSubscribe(s -> executionRegistry.register(sessionId, queryRewritingAgent))
                .flatMap(rewriteResult -> {
                    if (isInterruptRecovery(rewriteResult)) {
                        log.info("[PIPELINE] QueryRewritingAgent 被优雅中断，终止流水线并返回中文提示");
                        return Mono.just(buildInterruptRecoveryMsg());
                    }
                    String rewrittenQuestion = parseRewrittenQuestion(rewriteResult.getTextContent());
                    log.info("[PIPELINE] 问题改写完成: {}", rewrittenQuestion);
                    return intentRecognitionAgent.call(buildIntentInput(rewrittenQuestion))
                            .doOnSubscribe(s -> executionRegistry.register(sessionId, intentRecognitionAgent))
                            .flatMap(intentResult -> {
                                if (isInterruptRecovery(intentResult)) {
                                    log.info("[PIPELINE] IntentRecognitionAgent 被优雅中断，终止流水线并返回中文提示");
                                    return Mono.just(buildInterruptRecoveryMsg());
                                }
                                String intentJson = intentResult.getTextContent();
                                log.info("[PIPELINE] 意图识别完成: {}", intentJson);
                                //异步更新对话标题
                                conversationTitleService.updateTitleAsync(sessionId, userId, rewrittenQuestion, intentJson);
                                return dispatchByIntent(intentJson, inputMessages, rewrittenQuestion, sessionCtx);
                            });
                });
    }

    /**
     * 直接执行 MasterAgent，跳过查询改写和意图识别
     *
     * <p>
     *     适用于明确的 continuation 场景：用户只是对 MasterAgent 的待确认内容做简单回应（如“确认”、“继续”），不需要重新识别意图。
     * </p>
     *
     * @param inputMessages 用户原始消息列表
     * @param sessionCtx    本次执行的会话上下文（与工具持有的同一实例）
     * @return MasterAgent 的最终回复
     */
    public Mono<Msg> executeMasterAgentDirectly(List<Msg> inputMessages, AgentSessionContext sessionCtx) {
        String sessionId = sessionCtx.getSessionId();
        ReActAgent masterAgent = masterAgentConfiguration.buildFromSessionState();

        return masterAgent.call(inputMessages)
                .doOnSubscribe(s -> executionRegistry.register(sessionId, masterAgent))
                .flatMap(masterResult -> {
                    if (isInterruptRecovery(masterResult)) {
                        log.info("[PIPELINE] MasterAgent 被优雅中断，终止流水线并返回中文提示");
                        return Mono.just(buildInterruptRecoveryMsg());
                    }
                    if (masterResult.getGenerateReason() == GenerateReason.TOOL_SUSPENDED) {
                        masterResult.getContentBlocks(ToolUseBlock.class).stream()
                                .filter(t -> UserInteractionTools.TOOL_NAME.equals(t.getName()))
                                .findFirst()
                                .ifPresent(toolUse ->
                                        log.info("[PIPELINE] MasterAgent 进入等待用户输入状态, sessionId={}, toolUseId={}", sessionId, toolUse.getId())
                                );
                    }
                    return Mono.just(masterResult);
                })
                .doFinally(signal -> executionRegistry.remove(sessionId))
                .contextWrite(SessionReactorContext.of(sessionCtx));
    }

    /**
     * 从意图识别节点开始执行流水线（跳过 QueryRewritingAgent）
     *
     * <p>适用于 continuation 场景：当会话已经命中 activeAgent 但希望重新做意图识别时，
     * 直接调用 IntentRecognitionAgent → MasterAgent，避免重复改写。</p>
     *
     * @param inputMessages 用户原始消息列表
     * @param sessionCtx    本次执行的会话上下文（与工具持有的同一实例）
     * @return MasterAgent 的最终回复
     */
    public Mono<Msg> executeFromIntentRecognition(List<Msg> inputMessages, AgentSessionContext sessionCtx) {
        String sessionId = sessionCtx.getSessionId();
        String userId = sessionCtx.getUserId();
        // 同 rewriteThenRecognizeAndDispatch：IntentRecognitionAgent 构造时不读会话上下文，无需投影
        IntentRecognitionAgent intentRecognitionAgent = agentRegistry.getAgent(IntentRecognitionAgent.NAME, IntentRecognitionAgent.class);

        String userQuestion = extractLatestUserText(inputMessages);

        return intentRecognitionAgent.call(inputMessages)
                .doOnSubscribe(s -> executionRegistry.register(sessionId, intentRecognitionAgent))
                .flatMap(intentResult -> {
                    if (isInterruptRecovery(intentResult)) {
                        log.info("[PIPELINE] IntentRecognitionAgent 被优雅中断，终止流水线并返回中文提示");
                        return Mono.just(buildInterruptRecoveryMsg());
                    }
                    String intentJson = intentResult.getTextContent();
                    log.info("[PIPELINE] 意图识别完成: {}", intentJson);
                    conversationTitleService.updateTitleAsync(sessionId, userId, userQuestion, intentJson);
                    return dispatchByIntent(intentJson, inputMessages, userQuestion, sessionCtx);
                })
                .doFinally(signal -> executionRegistry.remove(sessionId))
                .contextWrite(SessionReactorContext.of(sessionCtx));
    }

    /**
     * 根据意图识别结果进行调度
     *
     * @param intentJson      意图识别结果 JSON
     * @param inputMessages   用户原始消息列表
     * @param contextQuestion 改写后的问题或原始问题(供下游 Agent 使用的上下文问题)
     */
    private Mono<Msg> dispatchByIntent(String intentJson, List<Msg> inputMessages,
                                       String contextQuestion, AgentSessionContext sessionCtx) {
        String sessionId = sessionCtx.getSessionId();
        MultiIntentPlan plan;
        try {
            plan = multiIntentPlanFactory.create(intentJson, contextQuestion);
        } catch (Exception e) {
            log.error("[PIPELINE] 多意图工作流初始化失败，停止自动调度 sessionId={}", sessionId, e);
            return Mono.error(e);
        }
        /**
         *   由于 executeFullPipeline 方法中的 .subscribeOn(Schedulers.boundedElastic()) 逻辑, 使得意图识别后的逻辑都跑在异步线程上,
         * 已不在请求线程上,而 ThreadLocal 不跨线程, 所以 MasterAgent 的 build() 读之前必须先把上下文投递到当前线程
         */
        bindToThread(sessionCtx);
        PlanNotebook planNotebook = plan == null ? null : masterAgentConfiguration.newPlanNotebook();
        ReActAgent masterAgent = planNotebook == null ? masterAgentConfiguration.build() : masterAgentConfiguration.buildWithPlanNotebook(planNotebook);
        try {
            /**
             * 保证先恢复历史状态,再创建本轮的任务计划
             */
            masterAgent.loadIfExists(session, sessionId + ":" + MasterAgent.NAME);
            sessionCtx.setAgentStatePrepared(true);
        } catch (Exception e) {
            log.error("[PIPELINE] MasterAgent 会话状态恢复失败 sessionId={}", sessionId, e);
            return Mono.error(e);
        }

        Mono<String> planInitialization;
        if (planNotebook != null) {
            planInitialization = planNotebook.createPlanWithSubTasks("处理用户的多项请求", plan.description(), "按顺序完成所有已识别任务并汇总结果", plan.steps());
        } else {
            // 单意图请求不挂载 PlanNotebook；清除上一轮计划，避免后续恢复时读到旧计划。
            PlanNotebook emptyPlanNotebook = masterAgentConfiguration.newPlanNotebook();
            emptyPlanNotebook.saveTo(session, SimpleSessionKey.of(sessionId + ":" + MasterAgent.NAME));
            planInitialization = Mono.just("单意图请求，不创建执行计划");
        }
        return planInitialization
                .then(masterAgent.call(buildMasterInput(inputMessages, contextQuestion, intentJson)))
                .doOnSubscribe(s -> executionRegistry.register(sessionId, masterAgent))
                .flatMap(masterResult -> handleMasterResult(masterResult, sessionId));
    }

    /**
     * 统一处理 MasterAgent 的返回: 中断恢复 / 等待用户输入 / 正常结果
     */
    private Mono<Msg> handleMasterResult(Msg masterResult, String sessionId) {
        if (isInterruptRecovery(masterResult)) {
            log.info("[PIPELINE] MasterAgent 被优雅中断，终止流水线并返回中文提示");
            return Mono.just(buildInterruptRecoveryMsg());
        }
        if (masterResult.getGenerateReason() == GenerateReason.TOOL_SUSPENDED) {
            masterResult.getContentBlocks(ToolUseBlock.class).stream()
                    .filter(t -> UserInteractionTools.TOOL_NAME.equals(t.getName()))
                    .findFirst()
                    .ifPresent(toolUse -> log.info("[PIPELINE] MasterAgent 进入等待用户输入状态, sessionId={}, toolUseId={}", sessionId, toolUse.getId()));
        }
        return Mono.just(masterResult);
    }

    /**
     * 判断 Agent 返回结果是否为优雅中断恢复提示
     *
     * <p>
     * AgentScope 被中断后会返回固定英文恢复文本，且当前版本未在 Msg 中标记 {@link GenerateReason#INTERRUPTED}，因此需要同时识别文本内容作为兜底。
     * </p>
     */
    private boolean isInterruptRecovery(Msg result) {
        if (result == null) {
            return false;
        }
        if (result.getGenerateReason() == GenerateReason.INTERRUPTED) {
            return true;
        }
        String text = result.getTextContent();
        return text != null && text.trim().equals(DEFAULT_INTERRUPT_RECOVERY_TEXT);
    }

    private void bindToThread(AgentSessionContext sessionCtx) {
        if (AgentSessionContextHolder.get() != sessionCtx) {
            AgentSessionContextHolder.set(sessionCtx);
        }
    }

    /**
     * 构建 MasterAgent 的输入：在原始用户消息前附加改写结果和意图识别结果。
     */
    private List<Msg> buildMasterInput(List<Msg> originalMessages, String rewrittenQuestion, String intentJson) {
        List<Msg> messages = new ArrayList<>();

        Msg rewriteContext = Msg.builder()
                .role(MsgRole.SYSTEM)
                .name("system")
                .content(TextBlock.builder().text("问题改写结果：\n" + rewrittenQuestion).build())
                .build();

        Msg intentContext = Msg.builder()
                .role(MsgRole.SYSTEM)
                .name("system")
                .content(TextBlock.builder().text("意图识别结果：\n" + intentJson).build())
                .build();

        messages.add(rewriteContext);
        messages.add(intentContext);
        messages.addAll(originalMessages);
        return messages;
    }

    /**
     * 构建中文中断恢复提示消息
     */
    private Msg buildInterruptRecoveryMsg() {
        return Msg.builder()
                .role(MsgRole.ASSISTANT)
                .name("GoGo助手")
                .content(TextBlock.builder().text(CHINESE_INTERRUPT_RECOVERY_TEXT).build())
                .generateReason(GenerateReason.INTERRUPTED)
                .build();
    }

    /**
     * 构建 IntentRecognitionAgent 的输入(只传入改写后的问题)
     */
    private List<Msg> buildIntentInput(String rewrittenQuestion) {
        Msg msg = Msg.builder()
                .role(MsgRole.USER)
                .name("user")
                .content(TextBlock.builder().text(rewrittenQuestion).build())
                .build();
        return List.of(msg);
    }

    /**
     * 从消息列表中提取最新一条用户消息的文本内容
     */
    private String extractLatestUserText(List<Msg> messages) {
        if (messages == null || messages.isEmpty()) {
            return "";
        }
        for (int i = messages.size() - 1; i >= 0; i--) {
            Msg msg = messages.get(i);
            if (msg.getRole() == MsgRole.USER) {
                String text = msg.getTextContent();
                return text != null ? text.trim() : "";
            }
        }
        String fallback = messages.getLast().getTextContent();
        return fallback != null ? fallback.trim() : "";
    }

    /**
     * 为问题改写智能体构建输入: 从 chat_message 表加载最近 N 条跨 Agent 对话历史，转换为 Msg 并拼接到本轮用户输入之前
     *
     * @param sessionId 会话 ID
     * @return 拼接了历史上下文的消息列表
     */
    private List<Msg> buildRewriteInput(String sessionId) {
        List<Msg> messages = new ArrayList<>();
        try {
            // 因为当前轮用户的输入，在 chatController 里面已经保存到 chat_message 表，所以这里需要加1，保证能查询到历史的 RECENT_MESSAGE_LIMIT 条记录
            List<ChatMessage> history = chatHistoryService.findRecentMessages(sessionId, RECENT_MESSAGE_LIMIT + 1);
            if (!history.isEmpty()) {
                log.debug("[PIPELINE] 已加载 {} 条 chat_message 历史用于问题改写 sessionId={}", history.size(), sessionId);
            }
            for (ChatMessage msg : history) {
                String content = msg.getContent();
                if (content == null || content.isBlank()) {
                    continue;
                }
                MsgRole role = "user".equalsIgnoreCase(msg.getRole().getValue()) ? MsgRole.USER : MsgRole.ASSISTANT;
                messages.add(Msg.builder()
                        .role(role)
                        .name("user".equalsIgnoreCase(msg.getRole().getValue()) ? "user" : "assistant")
                        .content(TextBlock.builder().text(content).build())
                        .build());
            }
        } catch (Exception e) {
            log.error("[PIPELINE] 加载 chat_message 历史失败，仅使用本轮输入 sessionId={}: {}", sessionId, e.getMessage());
        }
        return messages;
    }

    /**
     * 从 QueryRewritingAgent 的输出结果中中提取改写后的问题 - rewritten_question
     * <p>
     * 如果解析失败,回退到使用原始文本
     * </P>
     */
    private String parseRewrittenQuestion(String text) {
        try {
            String json = extractJsonBlock(text);
            if (json.isBlank()) {
                return text != null ? text.trim() : "";
            }
            JSONObject obj = JSON.parseObject(json);
            String rewritten = obj.getString("rewritten_question");
            if (rewritten != null && !rewritten.isBlank()) {
                return rewritten.trim();
            }
        } catch (Exception e) {
            log.error("[PIPELINE] 解析改写结果失败，使用原始文本: {}", e.getMessage());
        }
        return text != null ? text.trim() : "";
    }

    /**
     * 从可能包含 markdown 代码块的文本中提取 JSON 对象字符串
     */
    private String extractJsonBlock(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int start = trimmed.indexOf('{');
            int end = trimmed.lastIndexOf('}');
            if (start >= 0 && end > start) {
                return trimmed.substring(start, end + 1);
            }
        }
        return trimmed;
    }

}

