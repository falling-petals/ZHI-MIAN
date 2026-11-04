package com.qtech.zhimian.material.service;

import com.qtech.zhimian.common.exception.BusinessException;
import java.io.InputStream;
import org.apache.tika.Tika;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class DocumentTextExtractor {

    private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    private static final int MIN_TEXT_LENGTH = 20;
    private static final int MAX_TEXT_LENGTH = 20_000;

    public String extract(MultipartFile file) {
        if (file == null || !MediaType.APPLICATION_PDF_VALUE.equalsIgnoreCase(file.getContentType())) {
            throw new BusinessException("PDF_INVALID", "仅支持 PDF 文件");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BusinessException("PDF_TOO_LARGE", "PDF 文件不能超过 5MiB");
        }
        try (InputStream input = file.getInputStream()) {
            String text = new Tika().parseToString(input).strip();
            if (text.length() < MIN_TEXT_LENGTH) {
                throw new BusinessException("PDF_TEXT_INVALID", "PDF 未包含足够的可提取文本");
            }
            if (text.length() > MAX_TEXT_LENGTH) {
                throw new BusinessException("PDF_TEXT_INVALID", "PDF 提取文本不能超过 20000 个字符");
            }
            return text;
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException("PDF_INVALID", "PDF 文件解析失败");
        }
    }
}
