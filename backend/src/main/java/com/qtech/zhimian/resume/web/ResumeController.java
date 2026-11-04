package com.qtech.zhimian.resume.web;

import com.qtech.zhimian.auth.security.CurrentUser;
import com.qtech.zhimian.common.api.ApiResponse;
import com.qtech.zhimian.material.service.DocumentTextExtractor;
import com.qtech.zhimian.resume.parser.ResumeParser;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import com.qtech.zhimian.resume.service.ResumePolishService;
import com.qtech.zhimian.resume.service.ResumeReadinessPolicy;
import com.qtech.zhimian.resume.service.ResumeService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@Validated
@RequestMapping("/api/resumes")
public class ResumeController {

    private final ResumeService resumeService;
    private final DocumentTextExtractor documentTextExtractor;
    private final ResumeParser resumeParser;
    private final ResumePolishService resumePolishService;
    private final ResumeReadinessPolicy readinessPolicy = new ResumeReadinessPolicy();

    public ResumeController(ResumeService resumeService, DocumentTextExtractor documentTextExtractor,
            ResumeParser resumeParser, ResumePolishService resumePolishService) {
        this.resumeService = resumeService;
        this.documentTextExtractor = documentTextExtractor;
        this.resumeParser = resumeParser;
        this.resumePolishService = resumePolishService;
    }

    @PostMapping
    public ApiResponse<ResumeService.ResumeResult> create(@AuthenticationPrincipal CurrentUser user,
                                                            @Valid @RequestBody CreateResumeRequest request) {
        if (request.structuredData() != null) {
            readinessPolicy.requireReady(request.structuredData());
            return success(resumeService.saveStructuredVersion(user.id(), request, request.structuredData()));
        }
        return success(resumeService.create(user.id(), request));
    }

    @GetMapping
    public ApiResponse<List<ResumeService.ResumeResult>> list(@AuthenticationPrincipal CurrentUser user) {
        return success(resumeService.list(user.id()));
    }

    @GetMapping("/{id}")
    public ApiResponse<ResumeService.ResumeResult> getById(@AuthenticationPrincipal CurrentUser user,
                                                            @PathVariable Long id) {
        return success(resumeService.getById(user.id(), id));
    }

    @PutMapping("/{id}")
    public ApiResponse<ResumeService.ResumeResult> update(@AuthenticationPrincipal CurrentUser user,
            @PathVariable Long id, @Valid @RequestBody UpdateResumeRequest request) {
        if (request.structuredData() != null) {
            readinessPolicy.requireReady(request.structuredData());
            return success(resumeService.updateStructured(user.id(), id, request, request.structuredData()));
        }
        return success(resumeService.update(user.id(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        resumeService.delete(user.id(), id);
        return success(null);
    }

    @PostMapping("/upload")
    public ApiResponse<ResumeService.ResumeResult> upload(@AuthenticationPrincipal CurrentUser user,
            @RequestParam("file") MultipartFile file,
            @RequestParam @NotBlank @Size(max = 200) String title,
            @RequestParam(required = false) @Size(max = 200) String targetRole,
            @RequestParam(required = false) @Size(max = 100) String targetCity) {
        String rawText = documentTextExtractor.extract(file);
        return success(resumeService.create(user.id(), new CreateResumeRequest(title, rawText, targetRole, targetCity)));
    }

    @PostMapping("/parse")
    public ApiResponse<ResumeParseResult> parse(@RequestParam("file") MultipartFile file) {
        String rawText = documentTextExtractor.extract(file);
        return success(new ResumeParseResult(rawText, resumeParser.parse(rawText)));
    }

    @PostMapping("/polish")
    public ApiResponse<PolishTextResult> polish(@AuthenticationPrincipal CurrentUser user,
            @Valid @RequestBody PolishTextRequest request) {
        return success(resumePolishService.polish(request));
    }

    private <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>("SUCCESS", "成功", data);
    }
}
