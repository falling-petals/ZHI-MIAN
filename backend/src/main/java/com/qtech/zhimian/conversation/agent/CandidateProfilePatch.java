package com.qtech.zhimian.conversation.agent;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Candidate facts explicitly stated by the user in the current turn. */
public record CandidateProfilePatch(
        @Size(max = 30) String name,
        @Size(max = 100) String contact,
        @Size(max = 200) String education,
        @Size(max = 30) List<@NotBlank @Size(max = 50) String> skills,
        @Size(max = 20) List<@NotBlank @Size(max = 500) String> projects) {

    public static CandidateProfilePatch empty() {
        return new CandidateProfilePatch(null, null, null, List.of(), List.of());
    }

    public CandidateProfilePatch normalized() {
        return new CandidateProfilePatch(clean(name), clean(contact), clean(education), cleanList(skills),
                cleanList(projects));
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static List<String> cleanList(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().map(CandidateProfilePatch::clean).filter(value -> value != null).distinct().toList();
    }
}
