package com.qtech.zhimian.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PromptTemplatesTest {

    @Test
    void interviewQuestionPromptRequiresExactlyFiveMainQuestions() {
        assertThat(PromptTemplates.INTERVIEW_QUESTIONS)
                .contains("恰好 5 道", "主问题", "不要生成追问");
    }
}
