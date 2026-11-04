package com.qtech.zhimian.conversation.agent;

import jakarta.validation.Validation;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class ConversationTurnAgentTest {

    @Test
    void instructionRequiresRestrainedMarkdownForComplexAnswers() {
        assertThat(ConversationTurnAgent.INSTRUCTION)
                .contains("简单回答继续使用自然段", "两个及以上步骤或主题", "### 小标题", "有序列表", "**重点**")
                .contains("不把整段文字加粗", "不使用代码围栏包装普通回答", "只有适合比较的数据才使用表格")
                .contains("保持现有回复长度约束")
                .contains("### 第一阶段：补齐基础")
                .contains("1. **Java 核心**：重点掌握集合、并发和 JVM。")
                .contains("2. **项目表达**：按“问题 - 行动 - 结果”整理真实经历。");
    }

    @Test
    void demoReadinessUsesCandidateMaterialsWithoutTreatingTheJobDescriptionAsCandidateFacts() {
        ConversationTurnAgent agent = demoAgent();
        String incompletePrompt = """
                已知目标岗位：Java 后端工程师
                临时求职信息：{}
                岗位 JD 正文：姓名不限；请熟悉 Java；联系方式见招聘网站
                当前用户消息：我想开始模拟面试
                """;

        ConversationTurnDecision incomplete = agent.decide("run-1", incompletePrompt,
                "我想开始模拟面试", "Java 后端工程师", null);

        assertThat(incomplete.collectingProfile()).isTrue();
        assertThat(incomplete.missingProfileFields()).containsExactly("姓名", "联系方式", "技能或项目经历");
        assertThat(incomplete.offerSaveResume()).isFalse();
        assertThat(incomplete.offerStartInterview()).isFalse();

        String completePrompt = """
                已知目标岗位：未提供
                临时求职信息：{}
                已选简历：Java 后端求职简历
                简历正文：姓名：张三
                联系方式：zhangsan@example.com
                目标岗位：Java 后端工程师
                专业技能：Java、Spring Boot

                最近对话：
                当前用户消息：我想开始模拟面试
                """;
        ConversationTurnDecision complete = agent.decide("run-2", completePrompt,
                "我想开始模拟面试", null, null);

        assertThat(complete.collectingProfile()).isFalse();
        assertThat(complete.missingProfileFields()).isEmpty();
        assertThat(complete.targetRole()).isEqualTo("Java 后端工程师");
        assertThat(complete.offerSaveResume()).isTrue();
        assertThat(complete.offerStartInterview()).isTrue();

        String temporaryProfilePrompt = """
                临时求职信息：{"name":"李四","contact":"13800138000","role":"前端工程师","skills":["Vue"]}
                当前用户消息：开始模拟面试
                """;
        ConversationTurnDecision temporaryProfile = agent.decide("run-3", temporaryProfilePrompt,
                "开始模拟面试", null, null);

        assertThat(temporaryProfile.collectingProfile()).isFalse();
        assertThat(temporaryProfile.targetRole()).isEqualTo("前端工程师");
        assertThat(temporaryProfile.offerStartInterview()).isTrue();
    }

    @SuppressWarnings("unchecked")
    private ConversationTurnAgent demoAgent() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("demo");
        return new ConversationTurnAgent(mock(ObjectProvider.class), environment,
                Validation.buildDefaultValidatorFactory().getValidator());
    }
}
