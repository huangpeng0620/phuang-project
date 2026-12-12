package com.phuang.agent.config;

import io.agentscope.core.session.Session;
import io.agentscope.core.session.mysql.MysqlSession;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 *
 * @description TravelAgentConfig
 * @author huangpeng
 * @since 2026/11/26
 */
@Configuration
public class TravelAgentConfig {

    /**
     * AgentScope MySQL 会话存储, 用于持久化 Agent 多轮对话历史。
     */
    @Bean
    public Session agentSession(DataSource dataSource) {
        return new MysqlSession(dataSource, "gogo_travel", "agentscope_session", true);
    }

}
