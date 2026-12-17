package com.phuang.agent;

import io.agentscope.core.ReActAgent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;

/**
 * 预订执行智能体
 */
@Configuration("bookingAgentConfiguration")
public class BookingAgent {

    /**
     * 预订 Agent 最大推理迭代次数
     */
    private static final int MAX_ITERATIONS = 10;

    @Bean(name = "bookingAgent")
    @Scope("prototype")
    public ReActAgent build() {
        ReActAgent agent = ReActAgent.builder()
                .name("BookingAgent")
                .description("预订执行专家，负责用户确认方案后的出票/订房/订火车票及已有预订的取消")
                .maxIters(MAX_ITERATIONS)
                .build();
        return agent;
    }
}
