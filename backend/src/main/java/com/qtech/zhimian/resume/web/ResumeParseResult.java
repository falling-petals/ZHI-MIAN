package com.qtech.zhimian.resume.web;

import com.qtech.zhimian.resume.parser.ResumeStructuredData;

public record ResumeParseResult(String rawText, ResumeStructuredData structuredData) {
}
