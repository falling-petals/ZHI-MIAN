package com.qtech.zhimian.analysis.service;

import com.qtech.zhimian.analysis.model.ResumeOptimizationChange;
import com.qtech.zhimian.analysis.model.ResumeOptimizationChange.Field;
import com.qtech.zhimian.analysis.model.ResumeOptimizationChange.Section;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.resume.parser.ResumeStructuredData;
import com.qtech.zhimian.resume.service.ResumeTextRenderer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ResumeOptimizationChangeService {
    private static final Pattern NUMBER = Pattern.compile("(?<![\\p{L}\\p{N}])\\d+(?:\\.\\d+)?%?");

    public List<ResumeOptimizationChange> build(ResumeStructuredData original,
            ResumeStructuredData candidate, String sourceRawText) {
        if (original == null || candidate == null) {
            return List.of();
        }
        List<ResumeOptimizationChange> changes = new ArrayList<>();
        Set<String> sourceNumbers = numericTokens((sourceRawText == null ? "" : sourceRawText)
                + "\n" + ResumeTextRenderer.render(original));
        addSkillsChange(changes, original.skills(), candidate.skills());
        addEducationChanges(changes, original.education(), candidate.education());
        addWorkChanges(changes, original.workExperience(), candidate.workExperience(), sourceNumbers);
        addProjectChanges(changes, original.projects(), candidate.projects(), sourceNumbers);
        return List.copyOf(changes);
    }

    public ResumeStructuredData apply(ResumeStructuredData current,
            List<ResumeOptimizationChange> selectedChanges) {
        if (current == null) {
            throw stale();
        }
        List<String> skills = new ArrayList<>(safe(current.skills()));
        List<ResumeStructuredData.Education> education = new ArrayList<>(safe(current.education()));
        List<ResumeStructuredData.WorkExperience> work = new ArrayList<>(safe(current.workExperience()));
        List<ResumeStructuredData.Project> projects = new ArrayList<>(safe(current.projects()));

        for (ResumeOptimizationChange change : selectedChanges) {
            switch (change.kind()) {
                case TEXT_REWRITE -> applyText(change, work, projects);
                case SKILL_ORGANIZATION -> {
                    if (change.skills() == null || !cleanList(skills).equals(change.skills().before())) throw stale();
                    skills = new ArrayList<>(change.skills().after());
                }
                case ENTRY_REORDER -> { }
            }
        }
        for (ResumeOptimizationChange change : selectedChanges) {
            if (change.kind() != ResumeOptimizationChange.Kind.ENTRY_REORDER) continue;
            if (change.reorder() == null) throw stale();
            switch (change.section()) {
                case EDUCATION -> education = reorder(education, change.reorder(), this::educationIdentity);
                case WORK_EXPERIENCE -> work = reorder(work, change.reorder(), this::workIdentity);
                case PROJECTS -> projects = reorder(projects, change.reorder(), this::projectIdentity);
                case SKILLS -> throw stale();
            }
        }
        return new ResumeStructuredData(current.contact(), current.targetRole(), current.targetIndustry(),
                current.expectedSalary(), List.copyOf(skills), List.copyOf(education), List.copyOf(work),
                List.copyOf(projects), safe(current.honors()));
    }

    private void addSkillsChange(List<ResumeOptimizationChange> changes, List<String> original,
            List<String> candidate) {
        List<String> before = cleanList(original);
        List<String> after = distinctSkills(candidate);
        if (!normalizedSkillSet(before).equals(normalizedSkillSet(after)) || before.equals(after)) return;
        changes.add(ResumeOptimizationChange.skills(nextId(changes), before, after));
    }

    private void addEducationChanges(List<ResumeOptimizationChange> changes,
            List<ResumeStructuredData.Education> original, List<ResumeStructuredData.Education> candidate) {
        List<ResumeStructuredData.Education> before = safe(original);
        List<ResumeStructuredData.Education> after = safe(candidate);
        Match match = match(before, after, this::educationIdentity);
        if (match.completePermutation() && !match.identityOrder()) {
            addReorder(changes, Section.EDUCATION, Field.EDUCATION_ORDER, "教育经历排序",
                    before, match.order(), this::educationIdentity, this::educationLabel);
        }
    }

    private void addWorkChanges(List<ResumeOptimizationChange> changes,
            List<ResumeStructuredData.WorkExperience> original,
            List<ResumeStructuredData.WorkExperience> candidate, Set<String> sourceNumbers) {
        List<ResumeStructuredData.WorkExperience> before = safe(original);
        List<ResumeStructuredData.WorkExperience> after = safe(candidate);
        Match match = match(before, after, this::workIdentity);
        for (int candidateIndex = 0; candidateIndex < after.size(); candidateIndex++) {
            int sourceIndex = match.order().get(candidateIndex);
            if (sourceIndex < 0) continue;
            ResumeStructuredData.WorkExperience source = before.get(sourceIndex);
            ResumeStructuredData.WorkExperience proposed = after.get(candidateIndex);
            addText(changes, Section.WORK_EXPERIENCE, Field.WORK_DESCRIPTION,
                    "工作经历 " + (sourceIndex + 1) + " · 描述", sourceIndex, null,
                    source.description(), proposed.description(), sourceNumbers);
            addHighlights(changes, Section.WORK_EXPERIENCE, Field.WORK_HIGHLIGHT,
                    "工作经历 " + (sourceIndex + 1) + " · 亮点", sourceIndex,
                    source.highlights(), proposed.highlights(), sourceNumbers);
        }
        if (match.completePermutation() && !match.identityOrder()) {
            addReorder(changes, Section.WORK_EXPERIENCE, Field.WORK_ORDER, "工作经历排序",
                    before, match.order(), this::workIdentity, this::workLabel);
        }
    }

    private void addProjectChanges(List<ResumeOptimizationChange> changes,
            List<ResumeStructuredData.Project> original, List<ResumeStructuredData.Project> candidate,
            Set<String> sourceNumbers) {
        List<ResumeStructuredData.Project> before = safe(original);
        List<ResumeStructuredData.Project> after = safe(candidate);
        Match match = match(before, after, this::projectIdentity);
        for (int candidateIndex = 0; candidateIndex < after.size(); candidateIndex++) {
            int sourceIndex = match.order().get(candidateIndex);
            if (sourceIndex < 0) continue;
            ResumeStructuredData.Project source = before.get(sourceIndex);
            ResumeStructuredData.Project proposed = after.get(candidateIndex);
            String prefix = "项目经历 " + (sourceIndex + 1) + " · ";
            addText(changes, Section.PROJECTS, Field.PROJECT_BACKGROUND, prefix + "背景", sourceIndex, null,
                    source.background(), proposed.background(), sourceNumbers);
            addText(changes, Section.PROJECTS, Field.PROJECT_DESCRIPTION, prefix + "描述", sourceIndex, null,
                    source.description(), proposed.description(), sourceNumbers);
            addText(changes, Section.PROJECTS, Field.PROJECT_RESULT, prefix + "成果", sourceIndex, null,
                    source.result(), proposed.result(), sourceNumbers);
            addHighlights(changes, Section.PROJECTS, Field.PROJECT_HIGHLIGHT, prefix + "亮点", sourceIndex,
                    source.highlights(), proposed.highlights(), sourceNumbers);
        }
        if (match.completePermutation() && !match.identityOrder()) {
            addReorder(changes, Section.PROJECTS, Field.PROJECT_ORDER, "项目经历排序",
                    before, match.order(), this::projectIdentity, this::projectLabel);
        }
    }

    private void addHighlights(List<ResumeOptimizationChange> changes, Section section, Field field,
            String labelPrefix, int entryIndex, List<String> original, List<String> candidate,
            Set<String> sourceNumbers) {
        List<String> before = safe(original);
        List<String> after = safe(candidate);
        if (before.size() != after.size()) return;
        for (int index = 0; index < before.size(); index++) {
            addText(changes, section, field, labelPrefix + " " + (index + 1), entryIndex, index,
                    before.get(index), after.get(index), sourceNumbers);
        }
    }

    private void addText(List<ResumeOptimizationChange> changes, Section section, Field field, String label,
            int entryIndex, Integer highlightIndex, String before, String after, Set<String> sourceNumbers) {
        if (!hasText(before) || !hasText(after) || equivalent(before, after)
                || !sourceNumbers.containsAll(numericTokens(after))) return;
        changes.add(ResumeOptimizationChange.text(nextId(changes), section, field, label, entryIndex,
                highlightIndex, before, after));
    }

    private <T> void addReorder(List<ResumeOptimizationChange> changes, Section section, Field field,
            String label, List<T> original, List<Integer> order, Function<T, String> identity,
            Function<T, String> display) {
        List<String> beforeLabels = original.stream().map(display).toList();
        List<String> afterLabels = order.stream().map(index -> display.apply(original.get(index))).toList();
        List<String> identities = original.stream().map(identity).toList();
        changes.add(ResumeOptimizationChange.reorder(nextId(changes), section, field, label,
                List.copyOf(order), beforeLabels, afterLabels, identities));
    }

    private void applyText(ResumeOptimizationChange change,
            List<ResumeStructuredData.WorkExperience> work, List<ResumeStructuredData.Project> projects) {
        ResumeOptimizationChange.TextRewritePayload payload = change.textRewrite();
        if (payload == null) throw stale();
        switch (change.field()) {
            case WORK_DESCRIPTION -> updateWorkDescription(work, payload);
            case WORK_HIGHLIGHT -> updateWorkHighlight(work, payload);
            case PROJECT_BACKGROUND, PROJECT_DESCRIPTION, PROJECT_RESULT -> updateProjectText(projects, change.field(), payload);
            case PROJECT_HIGHLIGHT -> updateProjectHighlight(projects, payload);
            default -> throw stale();
        }
    }

    private void updateWorkDescription(List<ResumeStructuredData.WorkExperience> items,
            ResumeOptimizationChange.TextRewritePayload payload) {
        ResumeStructuredData.WorkExperience item = itemAt(items, payload.entryIndex());
        if (!Objects.equals(item.description(), payload.before())) throw stale();
        items.set(payload.entryIndex(), new ResumeStructuredData.WorkExperience(item.organization(), item.role(),
                item.period(), payload.after(), safe(item.highlights())));
    }

    private void updateWorkHighlight(List<ResumeStructuredData.WorkExperience> items,
            ResumeOptimizationChange.TextRewritePayload payload) {
        ResumeStructuredData.WorkExperience item = itemAt(items, payload.entryIndex());
        List<String> highlights = replaceHighlight(item.highlights(), payload);
        items.set(payload.entryIndex(), new ResumeStructuredData.WorkExperience(item.organization(), item.role(),
                item.period(), item.description(), highlights));
    }

    private void updateProjectText(List<ResumeStructuredData.Project> items, Field field,
            ResumeOptimizationChange.TextRewritePayload payload) {
        ResumeStructuredData.Project item = itemAt(items, payload.entryIndex());
        String current = switch (field) {
            case PROJECT_BACKGROUND -> item.background();
            case PROJECT_DESCRIPTION -> item.description();
            case PROJECT_RESULT -> item.result();
            default -> throw stale();
        };
        if (!Objects.equals(current, payload.before())) throw stale();
        items.set(payload.entryIndex(), new ResumeStructuredData.Project(item.name(), item.period(), item.role(),
                field == Field.PROJECT_BACKGROUND ? payload.after() : item.background(), item.technologyStack(),
                field == Field.PROJECT_RESULT ? payload.after() : item.result(),
                field == Field.PROJECT_DESCRIPTION ? payload.after() : item.description(), safe(item.highlights())));
    }

    private void updateProjectHighlight(List<ResumeStructuredData.Project> items,
            ResumeOptimizationChange.TextRewritePayload payload) {
        ResumeStructuredData.Project item = itemAt(items, payload.entryIndex());
        List<String> highlights = replaceHighlight(item.highlights(), payload);
        items.set(payload.entryIndex(), new ResumeStructuredData.Project(item.name(), item.period(), item.role(),
                item.background(), item.technologyStack(), item.result(), item.description(), highlights));
    }

    private List<String> replaceHighlight(List<String> values,
            ResumeOptimizationChange.TextRewritePayload payload) {
        if (payload.highlightIndex() == null) throw stale();
        List<String> highlights = new ArrayList<>(safe(values));
        String current = itemAt(highlights, payload.highlightIndex());
        if (!Objects.equals(current, payload.before())) throw stale();
        highlights.set(payload.highlightIndex(), payload.after());
        return List.copyOf(highlights);
    }

    private <T> List<T> reorder(List<T> current, ResumeOptimizationChange.ReorderPayload payload,
            Function<T, String> identity) {
        if (!current.stream().map(identity).toList().equals(payload.identityKeys())
                || payload.afterOrder().size() != current.size()
                || new LinkedHashSet<>(payload.afterOrder()).size() != current.size()
                || payload.afterOrder().stream().anyMatch(index -> index == null || index < 0 || index >= current.size())) {
            throw stale();
        }
        return payload.afterOrder().stream().map(current::get).toList();
    }

    private <T> Match match(List<T> original, List<T> candidate, Function<T, String> identity) {
        Map<String, ArrayDeque<Integer>> available = new LinkedHashMap<>();
        for (int index = 0; index < original.size(); index++) {
            available.computeIfAbsent(identity.apply(original.get(index)), ignored -> new ArrayDeque<>()).add(index);
        }
        List<Integer> order = new ArrayList<>();
        boolean allMatched = candidate.size() == original.size();
        for (T item : candidate) {
            ArrayDeque<Integer> indexes = available.get(identity.apply(item));
            int matched = indexes == null || indexes.isEmpty() ? -1 : indexes.removeFirst();
            order.add(matched);
            if (matched < 0) allMatched = false;
        }
        boolean exhausted = available.values().stream().allMatch(ArrayDeque::isEmpty);
        return new Match(List.copyOf(order), allMatched && exhausted);
    }

    private String educationIdentity(ResumeStructuredData.Education item) {
        return key(item.school(), item.degree(), item.major(), item.period());
    }

    private String workIdentity(ResumeStructuredData.WorkExperience item) {
        return key(item.organization(), item.role(), item.period());
    }

    private String projectIdentity(ResumeStructuredData.Project item) {
        return key(item.name(), item.period(), item.role());
    }

    private String educationLabel(ResumeStructuredData.Education item) {
        return firstText(item.school(), "未命名学校");
    }

    private String workLabel(ResumeStructuredData.WorkExperience item) {
        return firstText(item.organization(), item.role(), "未命名工作经历");
    }

    private String projectLabel(ResumeStructuredData.Project item) {
        return firstText(item.name(), "未命名项目");
    }

    private String key(String... values) {
        return java.util.Arrays.stream(values).map(this::normalize).reduce((left, right) -> left + "|" + right)
                .orElse("");
    }

    private String firstText(String... values) {
        return java.util.Arrays.stream(values).filter(this::hasText).findFirst().orElse(values[values.length - 1]);
    }

    private Set<String> normalizedSkillSet(List<String> values) {
        Set<String> normalized = new LinkedHashSet<>();
        values.stream().map(value -> normalize(value).toLowerCase(Locale.ROOT)).filter(value -> !value.isEmpty())
                .forEach(normalized::add);
        return normalized;
    }

    private List<String> distinctSkills(List<String> values) {
        Map<String, String> distinct = new LinkedHashMap<>();
        for (String value : cleanList(values)) {
            distinct.putIfAbsent(normalize(value).toLowerCase(Locale.ROOT), value);
        }
        return List.copyOf(distinct.values());
    }

    private List<String> cleanList(List<String> values) {
        return safe(values).stream().filter(this::hasText).map(String::strip).toList();
    }

    private Set<String> numericTokens(String value) {
        Set<String> tokens = new LinkedHashSet<>();
        Matcher matcher = NUMBER.matcher(value == null ? "" : value);
        while (matcher.find()) tokens.add(matcher.group());
        return tokens;
    }

    private boolean equivalent(String left, String right) {
        return normalize(left).equals(normalize(right));
    }

    private String normalize(String value) {
        return value == null ? "" : value.strip().replaceAll("\\s+", " ");
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String nextId(List<ResumeOptimizationChange> changes) {
        return "change-" + (changes.size() + 1);
    }

    private <T> T itemAt(List<T> values, int index) {
        if (index < 0 || index >= values.size()) throw stale();
        return values.get(index);
    }

    private <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
    }

    private BusinessException stale() {
        return new BusinessException("RESUME_OPTIMIZATION_STALE", "简历已发生变化，请重新运行优化后再保存");
    }

    private record Match(List<Integer> order, boolean completePermutation) {
        boolean identityOrder() {
            if (!completePermutation) return false;
            for (int index = 0; index < order.size(); index++) {
                if (order.get(index) != index) return false;
            }
            return true;
        }
    }
}
