package com.phuang.bussiness.apikey.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.phuang.bussiness.apikey.entity.UserApiKeyEntry;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户 API Key Mapper
 */
@Mapper
public interface UserApiKeyMapper extends BaseMapper<UserApiKeyEntry> {
}
