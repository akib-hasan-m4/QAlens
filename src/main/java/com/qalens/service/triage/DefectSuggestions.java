package com.qalens.service.triage;

import java.util.List;

/**
 * What the suggestion panels show. {@code ok} is false when the embedding model could not be reached;
 * {@code tooShort} when there is not yet enough text to search with. {@code neighbours} are the defects the triage
 * vote was taken over.
 */
public record DefectSuggestions(boolean ok, boolean tooShort, String message, List<SimilarDefect> duplicates,
                                List<FieldSuggestion> triage, List<SimilarDefect> neighbours, boolean aiMode,
                                long searchMs) {

    public DefectSuggestions {
        duplicates = List.copyOf(duplicates);
        triage = List.copyOf(triage);
        neighbours = List.copyOf(neighbours);
    }

    static DefectSuggestions none(boolean tooShort, String message, boolean aiMode) {
        return new DefectSuggestions(!tooShort && message == null, tooShort, message, List.of(), List.of(), List.of(),
                aiMode, 0);
    }
}
