package com.phuang.config;

import io.agentscope.core.session.mysql.MysqlSession;
import io.agentscope.core.skill.repository.mysql.MysqlSkillRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 *
 * @description AgentConfig
 * @author huangpeng
 * @since 2026/10/24
 */
@Configuration
public class AgentConfig {

    /**
     * session 持久化
     * @param dataSource mysql数据源
     * @return
     */
    @Bean
    public MysqlSession mysqlSession(DataSource dataSource) {
        return new MysqlSession(dataSource, true);
    }

    /**
     * 注入 Mysql SkillRepository Bean
     * @param dataSource mysql数据源
     * @return
     */
    @Bean
    public MysqlSkillRepository mysqlSkillRepository(DataSource dataSource) {
        return MysqlSkillRepository.builder(dataSource)
                .databaseName("agentscope")
                .skillsTableName("agentscope_skills")
                .resourcesTableName("agentscope_skill_resources")
                .createIfNotExist(true)
                .writeable(true)
                .build();
    }
}
