package com.qtech.zhimian.demo;

import com.qtech.zhimian.resume.parser.ResumeParser;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("demo")
public class DemoResumeParser implements ResumeParser {

    @Override
    public ResumeStructuredData parse(String rawText) {
        return new ResumeStructuredData(
                new ResumeStructuredData.Contact("李同学", "青岛", null, null),
                "Java 后端实习生", "互联网/软件", "面议",
                List.of("Java", "Spring Boot", "MySQL"),
                List.of(new ResumeStructuredData.Education("青岛理工大学", "本科", "软件工程", "2023-2027")),
                List.of(new ResumeStructuredData.WorkExperience("校园技术社团", "后端实践", "2024-2025",
                        "参与校内服务项目开发", List.of("协作完成接口设计"))),
                List.of(new ResumeStructuredData.Project("校园预约系统", "2024.03-2024.06", "后端开发",
                        "面向校园场景的预约服务", "Java / Spring Boot / MySQL", "完成预约和管理流程",
                        "课程项目", List.of("开发 REST 接口", "设计 MySQL 表结构"))),
                List.of("校级程序设计竞赛优秀奖"));
    }
}
