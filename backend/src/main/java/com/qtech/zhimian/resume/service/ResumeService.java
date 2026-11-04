package com.qtech.zhimian.resume.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.resume.entity.Resume;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import com.qtech.zhimian.resume.parser.ResumeParser;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import com.qtech.zhimian.resume.web.CreateResumeRequest;
import com.qtech.zhimian.resume.web.UpdateResumeRequest;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
public class ResumeService {

    private static final int VERSION_INSERT_ATTEMPTS = 3;

    private final ResumeMapper resumeMapper;
    private final ResumeParser resumeParser;
    private final ObjectMapper objectMapper;

    public ResumeService(ResumeMapper resumeMapper, ResumeParser resumeParser, ObjectMapper objectMapper) {
        this.resumeMapper = resumeMapper;
        this.resumeParser = resumeParser;
        this.objectMapper = objectMapper;
    }

    public ResumeResult create(Long userId, CreateResumeRequest request) {
        return saveNextVersion(userId, request);
    }

    // 当前表没有根简历字段，版本号按同一用户的全部简历顺序递增。
    public ResumeResult saveNextVersion(Long userId, CreateResumeRequest request) {
        ResumeStructuredData structuredData = null;
        boolean parsingFailed = false;
        try {
            structuredData = resumeParser.parse(request.rawText());
        } catch (BusinessException exception) {
            if (!"AI_OUTPUT_INVALID".equals(exception.getCode())) {
                throw exception;
            }
            parsingFailed = true;
        }
        ResumeResult result = persistNextVersion(userId, request, structuredData);
        if (parsingFailed) {
            throw new BusinessException("AI_OUTPUT_INVALID", "简历结构化解析失败");
        }
        return result;
    }

    public ResumeResult saveStructuredVersion(Long userId, CreateResumeRequest request,
            ResumeStructuredData structuredData) {
        return persistNextVersion(userId, request, structuredData);
    }

    private ResumeResult persistNextVersion(Long userId, CreateResumeRequest request,
            ResumeStructuredData structuredData) {
        String structuredJson = serialize(structuredData);
        for (int attempt = 0; attempt < VERSION_INSERT_ATTEMPTS; attempt++) {
            Resume resume = new Resume();
            resume.setUserId(userId);
            resume.setTitle(request.title());
            resume.setVersionNo(nextVersion(userId));
            resume.setRawText(request.rawText());
            resume.setTargetRole(request.targetRole());
            resume.setTargetCity(request.targetCity());
            resume.setStructuredData(structuredJson);
            try {
                resumeMapper.insert(resume);
                return toResult(resume, structuredData);
            } catch (DuplicateKeyException exception) {
                if (attempt == VERSION_INSERT_ATTEMPTS - 1) {
                    throw new BusinessException("RESUME_VERSION_CONFLICT", "简历版本保存冲突，请重试");
                }
            }
        }
        throw new BusinessException("RESUME_VERSION_CONFLICT", "简历版本保存冲突，请重试");
    }

    public List<ResumeResult> list(Long userId) {
        return resumeMapper.selectByUserId(userId).stream().map(this::toResult).toList();
    }

    public ResumeResult getById(Long userId, Long id) {
        Resume resume = resumeMapper.selectByIdAndUserId(id, userId);
        if (resume == null) {
            throw new BusinessException("RESUME_NOT_FOUND", "简历不存在");
        }
        return toResult(resume);
    }

    public ResumeResult update(Long userId, Long id, UpdateResumeRequest request) {
        Resume resume = resumeMapper.selectByIdAndUserId(id, userId);
        if (resume == null) {
            throw new BusinessException("RESUME_NOT_FOUND", "简历不存在");
        }
        ResumeStructuredData structuredData = parseForUpdate(request.rawText());
        resume.setTitle(request.title());
        resume.setRawText(request.rawText());
        resume.setTargetRole(request.targetRole());
        resume.setTargetCity(request.targetCity());
        resume.setStructuredData(serialize(structuredData));
        resumeMapper.updateById(resume);
        return toResult(resume, structuredData);
    }

    public ResumeResult updateStructured(Long userId, Long id, UpdateResumeRequest request,
            ResumeStructuredData structuredData) {
        Resume resume = resumeMapper.selectByIdAndUserId(id, userId);
        if (resume == null) {
            throw new BusinessException("RESUME_NOT_FOUND", "简历不存在");
        }
        resume.setTitle(request.title());
        resume.setRawText(request.rawText());
        resume.setTargetRole(request.targetRole());
        resume.setTargetCity(request.targetCity());
        resume.setStructuredData(serialize(structuredData));
        resumeMapper.updateById(resume);
        return toResult(resume, structuredData);
    }

    public void delete(Long userId, Long id) {
        if (resumeMapper.softDelete(id, userId) == 0) {
            throw new BusinessException("RESUME_NOT_FOUND", "简历不存在");
        }
    }

    private ResumeStructuredData parseForUpdate(String rawText) {
        try {
            return resumeParser.parse(rawText);
        } catch (BusinessException exception) {
            if (!"AI_OUTPUT_INVALID".equals(exception.getCode())) {
                throw exception;
            }
            return null;
        }
    }

    private int nextVersion(Long userId) {
        Integer maximum = resumeMapper.selectMaxVersionByUserId(userId);
        return maximum == null ? 1 : maximum + 1;
    }

    private String serialize(ResumeStructuredData structuredData) {
        if (structuredData == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(structuredData);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("简历结构化数据序列化失败", exception);
        }
    }

    private ResumeResult toResult(Resume resume) {
        try {
            ResumeStructuredData structuredData = resume.getStructuredData() == null ? null
                    : objectMapper.readValue(resume.getStructuredData(), ResumeStructuredData.class);
            return toResult(resume, structuredData);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("简历结构化数据读取失败", exception);
        }
    }

    private ResumeResult toResult(Resume resume, ResumeStructuredData structuredData) {
        return new ResumeResult(resume.getId(), resume.getTitle(), resume.getVersionNo(), resume.getRawText(),
                resume.getTargetRole(), resume.getTargetCity(), structuredData);
    }

    public record ResumeResult(Long id, String title, Integer versionNo, String rawText, String targetRole,
                               String targetCity, ResumeStructuredData structuredData) { }
}
