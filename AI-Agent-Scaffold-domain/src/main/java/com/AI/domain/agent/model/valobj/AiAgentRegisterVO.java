package com.AI.domain.agent.model.valobj;

import com.google.adk.runner.InMemoryRunner;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Ai Agent 智能体注册值对象
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiAgentRegisterVO {
    /**
     * 智能体名称
     * */
    private String appName;

    /**
     * 智能体ID
     * */
    private String agentId;

    /**
     * 智能体名称
     * */
    private String agentName;


    /**
     * 智能体描述
     */
    private String agentDesc;

    /** 最终答复 Agent 名称，不是工作区 agentId；用于隔离工作流内部输出。 */
    private String responseAgentName;

    /**
     * 智能体执行对象
     */
    private InMemoryRunner runner;

}
