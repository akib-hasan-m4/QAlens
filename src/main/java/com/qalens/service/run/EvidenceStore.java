package com.qalens.service.run;

import com.qalens.common.ResourceNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

/**
 * Evidence bytes on disk, named by their SHA-256 ({@code ab/cd/abcd…}), so a file attached many times is stored
 * once. Uploads are first written to {@code tmp/} while being hashed and measured, and only moved into place once
 * accepted. Client file names never reach the file system. A blob written for a transaction that later rolls back
 * stays on disk; being content-addressed, it is reused by the next identical upload and is otherwise harmless.
 */
@Component
public class EvidenceStore {

    private static final Logger log = LoggerFactory.getLogger(EvidenceStore.class);

    private final Path root;
    private final long maxBytes;

    public EvidenceStore(@Value("${qalens.evidence.dir:./data/evidence}") String dir,
                         @Value("${qalens.evidence.max-file-size:10MB}") DataSize maxFileSize) {
        this.root = Path.of(dir).toAbsolutePath().normalize();
        this.maxBytes = maxFileSize.toBytes();
    }

    public long maxBytes() {
        return maxBytes;
    }

    /** An upload written to a temporary file; {@code tooLarge} means reading stopped past the size limit. */
    public record Staged(Path path, String sha256, long size, boolean tooLarge) {
    }

    /** Copies the stream to a temporary file, hashing it on the way; reads at most one byte past the limit. */
    public Staged stage(InputStream in) throws IOException {
        Path tmpDir = Files.createDirectories(root.resolve("tmp"));
        Path temp = tmpDir.resolve(UUID.randomUUID() + ".part");
        MessageDigest digest = sha256();
        long size = 0;
        try (OutputStream out = new DigestOutputStream(Files.newOutputStream(temp), digest)) {
            byte[] buffer = new byte[16384];
            int read;
            while (size <= maxBytes && (read = in.read(buffer, 0, (int) Math.min(buffer.length, maxBytes + 1 - size))) != -1) {
                out.write(buffer, 0, read);
                size += read;
            }
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(temp);
            throw e;
        }
        return new Staged(temp, HexFormat.of().formatHex(digest.digest()), size, size > maxBytes);
    }

    /** Moves an accepted upload into place, or drops it if identical bytes are already stored. */
    public String commit(Staged staged) {
        String relative = staged.sha256().substring(0, 2) + "/" + staged.sha256().substring(2, 4) + "/"
                + staged.sha256();
        Path target = root.resolve(relative);
        try {
            if (Files.exists(target)) {
                Files.deleteIfExists(staged.path());
            } else {
                Files.createDirectories(target.getParent());
                try {
                    Files.move(staged.path(), target, StandardCopyOption.ATOMIC_MOVE);
                } catch (FileAlreadyExistsException raced) {
                    Files.deleteIfExists(staged.path());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return relative;
    }

    /** Deletes a staged upload that was not accepted; a no-op once it has been committed. */
    public void discard(Staged staged) {
        try {
            Files.deleteIfExists(staged.path());
        } catch (IOException e) {
            log.warn("Could not delete staged upload {}", staged.path(), e);
        }
    }

    /** The stored file for a path read from the database; a path outside the store or a missing file is a 404. */
    public Resource open(String storagePath) {
        Path file = root.resolve(storagePath).normalize();
        if (!file.startsWith(root) || file.startsWith(root.resolve("tmp")) || !Files.isRegularFile(file)) {
            log.warn("Evidence file missing or outside the store: {}", storagePath);
            throw new ResourceNotFoundException();
        }
        return new FileSystemResource(file);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
