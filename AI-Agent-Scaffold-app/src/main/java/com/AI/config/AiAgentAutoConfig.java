package com.AI.config;

import com.AI.domain.agent.model.valobj.properties.AiAgentAutoConfigProperties;
import com.AI.domain.agent.service.IArmoryService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;

/**
 * 应用启动后的智能体装配入口：绑定 YAML 配置，并把配置表交给领域装配服务。
 * 当前监听器没有根据配置中的 enabled 字段跳过装配。
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(AiAgentAutoConfigProperties.class)
public class AiAgentAutoConfig implements ApplicationListener<ApplicationReadyEvent> {
    @Resource
    private AiAgentAutoConfigProperties aiAgentAutoConfigProperties;

    @Resource
    private IArmoryService armoryService;

    @Override
    public void onApplicationEvent(@NotNull ApplicationReadyEvent event) {
        try {
            // 配置包含模型和 MCP 密钥，启动日志只记录数量，不序列化完整配置。
            log.info("Ai Agent 开始装配，智能体数量：{}", aiAgentAutoConfigProperties.getTables().size());

            // 装配操作
            armoryService.acceptArmoryAgents(new ArrayList<>(aiAgentAutoConfigProperties.getTables().values()));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
