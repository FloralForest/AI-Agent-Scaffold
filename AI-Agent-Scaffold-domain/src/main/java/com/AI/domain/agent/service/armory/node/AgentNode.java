package com.AI.domain.agent.service.armory.node;

import cn.bugstack.wrench.design.framework.tree.StrategyHandler;
import com.AI.domain.agent.model.entity.ArmoryCommandEntity;
import com.AI.domain.agent.model.valobj.AiAgentConfigTableVO;
import com.AI.domain.agent.model.valobj.AiAgentRegisterVO;
import com.AI.domain.agent.service.armory.AbstractArmorySupport;
import com.AI.domain.agent.service.armory.factory.DefaultArmoryFactory;
import com.AI.domain.agent.service.armory.matter.patch.MySpringAI;
import com.AI.domain.agent.service.chat.ChatProgressObserver;
import com.google.adk.agents.LlmAgent;
import com.google.adk.models.springai.SpringAI;
import io.reactivex.rxjava3.core.Maybe;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 基础 Agent 装配节点：把共享 ChatModel 和配置中的指令封装成 ADK LlmAgent，按名称存入上下文。
 * 完成后路由到 AgentWorkflowNode 选择工作流类型。
 */
@Slf4j
@Service
public class AgentNode extends AbstractArmorySupport {

    @Resource
    private AgentWorkflowNode agentWorkflowNode;

    @Override
    protected AiAgentRegisterVO doApply(ArmoryCommandEntity requestParameter, DefaultArmoryFactory.DynamicContext dynamicContext) throws Exception {
        log.info("Ai Agent 装配操作 - AgentNode");

        // 1. 上下文获取数据
        ChatModel chatModel = dynamicContext.getChatModel();

        AiAgentConfigTableVO aiAgentConfigTableVO = requestParameter.getAiAgentConfigTableVO();
        List<AiAgentConfigTableVO.Module.Agent> agents = aiAgentConfigTableVO.getModule().getAgents();

        for (AiAgentConfigTableVO.Module.Agent agentConfig : agents) {
            LlmAgent agent = LlmAgent.builder()
                    .name(agentConfig.getName())
                    .description(agentConfig.getDescription())
                    .model(new MySpringAI(chatModel))
                    .instruction(agentConfig.getInstruction())
                    .outputKey(agentConfig.getOutputKey())
                    .beforeAgentCallback(context -> {
                        ChatProgressObserver.report(context, true);
                        return Maybe.empty();
                    })
                    .afterAgentCallback(context -> {
                        ChatProgressObserver.report(context, false);
                        return Maybe.empty();
                    })
                    .build();

            dynamicContext.getAgentGroup().put(agentConfig.getName(), agent);
        }

        return router(requestParameter, dynamicContext);
    }

    @Override
    public StrategyHandler<ArmoryCommandEntity, DefaultArmoryFactory.DynamicContext, AiAgentRegisterVO> get(ArmoryCommandEntity requestParameter, DefaultArmoryFactory.DynamicContext dynamicContext) throws Exception {
        // 基础 Agent 建好后，由工作流节点决定循环、并行或串行组合方式。
        return agentWorkflowNode;
    }

}
