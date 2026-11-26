package com.AI.domain.agent.service.chat;

/** 公共进度只包含白名单步骤和状态，不携带任何模型或工具内容。 */
public record ChatProgress(int id, String stage, String status) {
}
