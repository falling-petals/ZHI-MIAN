package com.qtech.zhimian.job.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.ai.JobRequirement;
import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.ai.PromptTemplates;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.job.entity.JobPosting;
import com.qtech.zhimian.job.entity.JobResearchLog;
import com.qtech.zhimian.job.mapper.JobResearchLogMapper;
import com.qtech.zhimian.job.search.JobSearchProvider;
import com.qtech.zhimian.job.search.SearchCandidate;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.ai.tool.annotation.Tool;

public class JobResearchTools {
    private static final int SEARCH_LIMIT = 15;
    private static final int SUMMARY_LIMIT = 1000;

    private final Long taskId;
    private final JobSearchProvider provider;
    private final StructuredAiClient aiClient;
    private final JobResearchLogMapper logMapper;
    private final List<String> allowedDomains;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, SearchCandidate> candidatesByUrl = new LinkedHashMap<>();
    private final Map<String, JobPosting> collectedPostingsByUrl = new LinkedHashMap<>();
    private MarketSummaryData collectedMarketSummary;

    public JobResearchTools(Long taskId, JobSearchProvider provider, StructuredAiClient aiClient,
            JobResearchLogMapper logMapper, List<String> allowedDomains) {
        this.taskId = taskId;
        this.provider = provider;
        this.aiClient = aiClient;
        this.logMapper = logMapper;
        this.allowedDomains = allowedDomains.stream().map(domain -> domain.toLowerCase(Locale.ROOT)).toList();
    }

    @Tool(description = "Search authorized public job sources for candidate postings.")
    public List<SearchCandidate> searchJobs(String role, String city, String keywords, int limit) {
        List<SearchCandidate> candidates = logged("searchJobs", "role=" + role + ", city=" + city + ", limit="
                + Math.min(limit, SEARCH_LIMIT),
                () -> provider.search(role, city, keywords, Math.min(limit, SEARCH_LIMIT)),
                result -> "returned " + result.size() + " candidates");
        candidates.forEach(candidate -> candidatesByUrl.putIfAbsent(normalizeUrl(candidate.sourceUrl()), candidate));
        return candidates;
    }

    @Tool(description = "Read a public job detail page from an authorized source.")
    public String fetchJobDetail(String url) {
        return logged("fetchJobDetail", "source=" + url, () -> {
            if (!isAllowed(url)) {
                throw new BusinessException("JOB_SOURCE_NOT_ALLOWED", "\u5c97\u4f4d\u6765\u6e90\u4e0d\u5728\u5141\u8bb8\u8303\u56f4\u5185");
            }
            String normalizedUrl = normalizeUrl(url);
            JobPosting existing = collectedPostingsByUrl.get(normalizedUrl);
            if (existing != null) {
                return existing.getJobDescription();
            }
            String detail = provider.fetchPublicPage(url);
            SearchCandidate candidate = candidatesByUrl.get(normalizedUrl);
            if (candidate != null) {
                JobPosting posting = new JobPosting();
                posting.setTitle(candidate.title());
                posting.setCompany(candidate.company());
                posting.setSourceName(candidate.sourceName());
                posting.setSourceUrl(normalizedUrl);
                posting.setJobDescription(detail);
                collectedPostingsByUrl.put(normalizedUrl, posting);
            }
            return detail;
        }, detail -> "read " + detail.length() + " characters");
    }

    @Tool(description = "Extract structured requirements from a job detail.")
    public JobRequirement extractJobRequirements(String jobDescription) {
        return logged("extractJobRequirements", "detailLength=" + jobDescription.length(), () -> {
            List<JobPosting> matchingPostings = collectedPostingsByUrl.values().stream()
                    .filter(posting -> jobDescription.equals(posting.getJobDescription()))
                    .toList();
            if (matchingPostings.isEmpty()) {
                throw new IllegalStateException("Job description was not collected during this research run");
            }
            JobRequirement requirement = aiClient.call(PromptTemplates.JOB_REQUIREMENT_EXTRACT, jobDescription,
                    JobRequirement.class);
            matchingPostings.forEach(posting -> posting.setRequirementData(toJson(requirement)));
            return requirement;
        }, result -> "extracted " + result.requiredSkills().size() + " required skills");
    }

    @Tool(description = "Deduplicate candidates by normalized source URL, title, and company.")
    public List<SearchCandidate> deduplicateJobs(List<SearchCandidate> candidates) {
        return logged("deduplicateJobs", "input=" + candidates.size(), () -> {
            Map<String, SearchCandidate> unique = new LinkedHashMap<>();
            for (SearchCandidate candidate : candidates) {
                String key = normalizeUrl(candidate.sourceUrl()) + "\n" + candidate.title().strip().toLowerCase(Locale.ROOT)
                        + "\n" + (candidate.company() == null ? "" : candidate.company().strip().toLowerCase(Locale.ROOT));
                unique.putIfAbsent(key, candidate);
            }
            return List.copyOf(unique.values());
        }, result -> "retained " + result.size() + " candidates");
    }

    @Tool(description = "Produce a structured market summary from collected job details.")
    public MarketSummaryData summarizeMarketDemand(String jobDescriptions) {
        MarketSummaryData summary = logged("summarizeMarketDemand", "postings=" + collectedPostingsByUrl.size(), () -> {
            if (collectedPostingsByUrl.isEmpty()) {
                throw new IllegalStateException("Cannot summarize market demand without collected postings");
            }
            String collectedDescriptions = collectedPostingsByUrl.values().stream()
                    .map(JobPosting::getJobDescription)
                    .reduce((left, right) -> left + "\n---\n" + right)
                    .orElseThrow();
            return aiClient.call(PromptTemplates.MARKET_SUMMARY, collectedDescriptions, MarketSummaryData.class);
        }, result -> "generated market summary");
        collectedMarketSummary = summary;
        return summary;
    }

    public JobResearchAgentResult toResult(MarketSummaryData marketSummary) {
        if (collectedMarketSummary == null) {
            throw new IllegalStateException("Market summary was not produced from collected postings");
        }
        return new JobResearchAgentResult(List.copyOf(collectedPostingsByUrl.values()), collectedMarketSummary);
    }

    private boolean isAllowed(String url) {
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
                return false;
            }
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            return allowedDomains.stream().anyMatch(domain -> host.equals(domain) || host.endsWith("." + domain));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private String normalizeUrl(String sourceUrl) {
        URI uri = URI.create(sourceUrl).normalize();
        return URI.create(uri.getScheme() + "://" + uri.getAuthority() + uri.getPath()).toString();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to serialize structured job requirement", exception);
        }
    }

    private <T> T logged(String stepName, String inputSummary, ThrowingSupplier<T> supplier,
            java.util.function.Function<T, String> successSummary) {
        JobResearchLog log = beginLog(stepName, inputSummary);
        try {
            T result = supplier.get();
            if (result == null) {
                throw new IllegalStateException("Tool returned null");
            }
            finishLog(log, "SUCCEEDED", successSummary.apply(result));
            return result;
        } catch (RuntimeException exception) {
            finishLog(log, "FAILED", exception.getClass().getSimpleName());
            throw exception;
        }
    }

    private JobResearchLog beginLog(String stepName, String inputSummary) {
        JobResearchLog log = new JobResearchLog();
        log.setTaskId(taskId);
        log.setStepName(stepName);
        log.setInputSummary(truncate(inputSummary));
        log.setStatus("RUNNING");
        if (logMapper != null) {
            logMapper.insert(log);
        }
        return log;
    }

    private void finishLog(JobResearchLog log, String status, String outputSummary) {
        if (logMapper == null) {
            return;
        }
        log.setStatus(status);
        log.setOutputSummary(truncate(outputSummary));
        logMapper.updateById(log);
    }

    private String truncate(String value) {
        return value.substring(0, Math.min(SUMMARY_LIMIT, value.length()));
    }

    @FunctionalInterface
    private interface ThrowingSupplier<T> {
        T get();
    }
}
