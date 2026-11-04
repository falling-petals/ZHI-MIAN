package com.qtech.zhimian.ai;

import com.qtech.zhimian.common.exception.BusinessException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.converter.StructuredOutputConverter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

@Component
@Profile("!demo")
public class StructuredAiClient {

    private static final Logger log = LoggerFactory.getLogger(StructuredAiClient.class);
    private static final String RETRY_INSTRUCTION = "仅按给定 JSON Schema 返回合法 JSON。";

    private final ObjectProvider<ChatClient> chatClientProvider;
    private final Validator validator;

    public StructuredAiClient(ObjectProvider<ChatClient> chatClientProvider, Validator validator) {
        this.chatClientProvider = chatClientProvider;
        this.validator = validator;
    }

    public <T> T call(String systemPrompt, String userPrompt, Class<T> outputType) {
        ChatClient chatClient = chatClientProvider.getIfAvailable();
        if (chatClient == null) {
            throw new BusinessException("AI_OUTPUT_INVALID", "AI 服务未配置");
        }

        BeanOutputConverter<T> converter = new BeanOutputConverter<>(outputType);
        String schemaInstruction = converter.getFormat() + "\n字段长度、数量、数值范围与必填规则必须严格满足输出 DTO 的 Jakarta Validation 注解。";
        String retryInstruction = RETRY_INSTRUCTION;
        for (int attempt = 0; attempt < 2; attempt++) {
            String system = systemPrompt + "\n" + schemaInstruction;
            if (attempt == 1) {
                system += "\n" + retryInstruction;
            }
            try {
                T result = chatClient.prompt()
                        .system(system)
                        .user(userPrompt)
                        .call()
                        .entity((StructuredOutputConverter<T>) converter);
                validate(result);
                return result;
            } catch (RuntimeException exception) {
                if (exception instanceof OutputValidationException validationException) {
                    log.warn("AI结构化输出失败 outputType={} attempt={} stage=validation invalidFields={}",
                            outputType.getSimpleName(), attempt + 1, validationException.invalidFields());
                    retryInstruction = RETRY_INSTRUCTION + " 上一次输出未满足以下字段规则："
                            + validationException.retryConstraints();
                } else {
                    log.warn("AI结构化输出失败 outputType={} attempt={} stage=conversion exceptionType={}",
                            outputType.getSimpleName(), attempt + 1, exception.getClass().getSimpleName());
                }
            }
        }
        throw new BusinessException("AI_OUTPUT_INVALID", "AI 输出格式不合法");
    }

    private <T> void validate(T result) {
        if (result == null) {
            throw new IllegalArgumentException("AI 输出为空");
        }
        Set<ConstraintViolation<T>> violations = validator.validate(result);
        if (!violations.isEmpty()) {
            String invalidFields = violations.stream()
                    .map(violation -> violation.getPropertyPath().toString())
                    .sorted()
                    .collect(Collectors.joining(","));
            String retryConstraints = violations.stream()
                    .map(this::retryConstraint)
                    .sorted()
                    .collect(Collectors.joining("；"));
            throw new OutputValidationException(invalidFields, retryConstraints);
        }
    }

    private String retryConstraint(ConstraintViolation<?> violation) {
        String field = violation.getPropertyPath().toString().replace(".<list element>", "");
        Object annotation = violation.getConstraintDescriptor().getAnnotation();
        if (annotation instanceof Size size) {
            boolean collection = violation.getInvalidValue() instanceof java.util.Collection<?>;
            String unit = collection ? "项" : "个字符";
            if (size.min() > 0) {
                return field + " 需为 " + size.min() + " 至 " + size.max() + " " + unit;
            }
            return field + " 最多 " + size.max() + " " + unit;
        }
        if (annotation instanceof Min min) {
            return field + " 不小于 " + min.value();
        }
        if (annotation instanceof Max max) {
            return field + " 不大于 " + max.value();
        }
        if (annotation instanceof NotBlank) {
            return field + " 不能为空";
        }
        if (annotation instanceof Pattern pattern) {
            return field + " 必须符合格式 " + pattern.regexp();
        }
        return field + " 必须满足 JSON Schema 与字段校验规则";
    }

    private static final class OutputValidationException extends IllegalArgumentException {

        private final String invalidFields;
        private final String retryConstraints;

        private OutputValidationException(String invalidFields, String retryConstraints) {
            super("AI 输出未通过校验");
            this.invalidFields = invalidFields;
            this.retryConstraints = retryConstraints;
        }

        private String invalidFields() {
            return invalidFields;
        }

        private String retryConstraints() {
            return retryConstraints;
        }
    }
}
