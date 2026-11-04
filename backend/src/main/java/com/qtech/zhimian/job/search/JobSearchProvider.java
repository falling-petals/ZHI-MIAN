package com.qtech.zhimian.job.search;

import java.util.List;

public interface JobSearchProvider {
    List<SearchCandidate> search(String role, String city, String keywords, int limit);
    String fetchPublicPage(String url);
}
