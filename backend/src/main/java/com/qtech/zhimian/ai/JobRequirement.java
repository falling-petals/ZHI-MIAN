package com.qtech.zhimian.ai;

import jakarta.validation.constraints.Size;

import java.util.List;

public record JobRequirement(
        @Size(max = 30) List<@Size(max = 50) String> requiredSkills,
        @Size(max = 30) List<@Size(max = 50) String> preferredSkills,
        @Size(max = 30) List<@Size(max = 50) String> responsibilities,
        @Size(max = 50) String education,
        @Size(max = 50) String experience) {
}
