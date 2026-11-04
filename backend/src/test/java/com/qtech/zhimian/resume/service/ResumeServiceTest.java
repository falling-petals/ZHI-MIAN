package com.qtech.zhimian.resume.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.resume.entity.Resume;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import com.qtech.zhimian.resume.parser.ResumeParser;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import com.qtech.zhimian.resume.web.CreateResumeRequest;
import com.qtech.zhimian.resume.web.UpdateResumeRequest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class ResumeServiceTest {

    @Mock
    private ResumeMapper resumeMapper;

    @Mock
    private ResumeParser resumeParser;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private ResumeService resumeService;

    @Test
    void getByIdRejectsResumeOwnedByAnotherUserWithoutLeakingItsExistence() {
        given(resumeMapper.selectByIdAndUserId(9L, 1L)).willReturn(null);

        BusinessException exception = assertThrows(BusinessException.class, () -> resumeService.getById(1L, 9L));

        assertEquals("RESUME_NOT_FOUND", exception.getCode());
        assertEquals("简历不存在", exception.getMessage());
    }

    @Test
    void saveNextVersionUsesTheUsersMaximumVersionPlusOne() {
        given(resumeMapper.selectMaxVersionByUserId(7L)).willReturn(3);
        given(resumeParser.parse("有效简历原文内容超过二十个字符用于测试")).willReturn(null);
        given(resumeMapper.insert(any(Resume.class))).willAnswer(invocation -> {
            invocation.getArgument(0, Resume.class).setId(11L);
            return 1;
        });

        ResumeService.ResumeResult result = resumeService.saveNextVersion(7L,
                new CreateResumeRequest("后端工程师", "有效简历原文内容超过二十个字符用于测试", "后端工程师", "杭州"));

        ArgumentCaptor<Resume> captor = ArgumentCaptor.forClass(Resume.class);
        verify(resumeMapper).insert(captor.capture());
        assertEquals(4, captor.getValue().getVersionNo());
        assertEquals(4, result.versionNo());
    }

    @Test
    void saveStructuredVersionPersistsWithoutInvokingParser() throws Exception {
        given(resumeMapper.selectMaxVersionByUserId(7L)).willReturn(null);
        given(resumeMapper.insert(any(Resume.class))).willAnswer(invocation -> {
            invocation.getArgument(0, Resume.class).setId(21L);
            return 1;
        });
        ResumeStructuredData structured = new ResumeStructuredData(
                "Java 后端", List.of("Java"),
                List.of(new ResumeStructuredData.Education("青岛理工大学", "本科", "软件工程", "2021-2025")),
                List.of());
        given(objectMapper.writeValueAsString(structured)).willReturn("{}");

        ResumeService.ResumeResult result = resumeService.saveStructuredVersion(7L,
                new CreateResumeRequest("我的简历", "由结构化数据生成的原文内容超过二十个字符", "Java 后端", "青岛", structured),
                structured);

        verifyNoInteractions(resumeParser);
        assertEquals("Java 后端", result.structuredData().targetRole());
        assertEquals(1, result.versionNo());
    }

    @Test
    void createPersistsRawTextThenReturnsStructuredParsingError() {
        given(resumeMapper.selectMaxVersionByUserId(7L)).willReturn(null);
        given(resumeParser.parse("有效简历原文内容超过二十个字符用于测试"))
                .willThrow(new BusinessException("AI_OUTPUT_INVALID", "简历结构化解析失败"));
        given(resumeMapper.insert(any(Resume.class))).willAnswer(invocation -> {
            invocation.getArgument(0, Resume.class).setId(11L);
            return 1;
        });

        BusinessException exception = assertThrows(BusinessException.class, () -> resumeService.create(7L,
                new CreateResumeRequest("后端工程师", "有效简历原文内容超过二十个字符用于测试", "后端工程师", "杭州")));

        ArgumentCaptor<Resume> captor = ArgumentCaptor.forClass(Resume.class);
        verify(resumeMapper).insert(captor.capture());
        assertEquals(1, captor.getValue().getVersionNo());
        assertNull(captor.getValue().getStructuredData());
        assertEquals("AI_OUTPUT_INVALID", exception.getCode());
    }

    @Test
    void updateReparsesAndUpdatesTheOwnedActiveResume() {
        Resume existing = new Resume();
        existing.setId(12L);
        existing.setUserId(7L);
        existing.setVersionNo(2);
        given(resumeMapper.selectByIdAndUserId(12L, 7L)).willReturn(existing);
        given(resumeParser.parse("更新后的简历正文内容超过二十个字符用于测试")).willReturn(null);

        ResumeService.ResumeResult result = resumeService.update(7L, 12L,
                new UpdateResumeRequest("后端岗位简历", "更新后的简历正文内容超过二十个字符用于测试",
                        "Java 后端", "青岛"));

        verify(resumeMapper).updateById(existing);
        assertEquals("后端岗位简历", result.title());
        assertEquals("Java 后端", result.targetRole());
    }

    @Test
    void deleteSoftDeletesOnlyTheOwnedActiveResume() {
        given(resumeMapper.softDelete(12L, 7L)).willReturn(1);

        resumeService.delete(7L, 12L);

        verify(resumeMapper).softDelete(12L, 7L);
    }
}
