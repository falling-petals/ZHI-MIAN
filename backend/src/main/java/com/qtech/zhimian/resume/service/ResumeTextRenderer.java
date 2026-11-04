package com.qtech.zhimian.resume.service;

import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import java.util.ArrayList;
import java.util.List;

public final class ResumeTextRenderer {
    private ResumeTextRenderer() { }

    public static String render(ResumeStructuredData data) {
        List<String> sections = new ArrayList<>();
        ResumeStructuredData.Contact contact = data.contact();
        if (contact != null) {
            addSection(sections, "姓名", contact.name());
            addSection(sections, "城市", contact.city());
            addSection(sections, "电话", contact.phone());
            addSection(sections, "邮箱", contact.email());
        }
        addSection(sections, "目标岗位", data.targetRole());
        addSection(sections, "目标行业", data.targetIndustry());
        addSection(sections, "期望薪资", data.expectedSalary());
        if (data.skills() != null && !data.skills().isEmpty()) {
            sections.add("技能：" + String.join("、", data.skills()));
        }
        appendEducation(sections, data.education());
        appendWork(sections, data.workExperience());
        appendProjects(sections, data.projects());
        if (data.honors() != null && !data.honors().isEmpty()) {
            sections.add("荣誉奖项\n" + numbered(data.honors()));
        }
        return String.join("\n\n", sections);
    }

    private static void appendEducation(List<String> sections, List<ResumeStructuredData.Education> items) {
        if (items == null || items.isEmpty()) return;
        List<String> lines = items.stream().map(item -> join(" · ", item.school(), item.degree(), item.major(), item.period()))
                .filter(value -> !value.isBlank()).toList();
        if (!lines.isEmpty()) sections.add("教育经历\n" + numbered(lines));
    }

    private static void appendWork(List<String> sections, List<ResumeStructuredData.WorkExperience> items) {
        if (items == null || items.isEmpty()) return;
        List<String> lines = items.stream().map(item -> {
            List<String> parts = new ArrayList<>();
            String heading = join(" · ", item.organization(), item.role(), item.period());
            if (!heading.isBlank()) parts.add(heading);
            add(parts, item.description());
            if (item.highlights() != null) parts.addAll(item.highlights().stream().filter(ResumeTextRenderer::hasText).toList());
            return String.join("；", parts);
        }).filter(value -> !value.isBlank()).toList();
        if (!lines.isEmpty()) sections.add("实习 / 工作经历\n" + numbered(lines));
    }

    private static void appendProjects(List<String> sections, List<ResumeStructuredData.Project> items) {
        if (items == null || items.isEmpty()) return;
        List<String> lines = items.stream().map(item -> {
            List<String> parts = new ArrayList<>();
            String heading = join(" · ", item.name(), item.role(), item.period());
            if (!heading.isBlank()) parts.add(heading);
            add(parts, item.background());
            add(parts, item.description());
            add(parts, item.technologyStack() == null ? null : "技术栈：" + item.technologyStack());
            add(parts, item.result());
            if (item.highlights() != null) parts.addAll(item.highlights().stream().filter(ResumeTextRenderer::hasText).toList());
            return String.join("；", parts);
        }).filter(value -> !value.isBlank()).toList();
        if (!lines.isEmpty()) sections.add("项目经历\n" + numbered(lines));
    }

    private static String numbered(List<String> lines) {
        List<String> result = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            result.add((index + 1) + ". " + lines.get(index));
        }
        return String.join("\n", result);
    }

    private static String join(String separator, String... values) {
        return String.join(separator, java.util.Arrays.stream(values).filter(ResumeTextRenderer::hasText).toList());
    }

    private static void addSection(List<String> target, String label, String value) {
        if (hasText(value)) target.add(label + "：" + value.trim());
    }

    private static void add(List<String> target, String value) {
        if (hasText(value)) target.add(value.trim());
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
