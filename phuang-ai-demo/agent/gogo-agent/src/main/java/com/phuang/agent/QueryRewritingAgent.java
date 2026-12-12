package com.phuang.agent;

import io.agentscope.core.agent.AgentBase;
import io.agentscope.core.hook.Hook;
import io.agentscope.core.interruption.InterruptContext;
import io.agentscope.core.message.Msg;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * @description 问题改写 Agent（单次 LLM 调用, 继承 AgentBase）
 * <p>
 *      核心作用:在多轮差旅对话中，结合会话历史对用户的当前输入进行“指代消除、上下文补全与错别字修正”，将依赖前文的碎片化表达转化为语义完整、自包含的问题，为下游的意图识别和主控调度兜底
 * </p>
 *
 * @author huangpeng
 * @since 2026/11/27
 */
@Component("queryRewritingAgent")
@Scope("prototype")
public class QueryRewritingAgent extends AgentBase {

    public QueryRewritingAgent(String name, String description, boolean checkRunning, List<Hook> hooks) {
        super(name, description, checkRunning, hooks);
    }

    @Override
    protected Mono<Msg> doCall(List<Msg> msgs) {
        return null;
    }

    @Override
    protected Mono<Msg> handleInterrupt(InterruptContext context, Msg... originalArgs) {
        return null;
    }
}
