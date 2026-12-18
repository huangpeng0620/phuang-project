package com.phuang.agent.tool;


import com.phuang.bussiness.order.mapper.TravelOrderMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * 差旅单全生命周期工具集: 提交审批、查询审批状态、取消出差申请、修改出差申请
 * <p>
 *     多步写操作统一委托给 TravelOrderService 在事务内执行,本类只负责参数校验、幂等/状态检查与 JSON 包装
 * </p>
 */
@Slf4j
@Component
public class TravelOrderWriteTools {

    @Resource
    private TravelOrderMapper travelOrderMapper;

    /**
     * 日期格式校验：YYYY-MM-DD
     */
    private static final Pattern DATE_PATTERN = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

}
