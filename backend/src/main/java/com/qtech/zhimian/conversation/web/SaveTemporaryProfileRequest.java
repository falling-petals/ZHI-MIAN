package com.qtech.zhimian.conversation.web;

import jakarta.validation.constraints.Size;

public record SaveTemporaryProfileRequest(@Size(max = 200) String title, String mode, Long resumeId) {
    public SaveTemporaryProfileRequest(String title) {
        this(title, "NEW_VERSION", null);
    }

    public boolean overwrite() {
        return "OVERWRITE".equalsIgnoreCase(mode);
    }
}
