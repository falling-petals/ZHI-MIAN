package com.qtech.zhimian.conversation.agent;

import com.qtech.zhimian.ai.MarketSummaryData;
import java.util.List;

public record MarketSummaryPayload(
        String mode,
        List<String> requiredSkills,
        List<String> preferredSkills,
        List<String> marketKeywords,
        String summary,
        Long jobResearchTaskId) {

    public MarketSummaryPayload(String mode, List<String> requiredSkills, List<String> preferredSkills,
            List<String> marketKeywords, String summary) {
        this(mode, requiredSkills, preferredSkills, marketKeywords, summary, null);
    }

    public static MarketSummaryPayload from(String mode, MarketSummaryData data) {
        return new MarketSummaryPayload(mode, data.requiredSkills(), data.preferredSkills(), data.marketKeywords(),
                data.summary());
    }

    public static MarketSummaryPayload from(String mode, MarketSummaryData data, Long jobResearchTaskId) {
        return new MarketSummaryPayload(mode, data.requiredSkills(), data.preferredSkills(), data.marketKeywords(),
                data.summary(), jobResearchTaskId);
    }

    public MarketSummaryData toMarketSummaryData() {
        return new MarketSummaryData(requiredSkills, preferredSkills, marketKeywords, summary);
    }
}
