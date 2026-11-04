package com.qtech.zhimian.common.api;

import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.common.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

@WebMvcTest
@ActiveProfiles("test")
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionHandler.class, GlobalExceptionHandlerTest.TestController.class})
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void businessExceptionReturns400WithStableBody() throws Exception {
        mvc.perform(get("/test/business-error").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RESUME_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("简历不存在"));
    }

    @Test
    void requestParamValidationReturns400WithStableBody() throws Exception {
        mvc.perform(get("/test/validated").param("value", "").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("请求参数校验失败"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void missingRequiredRequestParamReturns400WithStableBody() throws Exception {
        mvc.perform(get("/test/required-param").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("请求参数校验失败"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void pathVariableTypeMismatchReturns400WithStableBody() throws Exception {
        mvc.perform(get("/test/path/not-a-long").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("请求参数校验失败"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void unreadableJsonBodyReturns400WithStableBody() throws Exception {
        mvc.perform(post("/test/body")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("请求参数校验失败"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void requestBodyValidationReturns400WithStableBody() throws Exception {
        mvc.perform(post("/test/body")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"   \"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("请求参数校验失败"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void pathVariableConstraintValidationReturns400WithStableBody() throws Exception {
        mvc.perform(get("/test/constrained-path/0").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("请求参数校验失败"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void unexpectedExceptionReturns500WithoutExceptionDetails() throws Exception {
        mvc.perform(get("/test/unexpected-error").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("服务器内部错误"))
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(content().string(not(containsString("sensitive exception detail"))))
                .andExpect(content().string(not(containsString("RuntimeException"))));
    }

    @RestController
    static class TestController {

        @GetMapping("/test/business-error")
        void businessError() {
            throw new BusinessException("RESUME_NOT_FOUND", "简历不存在");
        }

        @GetMapping("/test/validated")
        String validated(@RequestParam @NotBlank String value) {
            return value;
        }

        @GetMapping("/test/required-param")
        String requiredParam(@RequestParam String requiredValue) {
            return requiredValue;
        }

        @GetMapping("/test/path/{id}")
        Long path(@PathVariable Long id) {
            return id;
        }

        @PostMapping("/test/body")
        Body body(@RequestBody @Valid Body body) {
            return body;
        }

        @GetMapping("/test/constrained-path/{id}")
        Long constrainedPath(@PathVariable @Min(1) Long id) {
            return id;
        }

        @GetMapping("/test/unexpected-error")
        void unexpectedError() {
            throw new RuntimeException("sensitive exception detail");
        }

        record Body(@NotBlank String value) {
        }
    }
}
