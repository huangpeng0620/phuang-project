package com.phuang.bussiness.apikey.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用户第三方 API Key 实体（加密存储）
 *
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("user_api_key")
public class UserApiKeyEntry {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String userId;

    private String provider;

    /** AES 加密后的 API Key（Base64 编码） */
    private String apiKeyEnc;

    public UserApiKeyEntry(String userId, String provider, String apiKeyEnc) {
        this.userId = userId;
        this.provider = provider;
        this.apiKeyEnc = apiKeyEnc;
    }

}
