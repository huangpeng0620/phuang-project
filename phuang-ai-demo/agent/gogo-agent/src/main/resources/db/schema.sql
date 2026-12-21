-- GoGo 差旅助手数据库初始化脚本
-- 请在 MySQL 中先执行 CREATE DATABASE gogo_travel DEFAULT CHARACTER SET utf8mb4;

CREATE TABLE IF NOT EXISTS agentscope_session (
    session_id VARCHAR(255) NOT NULL,
    state_key VARCHAR(255) NOT NULL,
    item_index INT NOT NULL DEFAULT 0,
    state_data LONGTEXT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (session_id, state_key, item_index)
    ) DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `travel_order` (
    `order_id`       VARCHAR(64)  NOT NULL COMMENT '差旅单ID',
    `user_id`        VARCHAR(64)  NOT NULL COMMENT '申请人ID',
    `destination`    VARCHAR(256) DEFAULT NULL COMMENT '目的地',
    `departure_city` VARCHAR(128) DEFAULT NULL COMMENT '出发城市',
    `departure_date` VARCHAR(32)  DEFAULT NULL COMMENT '出发日期',
    `return_date`    VARCHAR(32)  DEFAULT NULL COMMENT '返回日期',
    `purpose`        VARCHAR(512) DEFAULT NULL COMMENT '出差事由',
    `status`         VARCHAR(32)  NOT NULL DEFAULT 'DRAFT' COMMENT '状态: DRAFT/SUBMITTED/APPROVED/REJECTED/COMPLETED/CANCELLED',
    `approval_id`    VARCHAR(64)  DEFAULT NULL COMMENT '关联审批单ID',
    `plan_html_url`  VARCHAR(512) DEFAULT NULL COMMENT '行程方案HTML的MinIO对象key',
    `created_at`     DATETIME     DEFAULT NULL COMMENT '创建时间',
    `updated_at`     DATETIME     DEFAULT NULL COMMENT '最后修改时间',
    PRIMARY KEY (`order_id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_user_status` (`user_id`, `status`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '差旅申请单';


CREATE TABLE IF NOT EXISTS `approval_record` (
    `process_instance_id` VARCHAR(64)   NOT NULL COMMENT '审批流程实例ID',
    `user_id`             VARCHAR(64)   NOT NULL COMMENT '申请人ID',
    `title`               VARCHAR(256)  DEFAULT NULL COMMENT '审批标题',
    `status`              VARCHAR(32)   NOT NULL DEFAULT 'PENDING' COMMENT '状态: PENDING/APPROVED/REJECTED/CANCELLED',
    `approval_form`       TEXT          DEFAULT NULL COMMENT '审批表单JSON',
    `remark`              VARCHAR(512)  DEFAULT NULL COMMENT '备注',
    `submit_time`         DATETIME      DEFAULT NULL COMMENT '提交时间',
    `update_time`         DATETIME      DEFAULT NULL COMMENT '最后更新时间',
    `order_id`            VARCHAR(64)   DEFAULT NULL COMMENT '关联差旅单ID',
    PRIMARY KEY (`process_instance_id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_order_id` (`order_id`),
    KEY `idx_order_submit` (`order_id`, `submit_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '差旅审批记录';

CREATE TABLE IF NOT EXISTS `user_profile` (
    `user_id`       VARCHAR(64)  NOT NULL COMMENT '用户ID',
    `base_city`     VARCHAR(128) DEFAULT NULL COMMENT '常驻城市',
    `level`         VARCHAR(16)  DEFAULT NULL COMMENT '职级，如 P5/P6/P7/P8',
    `name_pinyin`   VARCHAR(128) DEFAULT NULL COMMENT '姓名拼音（大写，姓在前名在后，空格分隔），如 ZHANG SAN，用于酒店预订',
    `email`         VARCHAR(128) DEFAULT NULL COMMENT '用户邮箱，用于酒店预订下单联系人',
    `chinese_name`  VARCHAR(64)  DEFAULT NULL COMMENT '中文姓名，如 张三，用于机票预订乘客信息',
    `id_type`       INT          DEFAULT NULL COMMENT '证件类型（0-身份证 1-护照 2-其他 3-回乡证 4-军官证 5-警官证 6-港澳通行证 7-台胞证 8-台湾通行证 9-外国人永久居留身份证）',
    `id_number`     VARCHAR(64)  DEFAULT NULL COMMENT '证件号码（身份证/护照等），用于机票预订',
    `phone`         VARCHAR(32)  DEFAULT NULL COMMENT '手机号，用于机票预订联系人',
    `gender`        VARCHAR(4)   DEFAULT NULL COMMENT '性别：M-男，F-女',
    PRIMARY KEY (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户档案';

CREATE TABLE IF NOT EXISTS `user_account` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '自增主键',
    `user_id`      VARCHAR(64)  NOT NULL COMMENT '关联 user_profile.user_id',
    `username`     VARCHAR(64)  NOT NULL COMMENT '登录账号',
    `password`     VARCHAR(128) NOT NULL COMMENT '登录密码（Bcrypt 加密）',
    `real_name`    VARCHAR(64)  DEFAULT NULL COMMENT '用户真实姓名',
    `role`         VARCHAR(16)  NOT NULL DEFAULT 'USER' COMMENT '角色: USER 普通用户 / ADMIN 管理员',
    `created_time` DATETIME     DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_id`  (`user_id`),
    UNIQUE KEY `uk_username` (`username`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户登录账号表';


-- ============================================================
-- 对话与消息历史（前端历史会话展示）
-- ============================================================

CREATE TABLE IF NOT EXISTS `chat_conversation` (
    `conversation_id` VARCHAR(64)  NOT NULL COMMENT '会话ID（同前端 sessionId）',
    `user_id`         VARCHAR(64)  NOT NULL COMMENT '用户ID',
    `title`           VARCHAR(256) NOT NULL DEFAULT '新对话' COMMENT '会话标题',
    `created_at`      DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`      DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
    `deleted`         TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除标志',
    PRIMARY KEY (`conversation_id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_updated_at` (`updated_at`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '对话会话';

CREATE TABLE IF NOT EXISTS `chat_message` (
    `message_id`      VARCHAR(64)  NOT NULL COMMENT '消息ID',
    `conversation_id` VARCHAR(64)  NOT NULL COMMENT '会话ID',
    `role`            VARCHAR(32)  NOT NULL COMMENT '角色：user/agent/system',
    `content`         TEXT         DEFAULT NULL COMMENT '消息内容',
    `agent_name`      VARCHAR(128) DEFAULT NULL COMMENT 'Agent名称（role=agent 时）',
    `extra`           JSON         DEFAULT NULL COMMENT '扩展信息（进度快照/推荐问题等）',
    `feedback`        VARCHAR(16)  DEFAULT NULL COMMENT '用户反馈：LIKE 点赞 / DISLIKE 点踩 / NULL 未反馈',
    `feedback_at`     DATETIME     DEFAULT NULL COMMENT '反馈时间',
    `created_at`      DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `deleted`         TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除标志',
    PRIMARY KEY (`message_id`),
    KEY `idx_conversation_id` (`conversation_id`),
    KEY `idx_created_at` (`created_at`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '对话消息';


-- ============================================================
-- Agent 预订记录（机票 / 酒店 / 火车票等，兼容多预订平台）
-- ============================================================

CREATE TABLE IF NOT EXISTS `booking_record` (
    `id`                BIGINT        NOT NULL AUTO_INCREMENT COMMENT '自增主键',
    `booking_id`        VARCHAR(64)   NOT NULL COMMENT '内部预订单号（系统生成，全局唯一）',
    `user_id`           VARCHAR(64)   NOT NULL COMMENT '用户ID',
    `conversation_id`   VARCHAR(64)   DEFAULT NULL COMMENT '关联会话ID（chat_conversation.conversation_id）',
    `travel_order_id`    VARCHAR(64)   DEFAULT NULL COMMENT '关联差旅单ID（travel_order.order_id，可为空）',
    `biz_type`          VARCHAR(16)   NOT NULL COMMENT '预订业务类型: FLIGHT/HOTEL/TRAIN/TICKET/CRUISE/VACATION',
    `platform`          VARCHAR(32)   NOT NULL COMMENT '预订平台: tuniu / rolling-go-hotel / flight-manager 等',
    `external_order_no` VARCHAR(128)  DEFAULT NULL COMMENT '外部平台主订单号',
    `status`            VARCHAR(32)   NOT NULL DEFAULT 'CREATED' COMMENT '统一预订状态: CREATED/PENDING_PAYMENT/PAID/CONFIRMED/COMPLETED/CANCELLED/REFUNDED/FAILED',
    `external_status`   VARCHAR(64)   DEFAULT NULL COMMENT '外部平台原始状态码/文案（保留平台原值）',
    `payment_status`    VARCHAR(32)   DEFAULT NULL COMMENT '支付状态: UNPAID/PAID/REFUNDED',
    `title`             VARCHAR(256)  DEFAULT NULL COMMENT '预订标题（如“北京→上海 MU5101”或酒店名）',
    `total_amount`      DECIMAL(12,2) DEFAULT NULL COMMENT '订单总金额（元）',
    `currency`          VARCHAR(8)    DEFAULT 'CNY' COMMENT '币种',
    `contact_name`      VARCHAR(64)   DEFAULT NULL COMMENT '联系人姓名',
    `contact_phone`     VARCHAR(32)   DEFAULT NULL COMMENT '联系人手机号',
    `start_time`        DATETIME      DEFAULT NULL COMMENT '服务开始时间（出发/入住时间）',
    `end_time`          DATETIME      DEFAULT NULL COMMENT '服务结束时间（到达/离店时间）',
    `detail`            JSON          DEFAULT NULL COMMENT '平台原始/明细信息JSON（航班号、房型、乘客、行程等）',
    `remark`            VARCHAR(512)  DEFAULT NULL COMMENT '备注',
    `booked_at`         DATETIME      DEFAULT NULL COMMENT '下单时间',
    `created_at`        DATETIME      DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`        DATETIME      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`           TINYINT       NOT NULL DEFAULT 0 COMMENT '逻辑删除标志',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_booking_id` (`booking_id`),
    UNIQUE KEY `uk_platform_order` (`platform`, `biz_type`, `external_order_no`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_user_biz` (`user_id`, `biz_type`),
    KEY `idx_travel_order_id` (`travel_order_id`),
    KEY `idx_status` (`status`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'Agent预订记录（机票/酒店/火车票等，兼容多平台）';



-- ============================================================
-- 测试数据（本地开发/演示用，生产环境按需清空）
-- ============================================================




