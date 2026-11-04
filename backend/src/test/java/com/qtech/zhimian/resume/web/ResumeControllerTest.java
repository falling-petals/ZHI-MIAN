package com.qtech.zhimian.resume.web;

import com.qtech.zhimian.auth.security.JwtService;
import com.qtech.zhimian.auth.mapper.UserMapper;
import com.qtech.zhimian.material.service.DocumentTextExtractor;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import com.qtech.zhimian.resume.parser.ResumeParser;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@TestPropertySource(properties = "ZHIMIAN_JWT_SECRET=test-only-jwt-secret-with-at-least-32-bytes")
class ResumeControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private UserMapper userMapper;

    @MockitoBean
    private ResumeMapper resumeMapper;

    @MockitoBean
    private ResumeParser resumeParser;

    @MockitoBean
    private DocumentTextExtractor documentTextExtractor;

    @Test
    void listRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/resumes"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void listUsesAuthenticatedUser() throws Exception {
        mvc.perform(get("/api/resumes").header("Authorization", "Bearer " + jwtService.createToken(7L, "alice")))
                .andExpect(status().isOk());
    }

    @Test
    void getByIdDoesNotExposeAnotherUsersResume() throws Exception {
        given(resumeMapper.selectByIdAndUserId(9L, 7L)).willReturn(null);

        mvc.perform(get("/api/resumes/9").header("Authorization", "Bearer " + jwtService.createToken(7L, "alice")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RESUME_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("简历不存在"));
    }

    @Test
    void parseExtractsAndParsesWithoutPersisting() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "resume.pdf", "application/pdf", "%PDF-1.4".getBytes());
        given(documentTextExtractor.extract(org.mockito.ArgumentMatchers.any())).willReturn("提取出来的简历原文内容超过二十个字符用于测试");
        given(resumeParser.parse("提取出来的简历原文内容超过二十个字符用于测试")).willReturn(new ResumeStructuredData(
                "Java 后端", List.of("Java"), List.of(), List.of()));

        mvc.perform(multipart("/api/resumes/parse").file(file)
                        .header("Authorization", "Bearer " + jwtService.createToken(7L, "alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rawText").value("提取出来的简历原文内容超过二十个字符用于测试"))
                .andExpect(jsonPath("$.data.structuredData.targetRole").value("Java 后端"));

        org.mockito.Mockito.verifyNoInteractions(resumeMapper);
    }

    @Test
    void parseRequiresAuthentication() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "resume.pdf", "application/pdf", "%PDF-1.4".getBytes());
        mvc.perform(multipart("/api/resumes/parse").file(file))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void createWithStructuredDataRejectsMissingMandatoryFields() throws Exception {
        String body = """
                {"title":"我的简历","rawText":"由结构化数据生成的原文内容超过二十个字符",
                 "targetRole":"Java 后端","targetCity":"青岛",
                 "structuredData":{"contact":{"name":"小明"},"targetRole":"Java 后端","skills":[],"education":[],"workExperience":[],"projects":[],"honors":[]}}
                """;
        mvc.perform(post("/api/resumes").contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("Authorization", "Bearer " + jwtService.createToken(7L, "alice")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RESUME_FIELDS_REQUIRED"));
    }
}
