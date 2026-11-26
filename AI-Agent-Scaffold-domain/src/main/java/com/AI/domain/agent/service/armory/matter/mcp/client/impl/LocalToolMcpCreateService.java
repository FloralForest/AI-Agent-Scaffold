package com.AI.domain.agent.service.armory.matter.mcp.client.impl;

import com.AI.domain.agent.model.valobj.AiAgentConfigTableVO;
import com.AI.domain.agent.service.armory.matter.mcp.client.ToolMcpCreateService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.context.ApplicationContext;

@Slf4j
@Service
public class LocalToolMcpCreateService implements ToolMcpCreateService {
    @Resource
    protected ApplicationContext applicationContext;

    @Override
    public ToolCallback[] buildToolCallback(AiAgentConfigTableVO.Module.ChatModel.ToolMcp toolMcp) {
        AiAgentConfigTableVO.Module.ChatModel.ToolMcp.LocalParameters local = toolMcp.getLocal();

        ToolCallbackProvider localToolCallbackProvider = (ToolCallbackProvider) applicationContext.getBean(local.getName());
        log.info("Tool Local MCP Initialized {}", local.getName());

        return localToolCallbackProvider.getToolCallbacks();
    }
}
