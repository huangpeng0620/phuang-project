package com.phuang.controller;

import com.alibaba.fastjson2.JSONObject;
import io.agentscope.core.skill.AgentSkill;
import io.agentscope.core.skill.repository.ClasspathSkillRepository;
import io.agentscope.core.skill.repository.mysql.MysqlSkillRepository;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

/**
 *
 * @description AgentSkillRepositoryController
 * @author huangpeng
 * @since 2026/12/28
 */
@RestController
@RequestMapping("skill/repository/test")
public class AgentSkillRepositoryController {

    @Resource
    private MysqlSkillRepository mysqlSkillRepository;

    @GetMapping("classpathSkillRepository")
    public void classpathSkillRepository() throws IOException {
        ClasspathSkillRepository classpathSkillRepository = new ClasspathSkillRepository("skills");
        AgentSkill skill = classpathSkillRepository.getSkill("resume-screening");
        System.out.println("==============" + JSONObject.toJSONString(skill));
    }

    @GetMapping("mysqlSkillRepository")
    public void mysqlSkillRepository() throws IOException {
        ClasspathSkillRepository classpathSkillRepository = new ClasspathSkillRepository("skills");
        AgentSkill skill = classpathSkillRepository.getSkill("resume-screening");
        if (skill != null) {
            mysqlSkillRepository.save(List.of(skill), true);
        }
    }

}
