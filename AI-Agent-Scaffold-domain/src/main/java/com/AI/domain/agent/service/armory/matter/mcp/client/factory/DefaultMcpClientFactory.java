package com.AI.domain.agent.service.armory.matter.mcp.client.factory;

import com.AI.domain.agent.model.valobj.AiAgentConfigTableVO;
import com.AI.domain.agent.service.armory.matter.mcp.client.ToolMcpCreateService;
import com.AI.domain.agent.service.armory.matter.mcp.client.impl.LocalToolMcpCreateService;
import com.AI.domain.agent.service.armory.matter.mcp.client.impl.SSEToolMcpCreateService;
import com.AI.domain.agent.service.armory.matter.mcp.client.impl.StdioToolMcpCreateService;
import com.AI.types.enums.ResponseCode;
import com.AI.types.exception.AppException;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class DefaultMcpClientFactory {

    @Resource
    private LocalToolMcpCreateService localToolMcpCreateService;

    @Resource
    private SSEToolMcpCreateService sseToolMcpCreateService;

    @Resource
    private StdioToolMcpCreateService stdioToolMcpCreateService;

    public ToolMcpCreateService getToolMcpCreateService(AiAgentConfigTableVO.Module.ChatModel.ToolMcp toolMcp) {
        if (null != toolMcp.getLocal()) return localToolMcpCreateService;
        if (null != toolMcp.getSse()) return sseToolMcpCreateService;
        if (null != toolMcp.getStdio()) return stdioToolMcpCreateService;
        throw new AppException(ResponseCode.NOT_FOUND_METHOD.getCode(), ResponseCode.NOT_FOUND_METHOD.getInfo());
    }

}
