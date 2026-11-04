package com.qtech.zhimian.analysis.web;

import com.qtech.zhimian.analysis.service.ResumeAnalysisService;
import com.qtech.zhimian.auth.security.CurrentUser;
import com.qtech.zhimian.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/resume-analyses")
public class ResumeAnalysisController {
    private final ResumeAnalysisService analysisService;

    public ResumeAnalysisController(ResumeAnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @PostMapping
    public ApiResponse<ResumeAnalysisService.AnalysisResult> analyze(@AuthenticationPrincipal CurrentUser user,
            @Valid @RequestBody CreateAnalysisRequest request) {
        return success(analysisService.analyze(user.id(), request.resumeId()));
    }

    @PostMapping("/{id}/save")
    public ApiResponse<com.qtech.zhimian.resume.service.ResumeService.ResumeResult> save(
            @AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
            @Valid @RequestBody SaveResumeOptimizationRequest request) {
        return success(analysisService.saveOptimized(user.id(), id, request));
    }

    private <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>("SUCCESS", "成功", data);
    }
}
