package com.example.phoneagent.core.model

/** 协议类型：只决定请求/响应字段的转换方式，代码里不得出现任何厂商判断（SPEC 四）。 */
enum class ProtocolType { OPENAI, ANTHROPIC, GEMINI, OLLAMA }

enum class CoordinateMode { NORM_1000, PIXEL }

enum class PerceiveMode { FULL_FRAME, CROP_MOSAIC, CROP_MULTI }

enum class MaxTokensField(val jsonKey: String) {
    MAX_TOKENS("max_tokens"),
    MAX_COMPLETION_TOKENS("max_completion_tokens"),
}

/** 仅用于统计分组（SPEC 四）。 */
enum class ReasoningTag { NORMAL, THINKING }

enum class ToolProtocol { AUTO, NATIVE, JSON, NONE }

/** 角色（SPEC 四·角色绑定）。 */
enum class Role { PERCEIVER, PLANNER, TACTICIAN, BASELINE, ASSISTANT }

enum class TurnRole { USER, ASSISTANT }
