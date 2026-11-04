package com.qtech.zhimian.interview.web;

import com.qtech.zhimian.auth.security.CurrentUser;
import com.qtech.zhimian.common.api.ApiResponse;
import com.qtech.zhimian.interview.service.InterviewService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/interviews")
public class InterviewController {
    private final InterviewService interviewService;

    public InterviewController(InterviewService interviewService) {
        this.interviewService = interviewService;
    }

    @PostMapping
    public ApiResponse<InterviewService.SessionResult> create(@AuthenticationPrincipal CurrentUser user,
            @Valid @RequestBody CreateInterviewRequest request) {
        return success(interviewService.create(user.id(), request.resumeId(), request.conversationId(),
                request.jobResearchTaskId()));
    }

    @GetMapping
    public ApiResponse<List<InterviewSummary>> list(@AuthenticationPrincipal CurrentUser user) {
        return success(interviewService.list(user.id()));
    }

    @GetMapping("/{id}")
    public ApiResponse<InterviewService.SessionResult> getById(@AuthenticationPrincipal CurrentUser user,
            @PathVariable Long id) {
        return success(interviewService.getById(user.id(), id));
    }

    @PostMapping("/{id}/answers")
    public ApiResponse<InterviewService.SubmissionResult> submitAnswer(@AuthenticationPrincipal CurrentUser user,
            @PathVariable Long id, @Valid @RequestBody SubmitAnswerRequest request) {
        return success(interviewService.submitAnswer(user.id(), id, request.answer()));
    }

    @PostMapping("/{id}/finish")
    public ApiResponse<InterviewService.SessionResult> finish(@AuthenticationPrincipal CurrentUser user,
            @PathVariable Long id) {
        return success(interviewService.finish(user.id(), id));
    }

    private <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>("SUCCESS", "成功", data);
    }
}
