package com.AI.test.domain.agent;

import com.AI.domain.agent.model.valobj.AiAgentRegisterVO;
import com.AI.domain.agent.service.IChatService;
import com.AI.domain.agent.service.armory.factory.DefaultArmoryFactory;
import com.AI.domain.agent.service.armory.matter.patch.MySpringAI;
import com.AI.domain.agent.service.chat.ChatService;
import com.AI.trigger.http.AgentServiceController;
import com.AI.types.exception.AppException;
import com.google.adk.agents.LlmAgent;
import com.google.adk.models.BaseLlm;
import com.google.adk.models.BaseLlmConnection;
import com.google.adk.models.LlmRequest;
import com.google.adk.models.LlmResponse;
import com.google.adk.runner.InMemoryRunner;
import com.google.genai.types.Content;
import com.google.genai.types.Part;
import io.reactivex.rxjava3.core.Flowable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("本地聊天离线回归，不调用真实模型")
@Timeout(15)
class LocalChatRegressionTest {
    private ChatService service;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<LlmRequest> lastRequest = new AtomicReference<>();

    @BeforeEach
    void prepare() {
        service = new ChatService();
        DefaultArmoryFactory factory = mock(DefaultArmoryFactory.class);
        ReflectionTestUtils.setField(service, "defaultArmoryFactory", factory);
        for (String id : List.of("A", "B")) {
            BaseLlm model = new BaseLlm("offline") {
                @Override
                public Flowable<LlmResponse> generateContent(LlmRequest request, boolean stream) {
                    calls.incrementAndGet();
                    lastRequest.set(request);
                    return Flowable.just(LlmResponse.builder()
                            .content(Content.fromParts(Part.fromText("离线测试回答"))).build());
                }

                @Override
                public BaseLlmConnection connect(LlmRequest request) {
                    throw new UnsupportedOperationException("不使用在线连接");
                }
            };
            InMemoryRunner runner = new InMemoryRunner(LlmAgent.builder().name("agent_" + id).model(model).build(), "app_" + id);
            when(factory.getAiAgentRegisterVO(id)).thenReturn(AiAgentRegisterVO.builder()
                    .agentId(id).appName("app_" + id).runner(runner).build());
        }
    }

    @Test
    @DisplayName("显式新建会话返回不同编号")
    void explicitCreationIsFresh() {
        assertThat(service.createSession("A", "learner"))
                .isNotEqualTo(service.createSession("A", "learner"));
    }

    @Test
    @DisplayName("显式复用会话保留上一轮上下文")
    void conversationKeepsContext() {
        String session = service.createSession("A", "learner");
        service.handleMessage("A", "learner", session, "请记住：蓝色");
        service.handleMessage("A", "learner", session, "刚才是什么颜色？");
        assertThat(lastRequest.get().contents().stream()
                .flatMap(content -> content.parts().orElse(List.of()).stream())
                .map(part -> part.text().orElse(""))).anyMatch(text -> text.contains("蓝色"));
        assertThat(calls).hasValue(2);
    }

    @Test
    @DisplayName("旧的三参数调用按用户和智能体隔离默认会话")
    void defaultSessionsAreAgentScoped() {
        assertThat(service.handleMessage("A", "learner", "问题一")).contains("离线测试回答");
        assertThat(service.handleMessage("B", "learner", "问题二")).contains("离线测试回答");
        assertThat(service.handleMessage("A", "learner", "继续")).contains("离线测试回答");
        assertThat(calls).hasValue(3);
    }

    @Test
    @DisplayName("不属于当前智能体或用户的会话在调用模型前被拒绝")
    void rejectsForeignSession() {
        String session = service.createSession("A", "learner");
        assertThatThrownBy(() -> service.handleMessage("B", "learner", session, "你好"))
                .isInstanceOfSatisfying(AppException.class, error -> assertThat(error.getCode()).isEqualTo("0002"));
        assertThatThrownBy(() -> service.handleMessage("A", "another-user", session, "你好"))
                .isInstanceOf(AppException.class);
        assertThat(calls).hasValue(0);
    }

    @Test
    @DisplayName("Controller 使用 Spring 能识别的 Resource 注解")
    void controllerDependencyIsInjected() {
        IChatService chat = mock(IChatService.class);
        when(chat.queryAiAgentConfigList()).thenReturn(List.of());
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(IChatService.class, () -> chat);
            context.registerBean(AgentServiceController.class);
            context.refresh();
            assertThat(context.getBean(AgentServiceController.class).queryAiAgentConfigList().getCode()).isEqualTo("0000");
        }
    }

    @Test
    @DisplayName("图片适配器也能处理只有文本的聊天")
    void customAdapterSupportsText() {
        ChatModel chat = mock(ChatModel.class);
        when(chat.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("文本正常")))));
        LlmRequest request = LlmRequest.builder().model("offline")
                .contents(List.of(Content.fromParts(Part.fromText("你好")))).build();
        LlmResponse response = new MySpringAI(chat).generateContent(request, false).blockingFirst();
        assertThat(response.content().orElseThrow().parts().orElseThrow().get(0).text()).contains("文本正常");
    }

    @Test
    @DisplayName("开发环境沿用原来的单智能体配置，不保留额外 local 配置")
    void devUsesOriginalAgentConfiguration() {
        assertThat(yaml("application.yml").getProperty("spring.profiles.active")).isEqualTo("dev");
        assertThat(yaml("application-dev.yml").getProperty("spring.config.import[0]"))
                .isEqualTo("classpath:agent/only-one-agent.yml");
        assertThat(new ClassPathResource("application-local.yml").exists()).isFalse();
        assertThat(new ClassPathResource("agent/local-agent.yml").exists()).isFalse();
    }

    @Test
    @DisplayName("Agent 配置从运行环境读取凭据，保留百度搜索和地图入口")
    void agentCredentialsAreExternal() {
        for (String file : List.of("only-one-agent.yml", "test-agent.yml", "parallel-research-app.yml")) {
            Properties properties = yaml("agent/" + file);
            assertThat(properties.stringPropertyNames().stream().filter(key -> key.endsWith(".api-key")))
                    .isNotEmpty().allSatisfy(key -> assertThat(properties.getProperty(key)).isEqualTo("${AI_API_KEY}"));
            assertThat(properties.values()).contains("sse?api_key=${BAIDU_SEARCH_API_KEY}");
        }
        assertThat(yaml("agent/test-agent.yml").values()).contains("sse?ak=${BAIDU_MAP_AK}");
    }

    private Properties yaml(String path) {
        // 只解析本地配置，不启动 Spring Boot，也不连接模型或 MCP。
        YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
        factory.setResources(new ClassPathResource(path));
        return factory.getObject();
    }
}
