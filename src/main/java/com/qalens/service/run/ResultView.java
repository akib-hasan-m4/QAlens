package com.qalens.service.run;

import com.qalens.domain.ResultOutcome;
import java.time.OffsetDateTime;
import java.util.List;

/** One recorded attempt at an execution, with its evidence. */
public record ResultView(Long id, ResultOutcome outcome, String comment, Long elapsedMs, String executedByName,
                         OffsetDateTime executedAt, List<AttachmentView> attachments) {

    public ResultView {
        attachments = List.copyOf(attachments);
    }

    public String elapsed() {
        return Sizes.duration(elapsedMs);
    }
}
