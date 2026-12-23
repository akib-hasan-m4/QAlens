package com.qalens.service.triage;

import com.qalens.ai.DefectMatcher;
import com.qalens.ai.DefectSearch;
import com.qalens.ai.TriageDecider;
import com.qalens.ai.TriageDecision;
import com.qalens.ai.TriageVote;
import com.qalens.common.ResourceNotFoundException;
import com.qalens.domain.Defect;
import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.repository.DefectRepository;
import com.qalens.repository.SimilarDefectRow;
import com.qalens.service.ai.AiSettingsService;
import com.qalens.service.defect.DefectTextChanged;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Duplicate and triage suggestions for a defect being filed or already filed (M11). One embedding search serves
 * both: the closest defects above the calibrated threshold are offered as possible duplicates, and the nearest
 * {@code k} vote on severity, priority and component. When an organisation admin has switched AI triage on, the
 * decision model chooses severity and priority from the defect text and that vote; if it fails, the vote is shown.
 * Suggestions are advice only: nothing changes until a person applies one.
 */
@Service
public class DefectSuggestionService {

    static final String SEVERITY_MEANING = "Severity is how badly the fault hurts users.";
    static final String PRIORITY_MEANING = "Priority is how soon it should be fixed.";

    private final DefectMatcher matcher;
    private final TriageDecider decider;
    private final DefectRepository defects;
    private final AiSettingsService settings;
    private final ApplicationEventPublisher events;
    private final double threshold;
    private final int duplicateLimit;
    private final int neighbours;
    private final int minText;

    public DefectSuggestionService(DefectMatcher matcher, TriageDecider decider, DefectRepository defects,
                                   AiSettingsService settings, ApplicationEventPublisher events,
                                   @Value("${qalens.duplicates.min-similarity:0.78}") double threshold,
                                   @Value("${qalens.duplicates.limit:5}") int duplicateLimit,
                                   @Value("${qalens.triage.neighbours:10}") int neighbours,
                                   @Value("${qalens.duplicates.min-text:12}") int minText) {
        this.matcher = matcher;
        this.decider = decider;
        this.defects = defects;
        this.settings = settings;
        this.events = events;
        this.threshold = threshold;
        this.duplicateLimit = duplicateLimit;
        this.neighbours = neighbours;
        this.minText = minText;
    }

    /** For the new-defect form while it is typed. Not transactional: the model call must not hold a connection. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    public DefectSuggestions forDraft(Long projectId, String title, String description) {
        return suggest(projectId, null, title, description, null);
    }

    /** For a filed defect: similar defects (never itself) and triage suggestions compared with its current values. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    public DefectSuggestions forDefect(Long projectId, Long defectId) {
        Defect d = defects.findByIdAndProjectId(defectId, projectId).orElseThrow(ResourceNotFoundException::new);
        return suggest(projectId, d.getId(), d.getTitle(), d.getDescription(), d);
    }

    /** Applies the accepted suggestions; other fields keep their values. */
    @PreAuthorize("@projectAccess.hasRole(#projectId, 'ADMIN', 'QA_LEAD', 'TESTER', 'DEVELOPER')")
    @Transactional
    public void apply(Long projectId, Long defectId, TriageApplyForm form) {
        Defect d = defects.findByIdAndProjectId(defectId, projectId).orElseThrow(ResourceNotFoundException::new);
        d.edit(d.getTitle(), d.getDescription(),
                form.severity() == null ? d.getSeverity() : form.severity(),
                form.priority() == null ? d.getPriority() : form.priority(),
                form.component() == null ? d.getComponent() : form.component(),
                d.getAssigneeId(), d.getExternalRef());
        events.publishEvent(new DefectTextChanged(projectId, d.getId(), d.getTitle(), d.getDescription()));
    }

    private DefectSuggestions suggest(Long projectId, Long excludeId, String title, String description,
                                      Defect current) {
        boolean ai = settings.triageAiEnabled();
        String text = ((title == null ? "" : title) + " " + (description == null ? "" : description)).strip();
        if (text.length() < minText) {
            return DefectSuggestions.none(true, null, ai);
        }
        DefectSearch found = matcher.search(projectId, excludeId, title == null ? "" : title.strip(), description,
                Math.max(neighbours, duplicateLimit));
        if (!found.ok()) {
            return DefectSuggestions.none(false, found.message(), ai);
        }
        List<SimilarDefect> near = found.rows().stream().map(DefectSuggestionService::view).toList();
        List<SimilarDefect> duplicates = near.stream().filter(s -> s.similarity() >= Math.round(threshold * 100))
                .limit(duplicateLimit).toList();
        List<SimilarDefectRow> voters = found.rows().stream().limit(neighbours).toList();
        List<FieldSuggestion> triage = new ArrayList<>();
        enumField(projectId, "severity", "Severity", SEVERITY_MEANING, DefectSeverity.values(), voters,
                SimilarDefectRow::severity, current == null ? null : current.getSeverity(), ai, title, description)
                .ifPresent(triage::add);
        enumField(projectId, "priority", "Priority", PRIORITY_MEANING, DefectPriority.values(), voters,
                SimilarDefectRow::priority, current == null ? null : current.getPriority(), ai, title, description)
                .ifPresent(triage::add);
        TriageVote.count(ballots(voters, SimilarDefectRow::component)).ifPresent(t -> triage.add(new FieldSuggestion(
                "component", "Component", t.winner(), t.winner(), FieldSuggestion.Source.VOTE, votes(t.counts(),
                Function.identity()), t.agreeing(), t.voters(), voteNote(t),
                current != null && t.winner().equals(current.getComponent()))));
        return new DefectSuggestions(true, false, null, duplicates, triage, near.stream().limit(neighbours).toList(),
                ai, found.latencyMs());
    }

    private <E extends Enum<E>> Optional<FieldSuggestion> enumField(
            Long projectId, String field, String label, String meaning, E[] values, List<SimilarDefectRow> voters,
            Function<SimilarDefectRow, E> of, E current, boolean ai, String title, String description) {
        var tally = TriageVote.count(ballots(voters, r -> of.apply(r) == null ? null : of.apply(r).name()));
        if (tally.isEmpty()) {
            return Optional.empty();
        }
        var t = tally.get();
        String votes = votes(t.counts(), DefectSuggestionService::label);
        String value = t.winner();
        FieldSuggestion.Source source = FieldSuggestion.Source.VOTE;
        String note = voteNote(t);
        if (ai) {
            List<String> options = Arrays.stream(values).map(v -> label(v.name())).toList();
            Map<String, Integer> labelled = t.counts().entrySet().stream().collect(Collectors.toMap(
                    e -> label(e.getKey()), Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new));
            TriageDecision d = decider.decide(projectId, field, meaning, options, title, description, labelled);
            if (d.ok()) {
                value = values[d.choice()].name();
                source = FieldSuggestion.Source.AI;
                note = "Chosen by " + d.model() + " in " + d.latencyMs() + " ms; similar defects voted "
                        + label(t.winner()) + ".";
            } else {
                source = FieldSuggestion.Source.AI_FALLBACK;
                note = "The AI model could not decide (" + d.error() + "), so this is the neighbour vote.";
            }
        }
        return Optional.of(new FieldSuggestion(field, label, value, label(value), source, votes,
                t.counts().getOrDefault(value, 0), t.voters(), note, current != null && current.name().equals(value)));
    }

    private static List<TriageVote.Ballot> ballots(List<SimilarDefectRow> rows, Function<SimilarDefectRow, String> of) {
        return rows.stream().map(r -> new TriageVote.Ballot(of.apply(r), r.similarity())).toList();
    }

    private static String votes(Map<String, Integer> counts, Function<String, String> label) {
        return counts.entrySet().stream().map(e -> label.apply(e.getKey()) + " " + e.getValue())
                .collect(Collectors.joining(" · "));
    }

    private static String voteNote(TriageVote.Tally t) {
        return t.agreeing() + " of the " + t.voters() + " most similar defects.";
    }

    private static SimilarDefect view(SimilarDefectRow r) {
        return new SimilarDefect(r.id(), r.title(), r.status(), (int) Math.round(r.similarity() * 100), r.severity(),
                r.priority(), r.component(), r.duplicateOfId());
    }

    static String label(String enumName) {
        String lower = enumName.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
