package com.qtech.zhimian.demo;

import com.qtech.zhimian.ai.InterviewQuestionSet;
import com.qtech.zhimian.ai.InterviewReportData;
import com.qtech.zhimian.ai.JobRequirement;
import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.ai.ResumeAnalysisData;
import com.qtech.zhimian.ai.ResumeAnalysisCandidate;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.ai.TurnEvaluation;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import com.qtech.zhimian.resume.web.PolishTextResult;
import jakarta.validation.Validator;
import java.util.List;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 演示 profile 使用固定且受 DTO 校验约束的离线数据。 */
@Component
@Primary
@Profile("demo")
public class DemoStructuredAiClient extends StructuredAiClient {

    public DemoStructuredAiClient(ObjectProvider<ChatClient> chatClientProvider, Validator validator) {
        super(chatClientProvider, validator);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T call(String systemPrompt, String userPrompt, Class<T> outputType) {
        if (outputType == PolishTextResult.class) {
            return (T) new PolishTextResult("基于 Spring Boot 构建的校园预约服务，独立完成预约与管理模块的接口设计与 MySQL 表结构设计。");
        }
        if (outputType == ResumeStructuredData.class) {
            return (T) demoResume();
        }
        if (outputType == JobRequirement.class) {
            return (T) new JobRequirement(List.of("Java", "Spring Boot", "MySQL"), List.of("Redis", "Docker"),
                    List.of("参与后端接口开发", "维护服务稳定性"), "本科及以上", "有项目经验优先");
        }
        if (outputType == MarketSummaryData.class) {
            return (T) new MarketSummaryData(List.of("Java", "Spring Boot", "MySQL"), List.of("Redis", "Docker"),
                    List.of("RESTful", "缓存", "容器化"), "青岛 Java 后端实习岗位普遍重视基础后端能力和项目实践。");
        }
        if (outputType == ResumeAnalysisCandidate.class) {
            ResumeStructuredData source = demoResume();
            ResumeStructuredData optimized = new ResumeStructuredData(source.contact(), source.targetRole(),
                    source.targetIndustry(), source.expectedSalary(), source.skills(), source.education(),
                    source.workExperience(), List.of(new ResumeStructuredData.Project("校园预约系统",
                            "2024.03-2024.06", "后端开发", "面向校园场景的预约服务",
                            "Java / Spring Boot / MySQL", "完成预约和管理流程",
                            "基于 Spring Boot 构建校园预约课程项目，清晰呈现预约与管理流程",
                            List.of("设计 REST 接口", "使用 MySQL 持久化数据"))), source.honors());
            return (T) new ResumeAnalysisCandidate(82, List.of("Java", "Spring Boot", "MySQL"), List.of("Redis", "Docker"),
                    List.of(new ResumeAnalysisData.Recommendation(ResumeAnalysisData.Priority.HIGH, "缓存实践未在简历中体现",
                            "当前简历没有明确写出 Redis 实践", "如果确实做过，请补充真实项目和验证结果；没有做过则保留为学习建议",
                            "完成真实缓存实践后，按真实测试结果描述响应时间变化。")), optimized);
        }
        if (outputType == InterviewQuestionSet.class) {
            return (T) new InterviewQuestionSet(List.of(
                    new InterviewQuestionSet.Question("请介绍校园预约系统中你负责的后端模块，并说说你如何验证它能稳定工作。", "项目经历", 2)));
        }
        if (outputType == TurnEvaluation.class) {
            return (T) new TurnEvaluation(82, List.of("表达清晰", "能结合项目说明"), List.of("补充量化指标"),
                    "回答覆盖了核心思路，建议增加具体的测试结果。", true,
                    "如果重新设计这个模块，你会先考虑哪一个边界情况？", "项目追问", 3, false);
        }
        if (outputType == InterviewReportData.class) {
            return (T) new InterviewReportData(84, List.of("Java 基础扎实", "项目叙述清楚"), List.of("缓存实践需要加强"),
                    List.of("补充真实的 Redis 项目并量化结果", "复习数据库索引和事务隔离级别"));
        }
        throw new IllegalArgumentException("演示 AI 不支持的输出类型: " + outputType.getName());
    }

    private ResumeStructuredData demoResume() {
        return new ResumeStructuredData(
                new ResumeStructuredData.Contact("李同学", "青岛", null, null),
                "Java 后端实习生", "互联网/软件", "面议",
                List.of("Java", "Spring Boot", "MySQL"),
                List.of(new ResumeStructuredData.Education("青岛理工大学", "本科", "软件工程", "2023-2027")),
                List.of(new ResumeStructuredData.WorkExperience("校园技术社团", "后端实践", "2024-2025",
                        "参与校内服务项目开发", List.of("协作完成接口设计"))),
                List.of(new ResumeStructuredData.Project("校园预约系统", "2024.03-2024.06", "后端开发",
                        "面向校园场景的预约服务", "Java / Spring Boot / MySQL", "完成预约和管理流程",
                        "基于 Spring Boot 的课程项目", List.of("设计 REST 接口", "使用 MySQL 持久化数据"))),
                List.of("校级程序设计竞赛优秀奖"));
    }
}
