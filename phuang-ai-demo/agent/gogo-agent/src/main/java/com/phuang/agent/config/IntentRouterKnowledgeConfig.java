package com.phuang.agent.config;

import com.phuang.agent.intent.IntentCategory;
import com.phuang.agent.intent.IntentVectorMatcher;
import io.agentscope.core.embedding.EmbeddingModel;
import io.agentscope.core.embedding.dashscope.DashScopeTextEmbedding;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.rag.Knowledge;
import io.agentscope.core.rag.knowledge.SimpleKnowledge;
import io.agentscope.core.rag.model.Document;
import io.agentscope.core.rag.model.DocumentMetadata;
import io.agentscope.core.rag.store.InMemoryStore;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.*;

/**
 * 意图路由向量库装配配置
 *
 * @author huangpeng
 */
@Slf4j
@Configuration
public class IntentRouterKnowledgeConfig {

    /**
     * text-embedding-v4 默认输出 1024 维向量, 与 InMemoryStore 默认 dimensions 一致
     */
    private static final int EMBEDDING_DIM = 1024;

    @Value("${agentscope.dashscope.api-key:${DASHSCOPE_API_KEY:}}")
    private String apiKey;

    @Resource
    private IntentSeedExamplesProperties seedExamplesProperties;

    private final Map<IntentCategory, List<String>> categoryExamples = new LinkedHashMap<>();

    /**
     * 注入 intentRouterEmbeddingModel Bean
     *
     * @return
     */
    @Bean(name = "intentRouterEmbeddingModel")
    public EmbeddingModel intentRouterEmbeddingModel() {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("意图路由向量库要求配置 agentscope.dashscope.api-key（或 DASHSCOPE_API_KEY 环境变量）");
        }
        return DashScopeTextEmbedding.builder()
                .modelName("text-embedding-v4")
                .dimensions(EMBEDDING_DIM)
                .apiKey(apiKey)
                .build();
    }

    /**
     * 用于注册意图识别的 RAG 向量库: intentRouterKnowledge
     * <p>
     * 内部会加载 intent-seed.yml 文件中的语料数据到内存向量数据库中
     * </p>
     *
     * @param intentRouterEmbeddingModel 向量模型
     * @return
     */
    @Bean(name = "intentRouterKnowledge")
    public Knowledge intentRouterKnowledge(EmbeddingModel intentRouterEmbeddingModel) {
        InMemoryStore store = InMemoryStore.builder()
                .dimensions(EMBEDDING_DIM)
                .build();
        SimpleKnowledge knowledge = SimpleKnowledge.builder()
                .embeddingModel(intentRouterEmbeddingModel)
                .embeddingStore(store)
                .build();

        /**
         * 项目启动时同步填充；addDocuments 方法会触发 embedding 计算, 阻塞等待完成
         */
        List<Document> docs = buildSeedDocuments();
        knowledge.addDocuments(docs).block();
        log.info("[INTENT_ROUTER] 意图路由向量库启动完成，预填充样本数:{}", docs.size());
        return knowledge;
    }

    /**
     * 暴露每种意图的高频问句样本，便于 L1 规则匹配器共享同一套语料，
     * 也方便后续通过配置覆盖（暂未接入，保留扩展点）。
     */
    @Bean(name = "intentCategoryExamples")
    public Map<IntentCategory, List<String>> intentCategoryExamples() {
        Map<IntentCategory, List<String>> snapshot = new LinkedHashMap<>(categoryExamples);
        return snapshot;
    }

    /**
     * 显式装配 L2 向量匹配器
     *
     * <p>
     *    不使用  @Component 让 Spring 扫描的原因:
     *   容器中已存在多个 {@link Knowledge} bean（{@link RagKnowledgeConfig} 暴露的景点 / 政策库 +
     * 本配置的意图路由库），构造函数参数自动注入会因类型不唯一而失败（启动期
     * 报 {@code BeanInstantiationException: No default constructor found}）。
     * 这里通过参数名 {@code intentRouterKnowledge} 精确指定依赖。</p>
     */
    @Bean(name = "intentVectorMatcher")
    public IntentVectorMatcher intentVectorMatcher(Knowledge intentRouterKnowledge) {
        return new IntentVectorMatcher(intentRouterKnowledge);
    }

    @PostConstruct
    void initSeedExamples() {
        // 设计原则：L2 是 L1（关键词/正则）的补充，只在 L1 未命中时才被调用。
        // 语料内容外置到 intent-seed.yml，剔除 L1 能直接命中的说法，
        // 只保留自然口语、整句、不含 L1 触发词的表达（详见该配置文件头部说明）。
        // 冗余护栏由 IntentRouterSeedExamplesTest#shouldNotOverlapWithL1Rules 离线校验。
        categoryExamples.clear();
        Map<String, List<String>> seed = seedExamplesProperties.getSeedExamples();
        if (seed == null || seed.isEmpty()) {
            log.warn("[INTENT_ROUTER] 未加载到意图种子语料，请检查 intent-seed.yml 是否被正确 import");
            return;
        }
        for (Map.Entry<String, List<String>> entry : seed.entrySet()) {
            IntentCategory category = IntentCategory.fromCode(entry.getKey());
            categoryExamples.put(category, List.copyOf(entry.getValue()));
        }
    }

    /**
     * 组装向量知识库文档对象集合
     *
     * @return
     */
    private List<Document> buildSeedDocuments() {
        // 确保 PostConstruct 已把数据填充好
        if (categoryExamples.isEmpty()) {
            initSeedExamples();
        }

        List<Document> docs = new ArrayList<>();
        int chunkSeq = 0;
        for (Map.Entry<IntentCategory, List<String>> entry : categoryExamples.entrySet()) {
            IntentCategory category = entry.getKey();
            for (String example : entry.getValue()) {
                // 元数据
                Map<String, Object> payload = new HashMap<>();
                payload.put("intent", category.getCode());
                payload.put("target_agent", category.getDefaultTargetAgent());
                payload.put("confidence", IntentRecognitionConfidenceSeed.HIGH);

                DocumentMetadata metadata = DocumentMetadata.builder()
                        .content(TextBlock.builder().text(example).build())
                        .docId("intent-" + category.getCode())
                        .chunkId(String.valueOf(chunkSeq++))
                        .payload(payload)
                        .build();
                docs.add(new Document(metadata));
            }
        }
        return docs;
    }

    /**
     * 仅为占位，便于将来把"高置信度"字符串集中到一处
     */
    private static final class IntentRecognitionConfidenceSeed {
        static final String HIGH = "high";
    }
}
