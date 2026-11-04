package com.qtech.zhimian.conversation.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.agent.CandidateProfilePatch;
import com.qtech.zhimian.conversation.entity.ConversationMessage;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.web.SaveTemporaryProfileRequest;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import com.qtech.zhimian.resume.service.ResumeReadinessPolicy;
import com.qtech.zhimian.resume.service.ResumeService;
import com.qtech.zhimian.resume.web.CreateResumeRequest;
import com.qtech.zhimian.resume.web.UpdateResumeRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Stores only facts explicitly stated in the conversation, never inferred resume data. */
@Service
public class TemporaryProfileService {
    private static final Validator FALLBACK_VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();
    private static final Pattern CITY = Pattern.compile("(?:在|去|到)?(北京|上海|广州|深圳|杭州|成都|武汉|南京|苏州|重庆|西安|天津|长沙|厦门|青岛)");
    private static final Pattern ROLE = Pattern.compile(
            "(?i)((?:Java|Python|Go|C\\+\\+)?(?:后端|前端|全栈|数据|算法|测试|产品|运维)(?:开发)?(?:工程师|实习岗|岗位|职位)?|(?:开发工程师|实习岗))");
    /** Prompts auto-sent by the frontend workflow entry, never real candidate facts. */
    private static final List<String> WORKFLOW_PROMPT_PREFIXES = List.of("请使用我刚选择的简历", "请使用我选择的简历");
    private static final Pattern SKILLS = Pattern.compile("(?:熟悉|掌握|会用|使用)([^。；;]{2,100})");
    private static final Pattern PROJECT = Pattern.compile("(?:做过|参与过|负责过)([^。；;]{2,160})");
    private static final Pattern NAME = Pattern.compile("(?:我叫|姓名[:：]?)([\\p{IsHan}A-Za-z·]{2,30})");
    private static final Pattern NAME_WITH_CONTACT = Pattern.compile(
            "^\\s*([\\p{IsHan}A-Za-z·]{2,30})\\s*[,，、\\s]+(?=(?:1[3-9]\\d{9}|[A-Za-z0-9._%+-]+@))");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(1[3-9]\\d{9})(?!\\d)");
    private static final Pattern EMAIL = Pattern.compile("([A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})");

    private final ObjectMapper objectMapper;
    private final ResumeService resumeService;
    private final Validator validator;
    private final ResumeReadinessPolicy readinessPolicy = new ResumeReadinessPolicy();

    public TemporaryProfileService(ObjectMapper objectMapper) {
        this(objectMapper, null, FALLBACK_VALIDATOR);
    }

    public TemporaryProfileService(ObjectMapper objectMapper, ResumeService resumeService) {
        this(objectMapper, resumeService, FALLBACK_VALIDATOR);
    }

    @Autowired
    public TemporaryProfileService(ObjectMapper objectMapper, ResumeService resumeService, Validator validator) {
        this.objectMapper = objectMapper;
        this.resumeService = resumeService;
        this.validator = validator;
    }

    public Profile update(ConversationSession session, String message) {
        if (isWorkflowPrompt(message)) {
            return readProfile(session);
        }
        Map<String, Object> facts = read(session.getTemporaryProfileJson());
        String normalized = message.replaceAll("\\s+", "").trim();
        String role = isJobIntent(normalized) ? match(ROLE, normalized) : null;
        if (role != null) {
            facts.put("role", role);
            session.setTargetRole(role);
        }
        String city = match(CITY, normalized);
        if (city != null) {
            facts.put("city", city);
            session.setCity(city);
        }
        addFact(facts, "skills", match(SKILLS, message));
        addLanguageSkill(facts, normalized);
        addFact(facts, "projects", match(PROJECT, message));
        String name = match(NAME, message);
        putFact(facts, "name", name == null ? match(NAME_WITH_CONTACT, message) : name);
        String contact = match(EMAIL, message);
        if (contact == null) {
            contact = match(PHONE, message);
        }
        putFact(facts, "contact", contact);
        session.setTemporaryProfileJson(write(facts));
        return new Profile(session.getTargetRole(), session.getCity(), facts);
    }

    public Profile rebuild(ConversationSession session, List<ConversationMessage> messages) {
        Map<String, Object> existing = read(session.getTemporaryProfileJson());
        Map<String, Object> preserved = new LinkedHashMap<>();
        if (existing.containsKey("jobDescription")) {
            preserved.put("jobDescription", existing.get("jobDescription"));
        }
        if (existing.containsKey("jobDescriptionName")) {
            preserved.put("jobDescriptionName", existing.get("jobDescriptionName"));
        }
        session.setTargetRole(null);
        session.setCity(null);
        session.setTemporaryProfileJson(write(preserved));
        Profile profile = readProfile(session);
        for (ConversationMessage message : messages) {
            if ("USER".equals(message.getRole()) && message.getContent() != null && !message.getContent().isBlank()) {
                profile = update(session, message.getContent());
            }
        }
        return profile;
    }

    public Profile readProfile(ConversationSession session) {
        return new Profile(session.getTargetRole(), session.getCity(), read(session.getTemporaryProfileJson()));
    }

    public void attachJobDescription(ConversationSession session, String jobDescription, String name) {
        String text = clean(jobDescription);
        if (text == null) {
            return;
        }
        Map<String, Object> facts = read(session.getTemporaryProfileJson());
        facts.put("jobDescription", text);
        facts.put("jobDescriptionName", clean(name) == null ? "岗位说明" : clean(name));
        session.setTemporaryProfileJson(write(facts));
    }

    public MaterialContext readMaterialContext(ConversationSession session) {
        Map<String, Object> facts = read(session.getTemporaryProfileJson());
        return new MaterialContext(stringFact(facts, "jobDescriptionName"),
                stringFact(facts, "jobDescription"));
    }

    public String profileContextJson(ConversationSession session) {
        Map<String, Object> facts = read(session.getTemporaryProfileJson());
        facts.remove("jobDescriptionName");
        facts.remove("jobDescription");
        return write(facts);
    }

    public Profile applyAgentFacts(ConversationSession session, String targetRole, String city) {
        return applyAgentFacts(session, targetRole, city, CandidateProfilePatch.empty());
    }

    public Profile applyAgentFacts(ConversationSession session, String targetRole, String city,
            CandidateProfilePatch profilePatch) {
        Map<String, Object> facts = read(session.getTemporaryProfileJson());
        String roleValue = clean(targetRole);
        if (roleValue != null) {
            session.setTargetRole(roleValue);
            facts.put("role", roleValue);
        }
        String cityValue = clean(city);
        if (cityValue != null) {
            session.setCity(cityValue);
            facts.put("city", cityValue);
        }
        CandidateProfilePatch patch = profilePatch == null ? CandidateProfilePatch.empty() : profilePatch.normalized();
        putFact(facts, "name", patch.name());
        if (validContact(patch.contact())) {
            putFact(facts, "contact", patch.contact());
        }
        putFact(facts, "education", patch.education());
        patch.skills().forEach(skill -> addFact(facts, "skills", skill));
        patch.projects().forEach(project -> addFact(facts, "projects", project));
        session.setTemporaryProfileJson(write(facts));
        return new Profile(session.getTargetRole(), session.getCity(), facts);
    }

    public ProfileReadiness profileReadiness(ConversationSession session) {
        Profile profile = readProfile(session);
        String education = stringFact(profile.facts(), "education");
        ResumeStructuredData readinessData = new ResumeStructuredData(
                new ResumeStructuredData.Contact(stringFact(profile.facts(), "name"), profile.city(), null, null),
                profile.role(), null, null, listFact(profile.facts(), "skills"),
                education == null ? List.of()
                        : List.of(new ResumeStructuredData.Education(education, null, null, null)),
                List.of(), List.of(), List.of());
        ResumeReadinessPolicy.Result readiness = readinessPolicy.evaluate(readinessData);
        boolean canStartInterview = profile.role() != null && !profile.role().isBlank()
                && !listFact(profile.facts(), "projects").isEmpty();
        return new ProfileReadiness(readiness.labels(), readiness.ready(), canStartInterview);
    }

    public boolean hasUnsavedCandidateFacts(ConversationSession session) {
        Map<String, Object> facts = read(session.getTemporaryProfileJson());
        return stringFact(facts, "name") != null
                || stringFact(facts, "contact") != null
                || stringFact(facts, "education") != null
                || !listFact(facts, "skills").isEmpty()
                || !listFact(facts, "projects").isEmpty();
    }

    public Profile requireInterviewProfile(ConversationSession session) {
        Profile profile = readProfile(session);
        if (profile.role() == null || profile.role().isBlank()
                || listFact(profile.facts(), "projects").isEmpty()) {
            throw new BusinessException("TEMPORARY_PROFILE_INCOMPLETE", "开始面试前请补充目标岗位和至少一段项目经历");
        }
        return profile;
    }

    public ResumeService.ResumeResult save(Long userId, ConversationSession session,
            SaveTemporaryProfileRequest request) {
        if (resumeService == null) {
            throw new IllegalStateException("Resume service is unavailable");
        }
        Profile profile = readProfile(session);
        ResumeService.ResumeResult baseResume = session.getResumeId() == null ? null
                : resumeService.getById(userId, session.getResumeId());
        ProfileReadiness readiness = profileReadiness(session);
        if (baseResume == null && !readiness.canSave()) {
            throw new BusinessException("TEMPORARY_PROFILE_INCOMPLETE",
                    "保存前还需补充：" + String.join("、", readiness.saveMissingFields()));
        }
        String name = stringFact(profile.facts(), "name");
        String contact = stringFact(profile.facts(), "contact");
        List<String> skills = listFact(profile.facts(), "skills");
        List<String> projectFacts = listFact(profile.facts(), "projects");
        ResumeStructuredData structuredData = baseResume == null
                ? newStructuredData(profile, name, contact, skills, projectFacts)
                : mergeStructuredData(baseResume.structuredData(), profile, name, contact, skills, projectFacts);
        if (!validator.validate(structuredData).isEmpty()) {
            throw new BusinessException("RESUME_DATA_INVALID", "简历内容不符合保存要求，请精简过长的技能或项目描述");
        }
        readinessPolicy.requireReady(structuredData);
        String title = requestedTitle(request, baseResume, profile.role());
        String supplement = rawText(name, contact, profile, skills, projectFacts);
        String rawText = baseResume == null ? supplement : appendSupplement(baseResume.rawText(), supplement);
        String targetRole = firstText(profile.role(), baseResume == null ? null : baseResume.targetRole());
        String targetCity = firstText(profile.city(), baseResume == null ? null : baseResume.targetCity());
        CreateResumeRequest createRequest = new CreateResumeRequest(title, rawText, targetRole, targetCity);
        if (request != null && request.overwrite()) {
            Long resumeId = request.resumeId() == null ? session.getResumeId() : request.resumeId();
            if (resumeId == null) {
                throw new BusinessException("RESUME_NOT_FOUND", "请选择要覆盖的简历");
            }
            return resumeService.updateStructured(userId, resumeId,
                    new UpdateResumeRequest(title, rawText, targetRole, targetCity), structuredData);
        }
        return resumeService.saveStructuredVersion(userId, createRequest, structuredData);
    }

    private ResumeStructuredData newStructuredData(Profile profile, String name, String contact,
            List<String> skills, List<String> projectFacts) {
        ResumeStructuredData.Contact structuredContact = new ResumeStructuredData.Contact(name, null,
                isPhone(contact) ? contact : null, isEmail(contact) ? contact : null);
        String education = stringFact(profile.facts(), "education");
        List<ResumeStructuredData.Education> educationItems = education == null ? List.of()
                : List.of(new ResumeStructuredData.Education(education, null, null, null));
        return new ResumeStructuredData(structuredContact, profile.role(), null, null, skills, educationItems,
                List.of(), projectFacts.stream().map(this::projectFromFact).toList(), List.of());
    }

    private ResumeStructuredData mergeStructuredData(ResumeStructuredData base, Profile profile, String name,
            String contact, List<String> skills, List<String> projectFacts) {
        ResumeStructuredData safeBase = base == null
                ? new ResumeStructuredData(null, null, null, null, List.of(), List.of(), List.of(), List.of(), List.of())
                : base;
        ResumeStructuredData.Contact baseContact = safeBase.contact();
        ResumeStructuredData.Contact mergedContact = new ResumeStructuredData.Contact(
                firstText(name, baseContact == null ? null : baseContact.name()),
                baseContact == null ? null : baseContact.city(),
                isPhone(contact) ? contact : baseContact == null ? null : baseContact.phone(),
                isEmail(contact) ? contact : baseContact == null ? null : baseContact.email());
        List<ResumeStructuredData.Education> education = new ArrayList<>(safeList(safeBase.education()));
        String educationFact = stringFact(profile.facts(), "education");
        if (educationFact != null && education.stream().noneMatch(item -> educationFact.equals(item.school()))) {
            education.add(new ResumeStructuredData.Education(educationFact, null, null, null));
        }
        List<ResumeStructuredData.Project> projects = new ArrayList<>(safeList(safeBase.projects()));
        for (String fact : projectFacts) {
            if (projects.stream().noneMatch(item -> fact.equals(item.description()))) {
                projects.add(projectFromFact(fact));
            }
        }
        return new ResumeStructuredData(mergedContact, firstText(profile.role(), safeBase.targetRole()),
                safeBase.targetIndustry(), safeBase.expectedSalary(), mergeDistinct(safeBase.skills(), skills),
                List.copyOf(education), safeList(safeBase.workExperience()), List.copyOf(projects),
                safeList(safeBase.honors()));
    }

    private ResumeStructuredData.Project projectFromFact(String description) {
        return new ResumeStructuredData.Project("会话项目", null, description, List.of());
    }

    private List<String> mergeDistinct(List<String> base, List<String> additions) {
        LinkedHashSet<String> values = new LinkedHashSet<>(safeList(base));
        values.addAll(additions);
        return List.copyOf(values);
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private String requestedTitle(SaveTemporaryProfileRequest request, ResumeService.ResumeResult base,
            String role) {
        if (request != null && request.title() != null && !request.title().isBlank()) {
            return request.title().strip();
        }
        if (base != null && base.title() != null && !base.title().isBlank()) {
            return base.title();
        }
        return (role == null || role.isBlank() ? "我的" : role) + " 简历";
    }

    private String appendSupplement(String baseRawText, String supplement) {
        if (baseRawText == null || baseRawText.isBlank()) {
            return supplement;
        }
        if (supplement == null || supplement.isBlank()) {
            return baseRawText;
        }
        String section = "对话补充\n" + supplement;
        if (baseRawText.contains(section)) {
            return baseRawText;
        }
        return baseRawText + "\n\n" + section;
    }

    private String firstText(String preferred, String fallback) {
        return preferred == null || preferred.isBlank() ? fallback : preferred;
    }

    private boolean isPhone(String value) {
        return value != null && PHONE.matcher(value).matches();
    }

    private boolean isEmail(String value) {
        return value != null && EMAIL.matcher(value).matches();
    }

    public void discard(ConversationSession session) {
        session.setTemporaryProfileJson(null);
    }

    private String match(Pattern pattern, String value) {
        Matcher matcher = pattern.matcher(value);
        return matcher.find() ? matcher.group(1).trim() : null;
    }

    private String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private boolean isWorkflowPrompt(String message) {
        if (message == null) {
            return true;
        }
        String normalized = message.replaceAll("\\s+", "").trim();
        return WORKFLOW_PROMPT_PREFIXES.stream().anyMatch(normalized::startsWith);
    }

    private boolean isJobIntent(String value) {
        return value.contains("找工作") || value.contains("求职") || value.contains("面试") || value.contains("应聘")
                || value.contains("岗位") || value.contains("岗") || value.contains("职位") || ROLE.matcher(value).find();
    }

    private void putFact(Map<String, Object> facts, String key, String fact) {
        if (fact != null && !fact.isBlank()) {
            facts.put(key, fact);
        }
    }

    private void addLanguageSkill(Map<String, Object> facts, String value) {
        for (String language : List.of("Java", "Python", "Go", "C++")) {
            if (value.toLowerCase().contains(language.toLowerCase())) {
                addFact(facts, "skills", language);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void addFact(Map<String, Object> facts, String key, String fact) {
        if (fact == null || fact.isBlank()) {
            return;
        }
        List<String> values = new ArrayList<>((List<String>) facts.getOrDefault(key, List.of()));
        if (!values.contains(fact)) {
            values.add(fact);
        }
        facts.put(key, values);
    }

    private boolean validContact(String contact) {
        return contact != null && (PHONE.matcher(contact).matches() || EMAIL.matcher(contact).matches());
    }

    private String stringFact(Map<String, Object> facts, String key) {
        Object value = facts.get(key);
        return value instanceof String string && !string.isBlank() ? string : null;
    }

    private List<String> listFact(Map<String, Object> facts, String key) {
        Object value = facts.get(key);
        if (!(value instanceof List<?> values)) {
            return List.of();
        }
        return values.stream().filter(String.class::isInstance).map(String.class::cast)
                .filter(item -> !item.isBlank()).toList();
    }

    private String rawText(String name, String contact, Profile profile, List<String> skills, List<String> projects) {
        List<String> lines = new ArrayList<>();
        if (name != null && !name.isBlank()) {
            lines.add("姓名：" + name);
        }
        if (contact != null && !contact.isBlank()) {
            lines.add("联系方式：" + contact);
        }
        if (profile.role() != null && !profile.role().isBlank()) {
            lines.add("目标岗位：" + profile.role());
        }
        if (profile.city() != null && !profile.city().isBlank()) {
            lines.add("目标城市：" + profile.city());
        }
        String education = stringFact(profile.facts(), "education");
        if (education != null) {
            lines.add("教育背景：" + education);
        }
        if (!skills.isEmpty()) {
            lines.add("技能：" + String.join("、", skills));
        }
        if (!projects.isEmpty()) {
            lines.add("项目经历：" + String.join("；", projects));
        }
        return String.join("\n", lines);
    }

    private Map<String, Object> read(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() { });
        } catch (JsonProcessingException exception) {
            return new LinkedHashMap<>();
        }
    }

    private String write(Map<String, Object> facts) {
        try {
            return objectMapper.writeValueAsString(facts);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Temporary profile cannot be serialized", exception);
        }
    }

    public record Profile(String role, String city, Map<String, Object> facts) { }
    public record ProfileReadiness(List<String> saveMissingFields, boolean canSave,
            boolean canStartInterview) { }
    public record MaterialContext(String jobDescriptionName, String jobDescription) { }
}
