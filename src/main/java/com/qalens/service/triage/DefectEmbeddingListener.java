package com.qalens.service.triage;

import com.qalens.ai.DefectMatcher;
import com.qalens.service.defect.DefectTextChanged;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Embeds a defect after its transaction commits, on a virtual thread, so filing or saving never waits for the model
 * and a rolled-back save embeds nothing. A failure only means the defect is not found as a neighbour until the
 * next save or the bulk job.
 */
@Component
class DefectEmbeddingListener {

    private final DefectMatcher matcher;
    private final boolean enabled;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    DefectEmbeddingListener(DefectMatcher matcher, @Value("${qalens.duplicates.embed-on-save:true}") boolean enabled) {
        this.matcher = matcher;
        this.enabled = enabled;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onChange(DefectTextChanged e) {
        if (enabled) {
            executor.submit(() -> matcher.embed(e.projectId(), e.defectId(), e.title(), e.description()));
        }
    }
}
