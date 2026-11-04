package com.qtech.zhimian.material.web;

import com.qtech.zhimian.common.api.ApiResponse;
import com.qtech.zhimian.material.service.DocumentTextExtractor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/materials")
public class MaterialController {

    private final DocumentTextExtractor documentTextExtractor;

    public MaterialController(DocumentTextExtractor documentTextExtractor) {
        this.documentTextExtractor = documentTextExtractor;
    }

    @PostMapping("/job-description")
    public ApiResponse<ParsedMaterial> parseJobDescription(@RequestParam("file") MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank()) {
            name = "岗位说明.pdf";
        }
        return new ApiResponse<>("SUCCESS", "成功",
                new ParsedMaterial(name, "JOB_DESCRIPTION", documentTextExtractor.extract(file)));
    }

    public record ParsedMaterial(String name, String kind, String text) { }
}
