package com.qalens.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.qalens.domain.DefectPriority;
import com.qalens.domain.DefectSeverity;
import com.qalens.domain.DefectStatus;
import com.qalens.ingest.Dataset;
import com.qalens.ingest.DatasetProject;
import com.qalens.ingest.DefectRecord;
import com.qalens.ingest.DuplicatePair;
import com.qalens.ingest.IngestException;
import com.qalens.ingest.ReadOptions;
import com.qalens.ingest.RequirementRecord;
import com.qalens.ingest.source.BugzillaHistoryReader;
import com.qalens.ingest.source.BugzillaLabels;
import com.qalens.ingest.source.GitBugsReader;
import com.qalens.ingest.source.JiraLabels;
import com.qalens.ingest.source.PureReader;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** M10 readers against small hand-made fixtures in src/test/resources/ingest. */
class DatasetReaderTest {

    private static final Path FIXTURES = Path.of("src/test/resources/ingest");

    private static Map<String, DefectRecord> byRef(DatasetProject p) {
        return p.defects().stream().collect(Collectors.toMap(DefectRecord::sourceRef, Function.identity()));
    }

    // --- label mappings ---

    @Test
    void jiraResolutionDecidesBeforeWorkflowStatus() {
        assertThat(JiraLabels.status("Resolved", "Fixed").status()).isEqualTo(DefectStatus.RESOLVED);
        assertThat(JiraLabels.status("Closed", "Fixed").status()).isEqualTo(DefectStatus.CLOSED);
        assertThat(JiraLabels.status("Resolved", "Won't Fix").status()).isEqualTo(DefectStatus.REJECTED);
        assertThat(JiraLabels.status("Resolved", "Duplicate").duplicate()).isTrue();
        assertThat(JiraLabels.status("Patch Available", "").status()).isEqualTo(DefectStatus.IN_PROGRESS);
        assertThat(JiraLabels.status("Triage Needed", null).status()).isEqualTo(DefectStatus.NEW);
        assertThat(JiraLabels.status("Something new", null).status()).isEqualTo(DefectStatus.NEW);
        assertThat(JiraLabels.priority("Blocker")).isEqualTo(DefectPriority.URGENT);
        assertThat(JiraLabels.priority("Major")).isEqualTo(DefectPriority.MEDIUM);
        assertThat(JiraLabels.priority("Trivial")).isEqualTo(DefectPriority.LOW);
    }

    @Test
    void bugzillaKeepsTheFixedLifecycleAndRejectsEveryOtherResolution() {
        assertThat(BugzillaLabels.status("VERIFIED", "FIXED").status()).isEqualTo(DefectStatus.VERIFIED);
        assertThat(BugzillaLabels.status("CLOSED", "FIXED").status()).isEqualTo(DefectStatus.CLOSED);
        assertThat(BugzillaLabels.status("RESOLVED", "WORKSFORME").status()).isEqualTo(DefectStatus.REJECTED);
        assertThat(BugzillaLabels.status("ASSIGNED", "").status()).isEqualTo(DefectStatus.TRIAGED);
        assertThat(BugzillaLabels.status("REOPENED", "").status()).isEqualTo(DefectStatus.IN_PROGRESS);
        assertThat(BugzillaLabels.status("UNCONFIRMED", "").status()).isEqualTo(DefectStatus.NEW);
        assertThat(BugzillaLabels.severity("blocker")).isEqualTo(DefectSeverity.CRITICAL);
        assertThat(BugzillaLabels.severity("enhancement")).isEqualTo(DefectSeverity.LOW);
        assertThat(BugzillaLabels.priority("P1")).isEqualTo(DefectPriority.URGENT);
        assertThat(BugzillaLabels.priority("--")).isEqualTo(DefectPriority.MEDIUM);
    }

    // --- GitBugs ---

    @Test
    void gitBugsReadsRowsAndRejectsTheOnesWithoutASummary() {
        Dataset d = new GitBugsReader().read(FIXTURES.resolve("gitbugs"), ReadOptions.all());
        DatasetProject p = d.projects().get(0);
        assertThat(p.sourceRef()).isEqualTo("gitbugs:alpha");
        assertThat(p.name()).isEqualTo("Alpha (GitBugs)");
        assertThat(p.defects()).hasSize(8);
        assertThat(d.stats().rowsRead()).isEqualTo(9);
        assertThat(d.stats().rejected()).containsEntry("row without a Summary", 1);
        Map<String, DefectRecord> defects = byRef(p);
        DefectRecord first = defects.get("gitbugs:alpha:101");
        assertThat(first.description()).contains("2. \"click\" login").contains("\n");
        assertThat(first.createdAt()).isNotNull();
        assertThat(first.severity()).isEqualTo(DefectSeverity.MEDIUM);
        assertThat(defects.get("gitbugs:alpha:103").description()).isEqualTo("boom");
        assertThat(defects.get("gitbugs:alpha:108").createdAt()).isNull();
        assertThat(d.stats().warnings()).containsKey("unreadable Created date (imported with today's date)");
    }

    @Test
    void gitBugsOrientsPairsByResolutionThenByAge() {
        DatasetProject p = new GitBugsReader().read(FIXTURES.resolve("gitbugs"), ReadOptions.all()).projects().get(0);
        // listed as "101,102" but 102 is the one closed as Duplicate
        assertThat(p.pairs()).contains(
                new DuplicatePair("gitbugs:alpha:102", "gitbugs:alpha:101", DuplicatePair.Split.TRAIN),
                new DuplicatePair("gitbugs:alpha:106", "gitbugs:alpha:105", DuplicatePair.Split.TEST));
        assertThat(p.pairs()).hasSize(2); // the pair naming 999 is dropped
        Map<String, DefectRecord> defects = byRef(p);
        assertThat(defects.get("gitbugs:alpha:102").status()).isEqualTo(DefectStatus.DUPLICATE);
        assertThat(defects.get("gitbugs:alpha:102").duplicateOfRef()).isEqualTo("gitbugs:alpha:101");
        // 106 is a known duplicate for evaluation, but its tracker resolved it as Fixed: the status says so
        assertThat(defects.get("gitbugs:alpha:106").status()).isEqualTo(DefectStatus.RESOLVED);
        // closed as Duplicate, original unknown
        assertThat(defects.get("gitbugs:alpha:104").status()).isEqualTo(DefectStatus.REJECTED);
    }

    @Test
    void gitBugsLimitAndOnlyNarrowTheRead() {
        Dataset d = new GitBugsReader().read(FIXTURES.resolve("gitbugs"), new ReadOptions(Set.of("ALPHA"), 3));
        assertThat(d.projects().get(0).defects()).hasSize(3);
        assertThatThrownBy(() -> new GitBugsReader().read(FIXTURES.resolve("gitbugs"),
                new ReadOptions(Set.of("beta"), 0))).isInstanceOf(IngestException.class);
        assertThatThrownBy(() -> new GitBugsReader().read(FIXTURES.resolve("missing"), ReadOptions.all()))
                .isInstanceOf(IngestException.class);
    }

    @Test
    void gitBugsKeepsEachPairOnceAndNeverInBothSplits(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        java.nio.file.Files.copy(FIXTURES.resolve("gitbugs/alpha_bugs.csv"), dir.resolve("alpha_bugs.csv"));
        // 101/102 in both files and reversed; 105/106 twice in train
        java.nio.file.Files.writeString(dir.resolve("alpha_bugs-train.csv"),
                "Issue id,Duplicate id\n101,102\n105,106\n106,105\n");
        java.nio.file.Files.writeString(dir.resolve("alpha_bugs-test.csv"), "Issue id,Duplicate id\n102,101\n");
        Dataset d = new GitBugsReader().read(dir, ReadOptions.all());
        assertThat(d.projects().get(0).pairs()).containsExactly(
                new DuplicatePair("gitbugs:alpha:102", "gitbugs:alpha:101", DuplicatePair.Split.TEST),
                new DuplicatePair("gitbugs:alpha:106", "gitbugs:alpha:105", DuplicatePair.Split.TRAIN));
        assertThat(d.stats().warnings())
                .containsEntry("pair in both the train and the test file (kept as TEST only)", 1)
                .containsEntry("pair listed more than once in the same file (kept once)", 1);
    }

    // --- Eclipse / Mozilla (MSR 2013) ---

    @Test
    void msr2013TakesEachAttributesFinalValueAndGroupsByProduct() {
        Dataset d = new BugzillaHistoryReader().read(FIXTURES.resolve("msr2013/eclipse"), ReadOptions.all());
        assertThat(d.projects()).extracting(DatasetProject::name).containsExactly("Eclipse JDT", "Eclipse Platform");
        DatasetProject platform = d.projects().get(1);
        assertThat(platform.sourceRef()).isEqualTo("msr2013:eclipse:platform");
        Map<String, DefectRecord> defects = byRef(platform);
        DefectRecord one = defects.get("eclipse:1");
        assertThat(one.title()).isEqualTo("Can't compare from outliner");
        assertThat(one.severity()).isEqualTo(DefectSeverity.HIGH);
        assertThat(one.priority()).isEqualTo(DefectPriority.URGENT);
        assertThat(one.component()).isEqualTo("Compare");
        assertThat(one.status()).isEqualTo(DefectStatus.RESOLVED);
        assertThat(one.createdAt().toEpochSecond()).isEqualTo(1002747507L);
        assertThat(defects.get("eclipse:2").status()).isEqualTo(DefectStatus.REJECTED);
        assertThat(d.stats().rejected()).containsEntry("bug without a summary", 1)
                .containsEntry("bug without a product", 1);
        assertThat(d.stats().mappings()).containsEntry("status CLOSED / DUPLICATE → REJECTED", 1);
    }

    // --- PURE ---

    @Test
    void pureReadsReqElementsAndSkipsDocumentsWithoutThem() {
        Dataset d = new PureReader().read(FIXTURES.resolve("pure"), ReadOptions.all());
        assertThat(d.projects()).hasSize(1);
        DatasetProject tiny = d.projects().get(0);
        assertThat(tiny.name()).isEqualTo("PURE tiny");
        assertThat(tiny.description()).contains("Tiny Password Manager SRS");
        assertThat(tiny.requirements()).extracting(RequirementRecord::sourceRef)
                .containsExactly("pure:tiny:1", "pure:tiny:2", "pure:tiny:2#2");
        RequirementRecord first = tiny.requirements().get(0);
        assertThat(first.extKey()).isEqualTo("REQ-1");
        assertThat(first.title()).isEqualTo("The vault must be encrypted with AES-256.");
        assertThat(tiny.requirements().get(1).body()).contains("as CSV").contains("as XML");
        // one blank <req> in tiny.xml, one in evil.xml whose only content is the unresolved &xxe; reference
        assertThat(d.stats().rejected()).containsEntry("<req> without text", 2);
        assertThat(d.stats().notes()).anyMatch(n -> n.contains("noreqs.xml"));
    }

    @Test
    void pureRefusesExternalEntities() {
        Dataset d = new PureReader().read(FIXTURES.resolve("pure"), ReadOptions.all());
        assertThat(d.projects()).noneMatch(p -> p.name().contains("evil"));
        assertThat(d.projects()).flatMap(DatasetProject::requirements)
                .noneMatch(r -> r.body().contains("root:"));
        assertThat(d.stats().notes()).anyMatch(n -> n.contains("evil.xml"));
    }
}
