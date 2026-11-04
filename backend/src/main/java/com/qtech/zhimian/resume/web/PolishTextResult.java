package com.qtech.zhimian.resume.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PolishTextResult(@NotBlank @Size(max = 6000) String polishedText) {
}
