package com.phuang.agent.context;

import java.util.function.Supplier;

/**
 * 线程本地上下文持有者，用于在 Spring prototype bean 构建时传递 AgentSessionContext 对象
 */
public final class AgentSessionContextHolder {

    private static final ThreadLocal<AgentSessionContext> HOLDER = new ThreadLocal<>();

    private AgentSessionContextHolder() {
    }

    public static void set(AgentSessionContext context) {
        HOLDER.set(context);
    }

    public static AgentSessionContext get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }

    /**
     * @return 已绑定上下文的 supplier；当前线程没有上下文时原样返回入参
     * @see https://thoughts.aliyun.com/workspaces/6963289eb0fc2e001bb052eb/docs/6a75bd39c71a89000195e6bf
     */
    public static <T> Supplier<T> bind(Supplier<T> supplier) {
        AgentSessionContext captured = get();
        if (captured == null) {
            return supplier;
        }
        return () -> callWith(captured, supplier);
    }

    /**
     * 在指定会话上下文下执行逻辑，执行完毕后还原当前线程原有的上下文
     *
     * @param context  要绑定的会话上下文
     * @param supplier 待执行逻辑 (子智能体构建逻辑)
     */
    public static <T> T callWith(AgentSessionContext context, Supplier<T> supplier) {
        if (context == null) {
            return supplier.get();
        }
        /**
         * 由于工作线程可能来自线程池,它可能处于以下状态:
         * 1.没有任何上下文
         * 2.已经具有当前请求的上下文
         * 3.存在其他上下文
         */
        //① 记住线程原来的上下文 A
        AgentSessionContext previous = get();
        if (previous == context) {
            // 如果工作线程已经绑定了相同的对象引用，就可以直接执行，避免重复设置
            return supplier.get();
        }
        //② 临时把当前线程切换为上下文 B
        set(context);
        try {
            //③ 在上下文 B 下执行子任务
            return supplier.get();
        } finally {
            /**
             * 为什么不能直接在 finally 中 clear() ?
             * 这是为了恢复工作线程原有状态
             */
            //④ 子任务结束后，恢复原来的 A
            if (previous != null) {
                set(previous);
            } else {
                clear();
            }
        }
    }
}
