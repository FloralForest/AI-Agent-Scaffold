package com.AI.domain.agent.service.chat;

import com.AI.domain.agent.model.entity.ChatCommandEntity;
import com.AI.domain.agent.model.valobj.AiAgentConfigTableVO;
import com.AI.domain.agent.model.valobj.AiAgentRegisterVO;
import com.AI.domain.agent.model.valobj.properties.AiAgentAutoConfigProperties;
import com.AI.domain.agent.service.IChatService;
import com.AI.domain.agent.service.armory.factory.DefaultArmoryFactory;
import com.AI.types.enums.ResponseCode;
import com.AI.types.exception.AppException;
import com.google.adk.agents.LlmAgent;
import com.google.adk.events.Event;
import com.google.adk.runner.InMemoryRunner;
import com.google.adk.sessions.Session;
import com.google.genai.types.Content;
import com.google.genai.types.Part;
import io.reactivex.rxjava3.core.Flowable;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Service
public class ChatService implements IChatService {
    @Resource
    private DefaultArmoryFactory defaultArmoryFactory;

    @Resource
    private AiAgentAutoConfigProperties aiAgentAutoConfigProperties;

    // 默认会话按用户和智能体共同隔离，不能把另一 Runner 的 sessionId 拿来使用。
    private final Map<SessionKey, String> userSessions = new ConcurrentHashMap<>();

    private record SessionKey(String agentId, String userId) {
    }

    @Override
    public List<AiAgentConfigTableVO.Agent> queryAiAgentConfigList() {
        Map<String, AiAgentConfigTableVO> tables = aiAgentAutoConfigProperties.getTables();

        List<AiAgentConfigTableVO.Agent> agentList = new ArrayList<>();
        if (null != tables) {
            for (AiAgentConfigTableVO vo : tables.values()) {
                if (null != vo.getAgent()) {
                    agentList.add(vo.getAgent());
                }
            }
        }

        return agentList;
    }

    @Override
    public String createSession(String agentId, String userId) {
        requireText(userId, "userId");
        AiAgentRegisterVO registered = requireAgent(agentId);
        // 显式创建必须返回新会话；不带 sessionId 的旧调用仍可复用各自的默认会话。
        String sessionId = newSession(registered, userId);
        userSessions.put(new SessionKey(agentId, userId), sessionId);
        return sessionId;
    }

    @Override
    public List<String> handleMessage(String agentId, String userId, String message) {
        requireText(userId, "userId");
        requireText(message, "message");
        AiAgentRegisterVO registered = requireAgent(agentId);
        String sessionId = userSessions.computeIfAbsent(new SessionKey(agentId, userId),
                key -> newSession(registered, userId));
        return handleMessage(agentId, userId, sessionId, message);
    }

    @Override
    public List<String> handleMessage(String agentId, String userId, String sessionId, String message) {
        requireText(message, "message");
        AiAgentRegisterVO aiAgentRegisterVO = requireSession(agentId, userId, sessionId);
        InMemoryRunner runner = aiAgentRegisterVO.getRunner();

        Content userMsg = Content.fromParts(Part.fromText(message));
        Flowable<Event> events = runner.runAsync(userId, sessionId, userMsg);

        return collectText(responseEvents(aiAgentRegisterVO, events));
    }

    @Override
    public List<String> handleMessageWithProgress(String agentId, String userId, String sessionId, String message,
                                                  Runnable onAccepted, Consumer<ChatProgress> onProgress) {
        requireText(message, "message");
        AiAgentRegisterVO registered = requireSession(agentId, userId, sessionId);
        String configuredAuthor = registered.getResponseAgentName();
        // 单 Agent 只给出自身答复；复合工作流必须显式指定最终答复节点，禁止把其他节点正文当进度返回。
        if ((configuredAuthor == null || configuredAuthor.isBlank()) && !(registered.getRunner().agent() instanceof LlmAgent)) {
            throw new AppException(ResponseCode.ILLEGAL_PARAMETER.getCode(), "进度接口要求工作流指定最终答复智能体");
        }
        String responseAuthor = configuredAuthor == null || configuredAuthor.isBlank() ? registered.getRunner().agent().name() : configuredAuthor;
        onAccepted.run();
        try (ChatProgressObserver observer = new ChatProgressObserver(onProgress)) {
            Content userMsg = Content.fromParts(Part.fromText(message));
            Flowable<Event> events = registered.getRunner().runAsync(userId, sessionId, userMsg, observer.config());
            return collectText(events.filter(event -> responseAuthor.equals(event.author()) && event.finalResponse()));
        }
    }

    @Override
    public Flowable<Event> handleMessageStream(String agentId, String userId, String sessionId, String message) {
        requireText(message, "message");
        AiAgentRegisterVO aiAgentRegisterVO = requireSession(agentId, userId, sessionId);
        InMemoryRunner runner = aiAgentRegisterVO.getRunner();

        Content userMsg = Content.fromParts(Part.fromText(message));
        return responseEvents(aiAgentRegisterVO, runner.runAsync(userId, sessionId, userMsg));
    }

    @Override
    public List<String> handleMessage(ChatCommandEntity chatCommandEntity) {
        if (chatCommandEntity == null) {
            throw new AppException(ResponseCode.ILLEGAL_PARAMETER.getCode(), "聊天请求不能为空");
        }
        AiAgentRegisterVO aiAgentRegisterVO = requireSession(chatCommandEntity.getAgentId(),
                chatCommandEntity.getUserId(), chatCommandEntity.getSessionId());

        List<Part> parts = new ArrayList<>();

        List<ChatCommandEntity.Content.Text> texts = chatCommandEntity.getTexts();
        if (null != texts && !texts.isEmpty()) {
            for (ChatCommandEntity.Content.Text text : texts) {
                parts.add(Part.fromText(text.getMessage()));
            }
        }

        List<ChatCommandEntity.Content.File> files = chatCommandEntity.getFiles();
        if (null != files && !files.isEmpty()) {
            for (ChatCommandEntity.Content.File file : files) {
                parts.add(Part.fromUri(file.getFileUri(), file.getMimeType()));
            }
        }

        List<ChatCommandEntity.Content.InlineData> inlineDatas = chatCommandEntity.getInlineDatas();
        if (null != inlineDatas && !inlineDatas.isEmpty()) {
            for (ChatCommandEntity.Content.InlineData inlineData : inlineDatas) {
                parts.add(Part.fromBytes(inlineData.getBytes(), inlineData.getMimeType()));
            }
        }

        if (parts.isEmpty()) {
            throw new AppException(ResponseCode.ILLEGAL_PARAMETER.getCode(), "消息内容不能为空");
        }
        Content content = Content.builder().role("user").parts(parts).build();

        // 获取运行体
        InMemoryRunner runner = aiAgentRegisterVO.getRunner();

        Flowable<Event> events = runner.runAsync(chatCommandEntity.getUserId(), chatCommandEntity.getSessionId(), content);

        return collectText(responseEvents(aiAgentRegisterVO, events));
    }

    private String newSession(AiAgentRegisterVO registered, String userId) {
        Session session = registered.getRunner().sessionService()
                .createSession(registered.getAppName(), userId).blockingGet();
        return session.id();
    }

    private AiAgentRegisterVO requireAgent(String agentId) {
        requireText(agentId, "agentId");
        try {
            AiAgentRegisterVO registered = defaultArmoryFactory.getAiAgentRegisterVO(agentId);
            if (registered != null) {
                return registered;
            }
        } catch (NoSuchBeanDefinitionException ignored) {
            // 对外只返回业务错误，不暴露 Spring Bean 名称和内部异常。
        }
        throw new AppException(ResponseCode.E0001.getCode(), "智能体不存在");
    }

    private AiAgentRegisterVO requireSession(String agentId, String userId, String sessionId) {
        requireText(userId, "userId");
        requireText(sessionId, "sessionId");
        AiAgentRegisterVO registered = requireAgent(agentId);
        Session session = registered.getRunner().sessionService()
                .getSession(registered.getAppName(), userId, sessionId, Optional.empty()).blockingGet();
        if (session == null) {
            throw new AppException(ResponseCode.ILLEGAL_PARAMETER.getCode(), "会话不存在或已失效，请新建对话");
        }
        return registered;
    }

    private void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new AppException(ResponseCode.ILLEGAL_PARAMETER.getCode(), field + "不能为空");
        }
    }

    private Flowable<Event> responseEvents(AiAgentRegisterVO registered, Flowable<Event> events) {
        String author = registered.getResponseAgentName();
        // 在 Runner 之后过滤：子 Agent 仍完整执行并写入会话状态，只是不向页面泄漏内部过程。
        return author == null || author.isBlank() ? events : events.filter(event -> author.equals(event.author()));
    }

    private List<String> collectText(Flowable<Event> events) {
        List<String> outputs = new ArrayList<>();
        events.blockingForEach(event -> {
            // 页面只接收可显示文本，不泄漏工具调用参数、工具结果或模型思考内容。
            if ("user".equals(event.author()) || event.partial().orElse(false)) {
                return;
            }
            event.content().ifPresent(content -> {
                String text = content.parts().orElse(List.of()).stream()
                        .filter(part -> !part.thought().orElse(false))
                        .map(part -> part.text().orElse(""))
                        .collect(Collectors.joining());
                if (!text.isBlank()) {
                    outputs.add(text);
                }
            });
        });
        return outputs;
    }

}
