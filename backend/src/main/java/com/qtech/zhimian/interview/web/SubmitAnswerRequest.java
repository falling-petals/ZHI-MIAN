package com.qtech.zhimian.interview.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SubmitAnswerRequest(@NotBlank @Size(max = 4000) String answer) { }
