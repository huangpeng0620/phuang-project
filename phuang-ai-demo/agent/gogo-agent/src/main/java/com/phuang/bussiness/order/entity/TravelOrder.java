package com.phuang.bussiness.order.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.phuang.bussiness.order.model.TravelOrderStatus;
import com.phuang.handler.InstantTypeHandler;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 差旅单（出差申请单）
 *
 * @author huangpeng
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@TableName(value = "travel_order", autoResultMap = true)
public class TravelOrder {

    @TableId(value = "order_id", type = IdType.INPUT)
    private String orderId;

    private String userId;
    private String destination;
    private String departureCity;
    private String departureDate;
    private String returnDate;
    private String purpose;
    private TravelOrderStatus status;
    /**
     * 关联审批单ID，提交审批后写入
     */
    private String approvalId;
    /**
     * 行程方案 HTML 在 MinIO 中的对象 key（如 plans/to_20260701_001/1721700000.html）
     */
    private String planHtmlUrl;
    /**
     * 创建时间（自动填充）
     */
    @TableField(fill = FieldFill.INSERT, typeHandler = InstantTypeHandler.class)
    private Instant createdAt;
    /**
     * 最后修改时间（自动填充）
     */
    @TableField(fill = FieldFill.INSERT_UPDATE, typeHandler = InstantTypeHandler.class)
    private Instant updatedAt;
}
