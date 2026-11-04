package com.qtech.zhimian.demo;

import static org.assertj.core.api.Assertions.assertThat;

import com.qtech.zhimian.ai.InterviewQuestionSet;
import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.ai.ResumeAnalysisCandidate;
import org.junit.jupiter.api.Test;

class DemoStructuredAiClientTest {

    private final DemoStructuredAiClient client = new DemoStructuredAiClient(null, null);

    @Test
    void returnsValidOfflineStructuredDataForDemoWorkflow() {
        MarketSummaryData market = client.call("", "", MarketSummaryData.class);
        ResumeAnalysisCandidate analysis = client.call("", "", ResumeAnalysisCandidate.class);
        InterviewQuestionSet questions = client.call("", "", InterviewQuestionSet.class);

        assertThat(market.requiredSkills()).contains("Java", "Spring Boot");
        assertThat(analysis.matchScore()).isBetween(0, 100);
        assertThat(analysis.missingSkills()).contains("Redis");
        assertThat(analysis.optimizedResume()).isNotNull();
        assertThat(questions.questions()).hasSizeBetween(5, 8);
    }
}
