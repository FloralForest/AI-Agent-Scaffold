package com.AI.domain.agent.service;

import com.AI.domain.agent.model.entity.ChatCommandEntity;
import com.AI.domain.agent.model.valobj.AiAgentConfigTableVO;
import com.AI.domain.agent.service.chat.ChatProgress;
import com.google.adk.events.Event;
import io.reactivex.rxjava3.core.Flowable;

import java.util.List;
import java.util.function.Consumer;

public interface IChatService {
    List<AiAgentConfigTableVO.Agent> queryAiAgentConfigList();

    String createSession(String agentId, String userId);

    List<String> handleMessage(String agentId, String userId, String message);

    List<String> handleMessage(String agentId, String userId, String sessionId, String message);

    List<String> handleMessageWithProgress(String agentId, String userId, String sessionId, String message,
                                           Runnable onAccepted, Consumer<ChatProgress> onProgress);

    Flowable<Event> handleMessageStream(String agentId, String userId, String sessionId, String message);

    List<String> handleMessage(ChatCommandEntity chatCommandEntity);
}
