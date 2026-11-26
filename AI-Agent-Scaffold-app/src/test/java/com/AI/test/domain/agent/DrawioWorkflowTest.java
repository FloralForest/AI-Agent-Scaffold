package com.AI.test.domain.agent;

import com.AI.domain.agent.model.entity.ArmoryCommandEntity;
import com.AI.domain.agent.model.valobj.AiAgentConfigTableVO;
import com.AI.domain.agent.model.valobj.AiAgentRegisterVO;
import com.AI.domain.agent.model.valobj.properties.AiAgentAutoConfigProperties;
import com.AI.domain.agent.service.armory.factory.DefaultArmoryFactory;
import com.AI.domain.agent.service.armory.node.AgentNode;
import com.AI.domain.agent.service.armory.node.AgentWorkflowNode;
import com.AI.domain.agent.service.armory.node.RunnerNode;
import com.AI.domain.agent.service.armory.node.workflow.LoopAgentNode;
import com.AI.domain.agent.service.armory.node.workflow.ParallelAgentNode;
import com.AI.domain.agent.service.armory.node.workflow.SequentialAgentNode;
import com.AI.domain.agent.service.chat.ChatService;
import com.AI.domain.agent.service.chat.ChatProgress;
import com.AI.trigger.http.ChatProgressController;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

@DisplayName("绘图工作流离线回归：真实 YAML/装配/ADK 执行，模型替身，不连接 MCP")
@Timeout(20)
class DrawioWorkflowTest {
    private static final String XML = "<mxfile><diagram name=\"审批\"><mxGraphModel><root>"
            + "<mxCell id=\"0\"/><mxCell id=\"1\" parent=\"0\"/>"
            + "</root></mxGraphModel></diagram></mxfile>";

    @Test
    @DisplayName("真实工作流顺序、并行状态与两轮循环；接口只返回最终 JSON，同会话可再补充")
    void executesWorkflowAndOnlyReturnsFinalResponse() throws Exception {
        AiAgentConfigTableVO config = config();
        AtomicBoolean clarify = new AtomicBoolean(false);
        Map<String, Integer> calls = new ConcurrentHashMap<>();
        try (AnnotationConfigApplicationContext context = nodes()) {
            AiAgentRegisterVO registered = assemble(context, config, model(clarify, calls));
            ChatService service = service(registered);
            String sessionId = service.createSession("100004", "learner");
            List<String> replies = service.handleMessage("100004", "learner", sessionId, "绘制审批流程");
            assertThat(replies).hasSize(1);
            assertThat(new ObjectMapper().readTree(replies.get(0)).path("content").asText()).isEqualTo(repairedXml());
            assertThat(calls).containsExactlyInAnyOrderEntriesOf(Map.of(
                    "planner", 1, "draft", 1, "logic", 2, "layout", 2, "repair", 2, "response", 1));

            // 下一轮覆盖旧计划/旧 XML；不能把上一轮已完成的图再次当成本轮结果。
            clarify.set(true);
            replies = service.handleMessage("100004", "learner", sessionId, "再画另一张，步骤稍后提供");
            assertThat(replies).containsExactly("{\"type\":\"user\",\"content\":\"请补充业务步骤\"}");
            assertThat(calls.get("response")).isEqualTo(2);

            assertThat(service.handleMessageStream("100004", "learner", sessionId, "继续补充")
                    .toList().blockingGet()).isNotEmpty().allMatch(event -> event.author().equals("drawioResponse"));
            registered.getRunner().close().blockingAwait();
        }
    }

    @Test
    @DisplayName("回调来自真实 ADK：计划先开始、两轮检查分别有编号，只返回最终答案")
    void reportsProgressFromRealRunner() throws Exception {
        Map<String, Integer> calls = new ConcurrentHashMap<>();
        List<ChatProgress> stages = new CopyOnWriteArrayList<>();
        AtomicBoolean accepted = new AtomicBoolean();
        try (AnnotationConfigApplicationContext context = nodes()) {
            AiAgentRegisterVO registered = assemble(context, config(), model(new AtomicBoolean(), calls));
            ChatService service = service(registered);
            String sessionId = service.createSession("100004", "learner");
            List<String> replies = service.handleMessageWithProgress("100004", "learner", sessionId, "绘制审批流程",
                    () -> accepted.set(true), stage -> {
                        assertThat(accepted).isTrue();
                        if (stage.stage().equals("plan") && stage.status().equals("running")) assertThat(calls).isEmpty();
                        stages.add(stage);
                    });
            assertThat(replies).hasSize(1);
            assertThat(stages).hasSize(18);
            assertThat(stages.get(0)).isEqualTo(new ChatProgress(1, "plan", "running"));
            assertThat(stages.get(17)).isEqualTo(new ChatProgress(9, "format", "finished"));
            assertThat(stages.stream().filter(step -> step.stage().equals("logic-review") && step.status().equals("running")))
                    .hasSize(2).extracting(ChatProgress::id).doesNotHaveDuplicates();
            for (ChatProgress step : stages.stream().filter(item -> item.status().equals("running")).toList()) {
                assertThat(stages).contains(new ChatProgress(step.id(), step.stage(), "finished"));
            }
            registered.getRunner().close().blockingAwait();
        }
    }

    @Test
    @DisplayName("进度接口在模型结束前写出 NDJSON，并且不把计划正文发给页面")
    void streamsProgressBeforeFinalResult() throws Exception {
        var executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
        CountDownLatch modelEntered = new CountDownLatch(1);
        CountDownLatch releaseModel = new CountDownLatch(1);
        try (AnnotationConfigApplicationContext context = nodes()) {
            Map<String, Integer> calls = new ConcurrentHashMap<>();
            ChatModel delegate = model(new AtomicBoolean(), calls);
            ChatModel delayed = mock(ChatModel.class);
            when(delayed.call(any(Prompt.class))).thenAnswer(invocation -> {
                modelEntered.countDown();
                assertThat(releaseModel.await(5, TimeUnit.SECONDS)).isTrue();
                return delegate.call(invocation.getArgument(0, Prompt.class));
            });
            AiAgentRegisterVO registered = assemble(context, config(), delayed);
            ChatService service = service(registered);
            String sessionId = service.createSession("100004", "learner");
            ObjectMapper json = new ObjectMapper();
            var mvc = MockMvcBuilders.standaloneSetup(new ChatProgressController(service, executor, json)).build();
            MvcResult response = mvc.perform(post("/api/v1/chat_progress").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("agentId", "100004", "userId", "learner",
                            "sessionId", sessionId, "message", "绘制审批图"))))
                    .andExpect(request().asyncStarted()).andReturn();
            assertThat(modelEntered.await(4, TimeUnit.SECONDS)).isTrue();
            assertThat(response.getResponse().getContentAsString()).contains("\"accepted\"", "\"plan\"").doesNotContain("\"result\"");
            releaseModel.countDown();
            String body = mvc.perform(asyncDispatch(response)).andReturn().getResponse().getContentAsString();
            assertThat(response.getResponse().getContentType()).startsWith("application/x-ndjson");
            assertThat(body).doesNotContain("drawio_plan", "修改页面标题");
            JsonNode result = json.readTree(body.lines().reduce((first, second) -> second).orElseThrow());
            assertThat(result.path("kind").asText()).isEqualTo("result");
            assertThat(json.readTree(result.path("content").asText()).path("type").asText()).isEqualTo("drawio");
            assertThat(calls.get("planner")).isEqualTo(1);
            registered.getRunner().close().blockingAwait();
        } finally {
            releaseModel.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("不配置最终答复 Agent 时，保持原有的全部文本返回方式")
    void unconfiguredFilterPreservesExistingBehavior() throws Exception {
        AiAgentConfigTableVO config = config();
        config.getModule().getRunner().setResponseAgentName(null);
        try (AnnotationConfigApplicationContext context = nodes()) {
            AiAgentRegisterVO registered = assemble(context, config, model(new AtomicBoolean(), new ConcurrentHashMap<>()));
            ChatService service = service(registered);
            assertThat(service.handleMessage("100004", "learner", service.createSession("100004", "learner"), "审批"))
                    .hasSize(9);
            assertThatThrownBy(() -> service.handleMessageWithProgress("100004", "learner",
                    service.createSession("100004", "learner"), "审批",
                    () -> { throw new AssertionError("未指定最终答复，不应启动"); },
                    stage -> { throw new AssertionError("未指定最终答复，不应发进度"); }))
                    .isInstanceOf(com.AI.types.exception.AppException.class);
            registered.getRunner().close().blockingAwait();
        }
    }

    @Test
    @DisplayName("最终答复名称必须属于入口工作流，拼错时装配失败")
    void rejectsMissingResponseAgent() {
        AiAgentConfigTableVO config = config();
        for (String name : List.of("missingAgent", "drawioReview")) {
            config.getModule().getRunner().setResponseAgentName(name);
            try (AnnotationConfigApplicationContext context = nodes()) {
                assertThatThrownBy(() -> assemble(context, config, model(new AtomicBoolean(), new ConcurrentHashMap<>())))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("最终答复必须为当前工作流内的 LLM 智能体");
            }
        }
    }

    private AiAgentConfigTableVO config() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("agent/agent-draw-io.yml"));
        return new Binder(new MapConfigurationPropertySource(yaml.getObject()))
                .bind("ai.agent.config", Bindable.of(AiAgentAutoConfigProperties.class)).get().getTables().get("testAgent04");
    }

    private AnnotationConfigApplicationContext nodes() {
        // 从 AgentNode 开始：跳过 AiApiNode/ChatModelNode，不初始化网络客户端。
        return new AnnotationConfigApplicationContext(AgentNode.class, AgentWorkflowNode.class,
                LoopAgentNode.class, ParallelAgentNode.class, SequentialAgentNode.class, RunnerNode.class);
    }

    private AiAgentRegisterVO assemble(AnnotationConfigApplicationContext context, AiAgentConfigTableVO config, ChatModel model) throws Exception {
        DefaultArmoryFactory.DynamicContext dynamic = new DefaultArmoryFactory.DynamicContext();
        dynamic.setChatModel(model);
        return context.getBean(AgentNode.class).apply(ArmoryCommandEntity.builder().aiAgentConfigTableVO(config).build(), dynamic);
    }

    private ChatService service(AiAgentRegisterVO registered) {
        ChatService service = new ChatService();
        DefaultArmoryFactory factory = mock(DefaultArmoryFactory.class);
        when(factory.getAiAgentRegisterVO("100004")).thenReturn(registered);
        ReflectionTestUtils.setField(service, "defaultArmoryFactory", factory);
        return service;
    }

    private ChatModel model(AtomicBoolean clarify, Map<String, Integer> calls) {
        ChatModel model = mock(ChatModel.class);
        AtomicReference<String> currentXml = new AtomicReference<>(XML);
        when(model.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            String system = prompt.getSystemMessage().getText();
            String role;
            String text;
            if (system.contains("你是绘图需求分析员")) {
                role = "planner";
                text = clarify.get() ? "{\"status\":\"clarify\",\"question\":\"请补充业务步骤\"}" : "{\"status\":\"ready\",\"plan\":\"审批\"}";
            } else {
                // 这些断言由真实 ADK 占位符展开触发；不是自行拼装一条假流水线。
                assertThat(system).doesNotContain("{drawio_plan}", "{drawio_xml}", "{drawio_logic_review}", "{drawio_layout_review}");
                assertThat(system).contains(clarify.get() ? "clarify" : "ready");
                if (system.contains("这是内部初稿")) {
                    role = "draft";
                    currentXml.set(XML);
                    text = clarify.get() ? "SKIP" : XML;
                } else if (system.contains("不沿用历史结论")) {
                    role = "logic";
                    assertThat(system).contains(clarify.get() ? "SKIP" : currentXml.get());
                    // 第一轮报错，修正后第二轮通过，确认循环确实读取了新 XML。
                    text = clarify.get() ? "SKIP" : calls.getOrDefault("logic", 0) == 0
                            ? "{\"passed\":false,\"issues\":[\"修改页面标题\"],\"review\":\"logic\"}"
                            : "{\"passed\":true,\"issues\":[],\"review\":\"logic\"}";
                } else if (system.contains("根据坐标、尺寸和折点")) {
                    role = "layout";
                    assertThat(system).contains(clarify.get() ? "SKIP" : currentXml.get());
                    text = clarify.get() ? "SKIP" : "{\"passed\":true,\"issues\":[],\"review\":\"layout\"}";
                } else if (system.contains("逐字返回当前 XML")) {
                    role = "repair";
                    if (!clarify.get()) assertThat(system).contains("\"review\":\"logic\"", "\"review\":\"layout\"");
                    text = clarify.get() ? "SKIP" : repairedXml();
                    currentXml.set(text);
                } else {
                    assertThat(system).contains("你只负责最终答复");
                    role = "response";
                    text = new ObjectMapper().writeValueAsString(Map.of("type", clarify.get() ? "user" : "drawio",
                            "content", clarify.get() ? "请补充业务步骤" : currentXml.get()));
                    // 固定字段顺序，便于明确验证接口没有混入任何中间文本。
                    text = clarify.get() ? "{\"type\":\"user\",\"content\":\"请补充业务步骤\"}" : text;
                }
            }
            calls.merge(role, 1, Integer::sum);
            return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
        });
        return model;
    }

    private static String repairedXml() {
        return XML.replace("name=\"审批\"", "name=\"审批修正版\"");
    }
}
