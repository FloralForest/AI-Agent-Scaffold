package com.AI.domain.agent.service.chat;

import com.google.adk.agents.CallbackContext;
import com.google.adk.agents.RunConfig;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;

public final class ChatProgressObserver implements AutoCloseable {
    // 只绑定本次 Runner 的配置实例，不按用户/Session 查找，避免旧请求或并行分支串进度。
    private static final Map<RunConfig, ChatProgressObserver> RUNS = Collections.synchronizedMap(new IdentityHashMap<>());
    private final RunConfig config = RunConfig.builder().build();
    private final Map<String, Integer> active = new HashMap<>();
    private final Consumer<ChatProgress> listener;
    private int sequence;

    ChatProgressObserver(Consumer<ChatProgress> listener) {
        this.listener = listener;
        RUNS.put(config, this);
    }

    RunConfig config() { return config; }

    public static void report(CallbackContext context, boolean started) {
        ChatProgressObserver observer = RUNS.get(context.invocationContext().runConfig());
        if (observer != null) observer.emit(context.agentName(), started);
    }

    private synchronized void emit(String agentName, boolean started) {
        String stage = switch (agentName) {
            case "drawioPlanner" -> "plan";
            case "drawioDraft" -> "draft";
            case "drawioLogicReview" -> "logic-review";
            case "drawioLayoutReview" -> "layout-review";
            case "drawioRepair" -> "repair";
            case "drawioResponse" -> "format";
            default -> "answer";
        };
        if (started) {
            int id = ++sequence;
            active.put(agentName, id);
            listener.accept(new ChatProgress(id, stage, "running"));
        } else {
            Integer id = active.remove(agentName);
            if (id != null) listener.accept(new ChatProgress(id, stage, "finished"));
        }
    }

    @Override
    public void close() { RUNS.remove(config); }
}
