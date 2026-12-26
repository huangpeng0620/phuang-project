package com.phuang.bussiness.policy.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 差旅政策规则（按职级区间 × 城市等级配置）
 * <p>城市等级取值：一线 / 新一线 / 其他（涵盖二线、三线及未配置城市）。
 * <p>职级区间用 [levelMin, levelMax] 表示数字范围，如 P6 → levelMin=6, levelMax=6；
 * P8+ → levelMin=8, levelMax=99。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("travel_policy_rule")
public class TravelPolicyRule {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 职级区间下限（含） */
    private Integer levelMin;

    /** 职级区间上限（含），99 表示无上限 */
    private Integer levelMax;

    /** 城市等级：一线 / 新一线 / 其他 */
    private String cityTier;

    /** 允许的最高机票舱位，如 经济舱 / 经济舱/商务舱 / 商务舱 */
    private String flightClass;

    /** 允许的最高高铁座位，如 二等座 / 一等座 */
    private String trainSeatClass;

    /** 酒店每晚上限（元） */
    private Double hotelLimit;

    /** 酒店星级上限 */
    private Integer hotelStarLimit;

    /** 餐补每日上限（元） */
    private Double dailyMealLimit;

    /** 交通补贴每日上限（元） */
    private Double dailyTransportLimit;

    /** 审批金额阈值（超过此金额需走审批流程） */
    private Double approvalThreshold;

    /** 提前预订最小天数 */
    private Integer advanceBookingDays;
}
