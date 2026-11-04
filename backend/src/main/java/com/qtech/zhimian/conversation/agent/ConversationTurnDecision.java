package com.qtech.zhimian.conversation.agent;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record ConversationTurnDecision(
        @NotNull ConversationTurnIntent intent,
        @NotBlank @Size(max = 1200) String reply,
        @Size(max = 100) String targetRole,
        @Size(max = 100) String city,
        @NotNull @Valid CandidateProfilePatch profilePatch,
        boolean collectingProfile,
        @NotNull @Size(max = 8) List<@NotBlank @Size(max = 40) String> missingProfileFields,
        boolean offerSaveResume,
        boolean offerStartInterview,
        @NotNull ConversationMaterialIntent materialIntent) {

    public ConversationTurnDecision(ConversationTurnIntent intent, String reply, String targetRole, String city) {
        this(intent, reply, targetRole, city, CandidateProfilePatch.empty(), false, List.of(), false, false,
                ConversationMaterialIntent.NONE);
    }

    public ConversationTurnDecision(ConversationTurnIntent intent, String reply, String targetRole, String city,
            boolean collectingProfile, List<String> missingProfileFields, boolean offerSaveResume,
            boolean offerStartInterview) {
        this(intent, reply, targetRole, city, CandidateProfilePatch.empty(), collectingProfile,
                missingProfileFields, offerSaveResume, offerStartInterview, ConversationMaterialIntent.NONE);
    }

    public ConversationTurnDecision(ConversationTurnIntent intent, String reply, String targetRole, String city,
            boolean collectingProfile, List<String> missingProfileFields, boolean offerSaveResume,
            boolean offerStartInterview, ConversationMaterialIntent materialIntent) {
        this(intent, reply, targetRole, city, CandidateProfilePatch.empty(), collectingProfile,
                missingProfileFields, offerSaveResume, offerStartInterview, materialIntent);
    }

    public ConversationTurnDecision normalized() {
        ConversationMaterialIntent normalizedIntent = materialIntent == null
                ? ConversationMaterialIntent.NONE
                : materialIntent == ConversationMaterialIntent.RESUME_DIAGNOSIS
                        ? ConversationMaterialIntent.RESUME_OPTIMIZATION : materialIntent;
        return new ConversationTurnDecision(intent, reply == null ? null : reply.strip(), clean(targetRole),
                clean(city), profilePatch == null ? CandidateProfilePatch.empty() : profilePatch.normalized(),
                collectingProfile, cleanFields(missingProfileFields), offerSaveResume,
                offerStartInterview, normalizedIntent);
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip();
    }

    private static List<String> cleanFields(List<String> fields) {
        if (fields == null) {
            return null;
        }
        return fields.stream().map(ConversationTurnDecision::clean).filter(value -> value != null).distinct().toList();
    }
}
