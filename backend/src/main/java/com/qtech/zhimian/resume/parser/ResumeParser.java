package com.qtech.zhimian.resume.parser;

public interface ResumeParser {

    ResumeStructuredData parse(String rawText);
}
