package com.qtech.zhimian.job.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.qtech.zhimian.common.exception.BusinessException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.StreamSupport;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

@Component
@ConditionalOnProperty(name = "zhimian.search.provider", havingValue = "tavily")
public class TavilyJobSearchProvider implements JobSearchProvider {

    private static final String SEARCH_URL = "https://api.tavily.com/search";

    private final RestClient restClient;
    private final String apiKey;
    private final Set<String> allowedDomains;
    private final Map<String, String> pageContentByUrl = new ConcurrentHashMap<>();

    public TavilyJobSearchProvider(JobSearchProperties properties) {
        if (!StringUtils.hasText(properties.apiKey())) {
            throw new IllegalStateException("Tavily API Key 未配置");
        }
        if (properties.allowedDomains().isEmpty()) {
            throw new IllegalStateException("Tavily 搜索必须配置岗位来源白名单");
        }
        this.restClient = RestClient.create();
        this.apiKey = properties.apiKey();
        this.allowedDomains = properties.allowedDomains().stream()
                .map(domain -> domain.toLowerCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    @Override
    public List<SearchCandidate> search(String role, String city, String keywords, int limit) {
        Map<String, Object> request = Map.of(
                "api_key", apiKey,
                "query", String.join(" ", role, city, keywords, "招聘"),
                "search_depth", "basic",
                "max_results", Math.min(limit, 15),
                "include_answer", false,
                "include_images", false,
                "include_domains", allowedDomains);
        JsonNode response = restClient.post()
                .uri(SEARCH_URL)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(JsonNode.class);
        if (response == null || !response.path("results").isArray()) {
            return List.of();
        }
        return StreamSupport.stream(response.path("results").spliterator(), false)
                .map(this::toCandidate)
                .filter(candidate -> candidate != null && isAllowed(candidate.sourceUrl()))
                .toList();
    }

    @Override
    public String fetchPublicPage(String url) {
        if (!isAllowed(url)) {
            throw new BusinessException("JOB_SOURCE_NOT_ALLOWED", "岗位来源不在允许范围内");
        }
        String cachedContent = pageContentByUrl.get(url);
        if (StringUtils.hasText(cachedContent)) {
            return cachedContent;
        }
        String pageContent = restClient.get().uri(url).retrieve().body(String.class);
        if (!StringUtils.hasText(pageContent)) {
            throw new BusinessException("JOB_SOURCE_UNAVAILABLE", "岗位公开详情不可读取");
        }
        return pageContent;
    }

    private SearchCandidate toCandidate(JsonNode result) {
        String title = result.path("title").asText();
        String url = result.path("url").asText();
        if (!StringUtils.hasText(title) || !StringUtils.hasText(url)) {
            return null;
        }
        String sourceName = result.path("domain").asText();
        if (!StringUtils.hasText(sourceName)) {
            sourceName = URI.create(url).getHost();
        }
        String content = result.path("content").asText();
        if (StringUtils.hasText(content)) {
            pageContentByUrl.put(url, content);
        }
        return new SearchCandidate(title, "待确认", sourceName, url);
    }

    private boolean isAllowed(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !StringUtils.hasText(host)) {
                return false;
            }
            String normalizedHost = host.toLowerCase(Locale.ROOT);
            return allowedDomains.stream().anyMatch(domain -> normalizedHost.equals(domain)
                    || normalizedHost.endsWith("." + domain));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
