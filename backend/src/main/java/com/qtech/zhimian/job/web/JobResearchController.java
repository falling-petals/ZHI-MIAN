package com.qtech.zhimian.job.web;

import com.qtech.zhimian.auth.security.CurrentUser;
import com.qtech.zhimian.common.api.ApiResponse;
import com.qtech.zhimian.job.entity.JobResearchTask;
import com.qtech.zhimian.job.entity.JobResearchLog;
import java.util.List;
import com.qtech.zhimian.job.service.JobResearchService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/job-researches")
public class JobResearchController {
    private final JobResearchService jobResearchService;

    public JobResearchController(JobResearchService jobResearchService) {
        this.jobResearchService = jobResearchService;
    }

    @PostMapping
    public ApiResponse<JobResearchTask> create(@AuthenticationPrincipal CurrentUser user,
            @Valid @RequestBody CreateJobResearchRequest request) {
        return new ApiResponse<>("SUCCESS", "成功", jobResearchService.create(user.id(), request));
    }

    @GetMapping("/{id}")
    public ApiResponse<JobResearchTask> getById(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        return new ApiResponse<>("SUCCESS", "成功", jobResearchService.getById(user.id(), id));
    }

    @GetMapping
    public ApiResponse<List<JobResearchTask>> listCompleted(@AuthenticationPrincipal CurrentUser user) {
        return new ApiResponse<>("SUCCESS", "成功", jobResearchService.listCompleted(user.id()));
    }

    @GetMapping("/{id}/logs")
    public ApiResponse<List<JobResearchLog>> getLogs(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        return new ApiResponse<>("SUCCESS", "成功", jobResearchService.getLogs(user.id(), id));
    }

    @GetMapping("/{id}/result")
    public ApiResponse<JobResearchService.ResearchResult> getResult(@AuthenticationPrincipal CurrentUser user,
            @PathVariable Long id) {
        return new ApiResponse<>("SUCCESS", "成功", jobResearchService.getResult(user.id(), id));
    }
}
