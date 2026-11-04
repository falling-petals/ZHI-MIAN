package com.qtech.zhimian.resume.parser;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ResumeStructuredData(
        @Valid Contact contact,
        @Size(max = 50) String targetRole,
        @Size(max = 80) String targetIndustry,
        @Size(max = 80) String expectedSalary,
        @Size(max = 30) List<@Size(max = 50) String> skills,
        @Size(max = 20) List<@Valid Education> education,
        @Size(max = 20) List<@Valid WorkExperience> workExperience,
        @Size(max = 30) List<@Valid Project> projects,
        @Size(max = 30) List<@Size(max = 120) String> honors) {

    public ResumeStructuredData(String targetRole, List<String> skills, List<Education> education,
            List<Project> projects) {
        this(null, targetRole, null, null, skills, education, List.of(), projects, List.of());
    }

    public record Contact(
            @Size(max = 80) String name,
            @Size(max = 120) String city,
            @Size(max = 80) String phone,
            @Size(max = 160) String email) { }

    public record Education(
            @Size(max = 100) String school,
            @Size(max = 50) String degree,
            @Size(max = 100) String major,
            @Size(max = 50) String period) { }

    public record WorkExperience(
            @Size(max = 120) String organization,
            @Size(max = 100) String role,
            @Size(max = 50) String period,
            @Size(max = 2000) String description,
            @Size(max = 20) List<@Size(max = 200) String> highlights) { }

    public record Project(
            @Size(max = 100) String name,
            @Size(max = 50) String period,
            @Size(max = 50) String role,
            @Size(max = 1000) String background,
            @Size(max = 300) String technologyStack,
            @Size(max = 1000) String result,
            @Size(max = 2000) String description,
            @Size(max = 20) List<@Size(max = 200) String> highlights) {

        public Project(String name, String role, String description, List<String> highlights) {
            this(name, null, role, null, null, null, description, highlights);
        }
    }
}
