package com.qalens.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.qalens.common.ResourceNotFoundException;
import com.qalens.domain.ResultOutcome;
import com.qalens.service.run.AttachmentView;
import com.qalens.service.run.EvidenceStore;
import com.qalens.service.run.EvidenceTypes;
import com.qalens.service.run.ResultService;
import com.qalens.service.run.ResultView;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

/** Evidence type detection, the content-addressed store, file name cleaning and display formatting. */
class EvidenceTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

    @TempDir
    Path dir;

    private Optional<String> detect(byte[] bytes) throws IOException {
        Path file = Files.write(dir.resolve("f" + System.nanoTime()), bytes);
        return EvidenceTypes.detect(file);
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    @Test
    void binaryFormatsAreRecognisedBySignature() throws IOException {
        assertThat(detect(PNG)).contains("image/png");
        assertThat(detect(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0})).contains("image/jpeg");
        assertThat(detect(ascii("GIF89a\u0001\u0000"))).contains("image/gif");
        assertThat(detect(ascii("RIFF\u0000\u0000\u0000\u0000WEBPVP8 "))).contains("image/webp");
        assertThat(detect(ascii("%PDF-1.7\n%\u00e2\u00e3"))).contains("application/pdf");
        assertThat(detect(ascii("PK\u0003\u0004\u0014\u0000"))).contains("application/zip");
        assertThat(detect(ascii("\u0000\u0000\u0000\u0018ftypmp42"))).contains("video/mp4");
    }

    @Test
    void utf8TextIsPlainTextWhateverItContains() throws IOException {
        assertThat(detect("2026-12-06 ERROR checkout failed\r\n\tat Pay.java:12\n".getBytes(StandardCharsets.UTF_8)))
                .contains("text/plain");
        assertThat(detect("Zahlung fehlgeschlagen — ✓ 日本".getBytes(StandardCharsets.UTF_8))).contains("text/plain");
        // Markup is still only text: it is stored and served as text/plain, never as HTML.
        assertThat(detect("<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8)))
                .contains("text/plain");
    }

    @Test
    void anythingElseIsRejected() throws IOException {
        assertThat(detect(ascii("MZ\u0090\u0000\u0003\u0000\u0000\u0000"))).isEmpty();     // Windows executable
        assertThat(detect(new byte[] {'a', 'b', 0, 'c'})).isEmpty();                        // NUL byte
        assertThat(detect(new byte[] {'a', (byte) 0xC3, '(', 'b'})).isEmpty();              // malformed UTF-8
        assertThat(detect(new byte[] {'a', 0x1B, '[', '3', '1', 'm'})).isEmpty();          // terminal escape
        assertThat(detect(new byte[0])).isEmpty();
    }

    @Test
    void theStoreKeepsOneCopyPerContentAndNeverServesOutsideItself() throws IOException {
        EvidenceStore store = new EvidenceStore(dir.toString(), DataSize.ofBytes(1024));
        EvidenceStore.Staged first = store.stage(new ByteArrayInputStream(PNG));
        EvidenceStore.Staged second = store.stage(new ByteArrayInputStream(PNG));
        assertThat(first.sha256()).hasSize(64).isEqualTo(second.sha256());
        assertThat(first.size()).isEqualTo(PNG.length);
        assertThat(first.tooLarge()).isFalse();

        String path = store.commit(first);
        assertThat(store.commit(second)).isEqualTo(path);
        assertThat(path).isEqualTo(first.sha256().substring(0, 2) + "/" + first.sha256().substring(2, 4) + "/"
                + first.sha256());
        assertThat(Files.readAllBytes(store.open(path).getFile().toPath())).isEqualTo(PNG);
        try (var tmp = Files.list(dir.resolve("tmp"))) {
            assertThat(tmp).isEmpty();
        }

        assertThatThrownBy(() -> store.open("../outside")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> store.open("ab/cd/missing")).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void stagingStopsJustPastTheLimit() throws IOException {
        EvidenceStore store = new EvidenceStore(dir.toString(), DataSize.ofBytes(10));
        EvidenceStore.Staged exact = store.stage(new ByteArrayInputStream(new byte[10]));
        assertThat(exact.tooLarge()).isFalse();
        EvidenceStore.Staged over = store.stage(new ByteArrayInputStream(new byte[5000]));
        assertThat(over.tooLarge()).isTrue();
        assertThat(over.size()).isEqualTo(11);
        store.discard(over);
        assertThat(over.path()).doesNotExist();
    }

    @Test
    void clientFileNamesAreReducedToADisplayName() {
        assertThat(ResultService.cleanFilename("C:\\Users\\me\\shot.png")).isEqualTo("shot.png");
        assertThat(ResultService.cleanFilename("../../etc/passwd")).isEqualTo("passwd");
        assertThat(ResultService.cleanFilename("bad\r\nname\".log")).isEqualTo("badname.log");
        assertThat(ResultService.cleanFilename("  ")).isEqualTo("evidence");
        assertThat(ResultService.cleanFilename("..")).isEqualTo("evidence");
        assertThat(ResultService.cleanFilename(null)).isEqualTo("evidence");
        assertThat(ResultService.cleanFilename("x".repeat(300))).hasSize(255);
    }

    @Test
    void sizesAndDurationsReadNaturally() {
        assertThat(new AttachmentView(1L, "a", "text/plain", 512).size()).isEqualTo("512 B");
        assertThat(new AttachmentView(1L, "a", "text/plain", 1536).size()).isEqualTo("1.5 KB");
        assertThat(new AttachmentView(1L, "a", "text/plain", 3 * 1024 * 1024).size()).isEqualTo("3.0 MB");
        assertThat(result(null).elapsed()).isNull();
        assertThat(result(30_000L).elapsed()).isEqualTo("<1 min");
        assertThat(result(5 * 60_000L).elapsed()).isEqualTo("5 min");
        assertThat(result(60 * 60_000L).elapsed()).isEqualTo("1 h");
        assertThat(result(95 * 60_000L).elapsed()).isEqualTo("1 h 35 min");
    }

    private static ResultView result(Long elapsedMs) {
        return new ResultView(1L, ResultOutcome.PASS, null, elapsedMs, "Sara", null, List.of());
    }

    @Test
    void eachOutcomeSetsTheMatchingExecutionStatus() {
        for (ResultOutcome o : ResultOutcome.values()) {
            assertThat(o.toStatus().name()).isEqualTo(o.name());
        }
    }
}
