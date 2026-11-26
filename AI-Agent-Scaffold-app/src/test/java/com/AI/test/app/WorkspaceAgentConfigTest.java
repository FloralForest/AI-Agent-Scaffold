package com.AI.test.app;

import com.AI.domain.agent.model.valobj.AiAgentConfigTableVO;
import com.AI.domain.agent.model.valobj.properties.AiAgentAutoConfigProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

@DisplayName("工作区 Agent 配置离线回归，不装配 Runner 或连接模型/MCP")
class WorkspaceAgentConfigTest {

    @Test
    @DisplayName("dev 同时导入聊天 100003 与流程图 100004，配置表和应用名称独立")
    void devImportsBothWorkspaceAgents() {
        // 仅运行配置加载和绑定；不加载 Application、AiAgentAutoConfig 或外部客户端。
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.location=classpath:application-dev.yml",
                        "AI_API_KEY=offline-placeholder", "BAIDU_SEARCH_API_KEY=offline-placeholder")
                .withUserConfiguration(PropertiesOnly.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    Map<String, AiAgentConfigTableVO> tables = context.getBean(AiAgentAutoConfigProperties.class).getTables();
                    assertThat(tables.keySet()).contains("testAgent03", "testAgent04");
                    AiAgentConfigTableVO conversation = tables.get("testAgent03");
                    AiAgentConfigTableVO diagram = tables.get("testAgent04");
                    assertThat(conversation.getAgent().getAgentId()).isEqualTo("100003");
                    assertThat(diagram.getAgent().getAgentId()).isEqualTo("100004");
                    assertThat(conversation.getModule().getChatModel().getToolMcpList().get(0).getSse().requestTimeoutDuration())
                            .isEqualTo(Duration.ofSeconds(5));
                    assertThat(diagram.getModule().getChatModel().getToolMcpList().get(0).getSse().requestTimeoutDuration())
                            .isEqualTo(Duration.ofSeconds(5));
                    assertThat(conversation.getAppName()).isNotEqualTo(diagram.getAppName());
                    assertThat(diagram.getModule().getRunner().getAgentName()).isEqualTo("drawioWorkflow");
                    assertThat(diagram.getModule().getRunner().getResponseAgentName()).isEqualTo("drawioResponse");
                    assertThat(conversation.getModule().getRunner().getResponseAgentName()).isNull();
                    assertThat(diagram.getModule().getAgentWorkflows()).extracting(workflow -> workflow.getType())
                            .containsExactly("parallel", "loop", "sequential");
                });
    }

    @Test
    void rejectsNonPositiveSseTimeout() {
        var sse = new AiAgentConfigTableVO.Module.ChatModel.ToolMcp.SSEServerParameters();
        assertThat(sse.requestTimeoutDuration()).isEqualTo(Duration.ofSeconds(3));
        sse.setRequestTimeout(0);
        assertThatIllegalArgumentException().isThrownBy(sse::requestTimeoutDuration);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AiAgentAutoConfigProperties.class)
    static class PropertiesOnly {
    }
}
