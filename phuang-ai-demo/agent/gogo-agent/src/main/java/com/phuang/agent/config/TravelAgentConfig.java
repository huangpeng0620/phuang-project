package com.phuang.agent.config;

import com.phuang.agent.hook.ActiveAgentPersistenceHook;
import com.phuang.agent.hook.AgentExecutionLoggerHook;
import com.phuang.agent.hook.ProgressNotifierHook;
import com.phuang.agent.memory.TravelPreferenceLongTermMemoryFactory;
import com.phuang.agent.memory.TravelPreferenceMemoryCache;
import io.agentscope.core.session.Session;
import io.agentscope.core.session.mysql.MysqlSession;
import io.agentscope.core.skill.repository.AgentSkillRepository;
import io.agentscope.core.skill.repository.ClasspathSkillRepository;
import io.agentscope.core.skill.repository.FileSystemSkillRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Path;

/**
 *
 * @author huangpeng
 * @description TravelAgentConfig
 * @since 2026/11/26
 */
@Configuration
public class TravelAgentConfig {

    /**
     * AgentScope MySQL 会话存储, 用于持久化 Agent 多轮对话历史和 session
     */
    @Bean
    public Session agentSession(DataSource dataSource) {
        return new MysqlSession(dataSource, "gogo_travel", "agentscope_session", true);
    }

    /**
     * 注入 skill Repository Bean
     * @param skillPath 目录路径
     * @return
     * @throws IOException
     */
    @Bean
    public AgentSkillRepository fileSystemSkillRepository(@Value("${travel.skill.path:classpath:skills}") String skillPath) throws IOException {
        if (skillPath.startsWith("classpath:")) {
            return new ClasspathSkillRepository(skillPath.substring("classpath:".length()));
        }
        return new FileSystemSkillRepository(Path.of(skillPath));
    }

    /**
     * 旅行偏好长期记忆工厂
     *
     * <p>
     * 基于百炼记忆库,按用户维度动态创建长期记忆实例,供 MasterAgent / ItineraryPlanAgent 在 AGENT_CONTROL 模式下使用
     * </p>
     */
/*    @Bean
    public TravelPreferenceLongTermMemoryFactory travelPreferenceLongTermMemoryFactory(
            @Value("${agentscope.dashscope.api-key:}") String apiKey,
            @Value("${agentscope.bailian.memory-library-id:}") String memoryLibraryId,
            @Value("${agentscope.bailian.project-id:}") String projectId,
            @Value("${agentscope.bailian.profile-schema:}") String profileSchema,
            TravelPreferenceMemoryCache travelPreferenceMemoryCache) {
        return new TravelPreferenceLongTermMemoryFactory(apiKey, memoryLibraryId, projectId, profileSchema, travelPreferenceMemoryCache);
    }
    @Bean
    public AgentExecutionLoggerHook agentExecutionLoggerHook() {
        return new AgentExecutionLoggerHook();
    }

    @Bean
    public ProgressNotifierHook progressNotifierHook() {
        return new ProgressNotifierHook();
    }

    @Bean
    public ActiveAgentPersistenceHook activeAgentPersistenceHook() {
        return new ActiveAgentPersistenceHook();
    }*/

}
