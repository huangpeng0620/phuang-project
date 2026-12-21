package com.phuang.agent.context;

import com.phuang.bussiness.order.entity.TravelOrder;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.springframework.util.Assert;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 封装每次 Agent 调用的会话上下文(userId + sessionId)
 *
 * <p>
 *      通过 {@link AgentSessionContextHolder} 在 prototype bean 构建时写入,
 * 由 AgentScope 的 {@code ToolExecutionContext} 机制自动注入到 Tool 方法参数中（参数无需标注 {@code @ToolParam}，对 LLM 完全透明）
 * </p>
 *
 * @author huangpeng
 */
@Getter
@Setter
public class AgentSessionContext {

    private final String userId;

    private final String sessionId;

    /**
     * 差旅政策缓存：政策按城市分层（一线/新一线/其他）而不同，必须以城市为键；工具可能并发执行，用 ConcurrentHashMap
     */
    @Getter(AccessLevel.NONE)
    private final Map<String, String> travelPolicyByCity = new ConcurrentHashMap<>();

    /**
     * 用户联系/乘机人信息缓存（JSON）: 会话内准静态，但 update_user_contact_info 成功后必须调用 {@link #invalidateUserContactInfo()} 失效
     */
    private volatile String userContactInfo;

    /**
     * 用户常驻/办公城市缓存（JSON）: 会话内准静态，但 update_user_base_location 成功后必须调用 {@link #invalidateUserBaseLocation()} 失效
     */
    private volatile String userBaseLocation;

    /**
     * 当前操作关联的差旅单ID（在查询/创建差旅单时自动设置，供 BookingPersistenceHook 关联预订记录）
     * 并行 Toolkit（parallel=true）下工具可能跨线程写、Hook 跨线程读，需 volatile 保证可见性
     */
    private volatile String travelOrderId;

    private volatile TravelOrder cachedOrder;

    /**
     * 为 true 时表示 agent 的 session 已加载
     */
    private volatile boolean agentStatePrepared;

    public AgentSessionContext(String userId, String sessionId) {
        Assert.notNull(userId, "userId must not be null");
        Assert.notNull(sessionId, "sessionId must not be null");
        this.userId = userId;
        this.sessionId = sessionId;
    }

    /**
     * 获取指定城市的差旅政策缓存
     *
     * @param city 目的城市；为 null 时返回 null（不走缓存）
     */
    public String getTravelPolicy(String city) {
        return city != null ? travelPolicyByCity.get(city.trim()) : null;
    }

    public void setTravelPolicy(String city, String travelPolicy) {
        if (city != null && travelPolicy != null) {
            travelPolicyByCity.put(city.trim(), travelPolicy);
        }
    }

    /**
     * 用户联系信息被更新后失效缓存，下次查询回源数据库
     */
    public void invalidateUserContactInfo() {
        this.userContactInfo = null;
    }

    /**
     * 常驻城市被更新后失效缓存，下次查询回源数据库
     */
    public void invalidateUserBaseLocation() {
        this.userBaseLocation = null;
    }

    public void setCachedOrder(TravelOrder cachedOrder) {
        this.cachedOrder = cachedOrder;
        this.travelOrderId = cachedOrder.getOrderId();
    }

    public void clearCurrentOrder() {
        this.cachedOrder = null;
        this.travelOrderId = null;
    }

    @Override
    public String toString() {
        return "AgentSessionContext{userId='" + userId + "', sessionId='" + sessionId + "'}";
    }
}
