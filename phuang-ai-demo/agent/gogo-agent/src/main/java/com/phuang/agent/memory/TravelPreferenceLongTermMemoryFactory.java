package com.phuang.agent.memory;

import io.agentscope.core.memory.LongTermMemory;
import io.agentscope.core.memory.bailian.BailianLongTermMemory;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Map;

/**
 * 基于[阿里云百炼平台]的旅行偏好长期记忆工厂
 *
 * <p>
 * 负责根据当前登录用户动态构建 {@link TravelPreferenceLongTermMemory} 实例。
 * 百炼记忆库相关参数从 {@code application.yml} 读取；{@code userId} 在每次 Agent
 * 构建时从请求上下文中传入，确保多用户隔离。
 * </p>
 *
 * @author huangpeng
 */
@Slf4j
@Component
public class TravelPreferenceLongTermMemoryFactory {

    private final String apiKey;

    private final String memoryLibraryId;

    private final String projectId;

    private final String profileSchema;

    private final TravelPreferenceMemoryCache cache;

    public TravelPreferenceLongTermMemoryFactory(
            @Value("${agentscope.dashscope.api-key}") String apiKey,
            @Value("${agentscope.bailian.memory-library-id}") String memoryLibraryId,
            @Value("${agentscope.bailian.project-id}") String projectId,
            @Value("${agentscope.bailian.profile-schema}") String profileSchema,
            TravelPreferenceMemoryCache cache) {
        this.apiKey = apiKey;
        this.memoryLibraryId = memoryLibraryId;
        this.projectId = projectId;
        this.profileSchema = profileSchema;
        this.cache = cache;
    }

    /**
     * 为指定用户创建旅行偏好长期记忆实例
     *
     * <p>
     * 若未配置百炼 API Key,则返回 null, Agent 将回退到无长期记忆运行,避免启动或运行时因缺失配置而抛出异常
     * </p>
     *
     * @param userId 当前登录用户 ID
     * @return 长期记忆实例，未配置时返回 null
     */
    public LongTermMemory create(String userId, Integer topK) {
        if (!StringUtils.hasText(apiKey)) {
            log.warn("[TravelPreferenceLTM] 未配置 agentscope.bailian.api-key，跳过长期记忆初始化，userId={}", userId);
            return null;
        }
        if (!StringUtils.hasText(userId)) {
            log.warn("[TravelPreferenceLTM] userId 为空，跳过长期记忆初始化");
            return null;
        }

        BailianLongTermMemory bailianLongTermMemory = BailianLongTermMemory.builder()
                .apiKey(apiKey)
                .userId(userId)
                .memoryLibraryId(StringUtils.hasText(memoryLibraryId) ? memoryLibraryId : null)
                .projectId(StringUtils.hasText(projectId) ? projectId : null)
                .profileSchema(StringUtils.hasText(profileSchema) ? profileSchema : null)
                .metadata(Map.of("source", "gogo-travel-agent"))
                .topK(topK)
                .build();

        log.info("[TravelPreferenceLTM] 已为用户 {} 创建百炼长期记忆实例", userId);
        return new TravelPreferenceLongTermMemory(bailianLongTermMemory, cache, userId);
    }
}
