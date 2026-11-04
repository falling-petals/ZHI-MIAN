package com.qtech.zhimian.interview.web;

import com.qtech.zhimian.auth.security.CurrentUser;
import com.qtech.zhimian.common.api.ApiResponse;
import com.qtech.zhimian.interview.service.InterviewTranscriptionService;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/interviews")
public class InterviewTranscriptionController {
    private final InterviewTranscriptionService transcriptionService;

    public InterviewTranscriptionController(InterviewTranscriptionService transcriptionService) {
        this.transcriptionService = transcriptionService;
    }

    @PostMapping(path = "/{interviewId}/transcriptions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<TranscriptionResult> transcribe(@AuthenticationPrincipal CurrentUser user,
            @PathVariable Long interviewId,
            @RequestParam(value = "file", required = false) MultipartFile file) {
        String text = transcriptionService.transcribe(user.id(), interviewId, file);
        return new ApiResponse<>("SUCCESS", "成功", new TranscriptionResult(text));
    }
}
