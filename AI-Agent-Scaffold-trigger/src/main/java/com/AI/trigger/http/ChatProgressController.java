package com.AI.trigger.http;

import com.AI.api.dto.ChatRequestDTO;
import com.AI.domain.agent.service.IChatService;
import com.AI.types.exception.AppException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@RestController
@RequestMapping("/api/v1")
@CrossOrigin(origins = "*")
@RequiredArgsConstructor
public class ChatProgressController {
    private static final MediaType NDJSON = new MediaType("application", "x-ndjson", StandardCharsets.UTF_8);
    private final IChatService chatService;
    private final ThreadPoolExecutor threadPoolExecutor;
    private final ObjectMapper objectMapper;

    @PostMapping(value = "/chat_progress", produces = "application/x-ndjson")
    public ResponseEntity<ResponseBodyEmitter> chatProgress(@RequestBody ChatRequestDTO request) {
        // 比前端 15 分钟上限略长；不修改旧接口的超时和返回格式。
        ResponseBodyEmitter emitter = new ResponseBodyEmitter(16 * 60_000L);
        AtomicBoolean closed = new AtomicBoolean();
        FutureTask<Void> task = new FutureTask<>(() -> {
            run(request, emitter, closed);
            return null;
        });
        Runnable cancel = () -> {
            if (closed.compareAndSet(false, true)) task.cancel(true);
        };
        emitter.onTimeout(() -> { cancel.run(); emitter.complete(); });
        emitter.onError(error -> cancel.run());
        emitter.onCompletion(cancel);
        threadPoolExecutor.execute(task);
        return ResponseEntity.ok().contentType(NDJSON)
                .header("Cache-Control", "no-store")
                .header("X-Accel-Buffering", "no")
                .body(emitter);
    }

    private void run(ChatRequestDTO request, ResponseBodyEmitter emitter, AtomicBoolean closed) {
        try {
            List<String> messages = chatService.handleMessageWithProgress(
                    request.getAgentId(), request.getUserId(), request.getSessionId(), request.getMessage(),
                    () -> send(emitter, closed, Map.of("kind", "accepted")),
                    stage -> send(emitter, closed, Map.of("kind", "stage", "id", stage.id(),
                            "stage", stage.stage(), "status", stage.status())));
            if (messages.isEmpty()) {
                send(emitter, closed, Map.of("kind", "error", "code", "empty_reply"));
            } else {
                // 仍是同一次 Runner 的最终可显示内容；不重新调用模型，也不发送中间 Agent 的正文。
                send(emitter, closed, Map.of("kind", "result", "content", String.join("\n", messages)));
            }
        } catch (UncheckedIOException ignored) {
            // 浏览器停止等待或连接已断开，不能保证上游模型立即取消。
        } catch (RuntimeException e) {
            if (!closed.get()) {
                boolean expired = e instanceof AppException app && "会话不存在或已失效，请新建对话".equals(app.getInfo());
                if (!expired) log.warn("智能体进度请求失败：{}", e.getClass().getSimpleName());
                try {
                    // 不回传连接异常、模型错误原文或工具数据。
                    send(emitter, closed, Map.of("kind", "error", "code", expired ? "session_expired" : "execution_failed"));
                } catch (UncheckedIOException ignored) {
                    // 连接已断开，无需再次写入。
                }
            }
        } finally {
            if (closed.compareAndSet(false, true)) emitter.complete();
        }
    }

    private void send(ResponseBodyEmitter emitter, AtomicBoolean closed, Map<String, Object> payload) {
        if (closed.get()) throw new UncheckedIOException(new IOException("Progress connection closed"));
        try {
            emitter.send(objectMapper.writeValueAsString(payload) + "\n", NDJSON);
        } catch (IOException | IllegalStateException e) {
            throw new UncheckedIOException(new IOException("Cannot send progress", e));
        }
    }
}
