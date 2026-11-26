package com.AI.domain.agent.model.valobj;

import lombok.Data;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Data
public class AiAgentConfigTableVO {

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 智能体配置
     */
    private Agent agent;

    /**
     * 智能体模块
     */
    private Module module;

    @Data
    public static class Agent {

        /**
         * 智能体ID
         */
        private String agentId;

        /**
         * 智能体名称
         */
        private String agentName;

        /**
         * 智能体描述
         */
        private String agentDesc;

    }

    @Data
    public static class Module {

        private AiApi aiApi;

        private ChatModel chatModel;

        private List<Agent> agents;

        private List<AgentWorkflow> agentWorkflows;

        private Runner runner;

        @Data
        public static class AiApi {
            private String baseUrl;
            private String apiKey;
            private String completionsPath = "/v1/chat/completions";
            private String embeddingsPath = "/v1/embeddings";

        }

        @Data
        public static class ChatModel {

            private String model;
            private List<ToolMcp> toolMcpList;
            private List<ToolSkills> toolSkillsList;

            @Data
            public static class ToolMcp {

                private SSEServerParameters sse;

                private StdioServerParameters stdio;

                private LocalParameters local;

                @Data
                public static class SSEServerParameters {
                    private String name;
                    private String baseUri;
                    private String sseEndpoint;
                    // SSE 配置以毫秒为单位，和 Stdio 的秒数配置独立。
                    private Integer requestTimeout = 3000;

                    public Duration requestTimeoutDuration() {
                        if (requestTimeout == null || requestTimeout <= 0) {
                            throw new IllegalArgumentException("SSE request-timeout must be positive (ms)");
                        }
                        return Duration.ofMillis(requestTimeout);
                    }
                }

                @Data
                public static class StdioServerParameters {
                    private String name;
                    private Integer requestTimeout = 3000;
                    private ServerParameters serverParameters;

                    @Data
                    public static class ServerParameters {
                        private String command;
                        private List<String> args;
                        private Map<String, String> env;

                    }
                }

                @Data
                public static class LocalParameters {
                    private String name;
                    private Integer requestTimeout = 3000;

                }

            }

            @Data
            public static class ToolSkills {
                /**
                 * 类型；directory（用户配置的，映射进来的）、resource（放到工程下的）
                 */
                private String type = "directory";
                /**
                 * 路径；
                 */
                private String path;
            }
        }

        @Data
        public static class Agent {
            private String name;
            private String instruction;
            private String description;
            private String outputKey;

        }

        @Data
        public static class AgentWorkflow {
            /**
             * 类型；loop、parallel、sequential
             */
            private String type;
            private String name;
            private List<String> subAgents;
            private String description;
            private Integer maxIterations = 3;

        }

        @Data
        public static class Runner {
            private String agentName;
            /** 可选：只向调用方返回指定子 Agent 的文本；不配置时保持原有行为。 */
            private String responseAgentName;
            private List<String> pluginNameList;
        }
    }
}

