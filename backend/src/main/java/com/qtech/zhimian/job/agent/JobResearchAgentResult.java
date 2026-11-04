package com.qtech.zhimian.job.agent;

import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.job.entity.JobPosting;
import java.util.List;
import java.util.Objects;

public record JobResearchAgentResult(List<JobPosting> postings, MarketSummaryData marketSummary) {

    public JobResearchAgentResult {
        postings = List.copyOf(Objects.requireNonNull(postings, "postings"));
        Objects.requireNonNull(marketSummary, "marketSummary");
        for (JobPosting posting : postings) {
            Objects.requireNonNull(posting, "posting");
            requireText(posting.getTitle(), "posting.title");
            requireText(posting.getSourceUrl(), "posting.sourceUrl");
            requireText(posting.getJobDescription(), "posting.jobDescription");
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }
}
