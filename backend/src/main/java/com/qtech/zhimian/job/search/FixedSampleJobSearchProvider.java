package com.qtech.zhimian.job.search;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "zhimian.search.provider", havingValue = "fixed")
public class FixedSampleJobSearchProvider implements JobSearchProvider {
    private static final List<SearchCandidate> SAMPLES = List.of(
            new SearchCandidate("Java 后端实习生", "青岛科技", "示例招聘", "https://jobs.example.test/java-1"),
            new SearchCandidate("Java 开发实习生", "海洋软件", "示例招聘", "https://jobs.example.test/java-2"),
            new SearchCandidate("后端工程师实习生", "智造云", "示例招聘", "https://jobs.example.test/java-3"));

    @Override
    public List<SearchCandidate> search(String role, String city, String keywords, int limit) {
        return SAMPLES.stream().limit(Math.min(limit, SAMPLES.size())).toList();
    }

    @Override
    public String fetchPublicPage(String url) {
        return "岗位要求：熟悉 Java、Spring Boot、MySQL、Redis，具备接口设计与单元测试能力。";
    }
}
