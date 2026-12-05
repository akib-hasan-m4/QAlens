package com.qalens.service.run;

/** What recording a result or adding evidence did, for the notice shown afterwards. */
public record RecordedResult(Long resultId, int attached, int duplicatesSkipped, Long nextUntestedId) {

    public String notice(String prefix) {
        StringBuilder text = new StringBuilder(prefix);
        if (attached > 0) {
            text.append(attached == 1 ? " 1 file attached." : " " + attached + " files attached.");
        }
        if (duplicatesSkipped > 0) {
            text.append(duplicatesSkipped == 1 ? " 1 file was already attached and was skipped."
                    : " " + duplicatesSkipped + " files were already attached and were skipped.");
        }
        return text.toString();
    }
}
