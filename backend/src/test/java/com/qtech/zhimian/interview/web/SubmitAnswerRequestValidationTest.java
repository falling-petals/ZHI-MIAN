package com.qtech.zhimian.interview.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

class SubmitAnswerRequestValidationTest {
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void acceptsNonEmptyAnswerShorterThanTenCharacters() {
        assertThat(validator.validate(new SubmitAnswerRequest("不会"))).isEmpty();
    }
}
