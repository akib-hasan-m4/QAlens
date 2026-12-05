package com.qalens.service.run;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

/**
 * Decides an evidence file's content type from its bytes. The type the browser declares is never trusted: a file is
 * accepted only if it starts with the signature of an allowed binary format or is entirely UTF-8 text, and the type
 * found here is the one stored and served.
 */
public final class EvidenceTypes {

    public static final String ALLOWED_DESCRIPTION =
            "images (PNG, JPEG, GIF, WebP), PDF, ZIP, MP4 video or plain text such as logs";

    private static final int HEAD = 16;

    private EvidenceTypes() {
    }

    public static Optional<String> detect(Path file) throws IOException {
        byte[] head;
        try (InputStream in = Files.newInputStream(file)) {
            head = in.readNBytes(HEAD);
        }
        Optional<String> binary = binaryType(head);
        if (binary.isPresent()) {
            return binary;
        }
        return head.length > 0 && isPlainText(file) ? Optional.of("text/plain") : Optional.empty();
    }

    static Optional<String> binaryType(byte[] h) {
        if (startsWith(h, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return Optional.of("image/png");
        }
        if (startsWith(h, 0, 0xFF, 0xD8, 0xFF)) {
            return Optional.of("image/jpeg");
        }
        if (startsWith(h, 0, 'G', 'I', 'F', '8', '7', 'a') || startsWith(h, 0, 'G', 'I', 'F', '8', '9', 'a')) {
            return Optional.of("image/gif");
        }
        if (startsWith(h, 0, 'R', 'I', 'F', 'F') && startsWith(h, 8, 'W', 'E', 'B', 'P')) {
            return Optional.of("image/webp");
        }
        if (startsWith(h, 0, '%', 'P', 'D', 'F', '-')) {
            return Optional.of("application/pdf");
        }
        if (startsWith(h, 0, 'P', 'K', 3, 4) || startsWith(h, 0, 'P', 'K', 5, 6)) {
            return Optional.of("application/zip");
        }
        if (startsWith(h, 4, 'f', 't', 'y', 'p')) {
            return Optional.of("video/mp4");
        }
        return Optional.empty();
    }

    /** Valid UTF-8 throughout, with no control characters other than tab, line feed, form feed and carriage return. */
    static boolean isPlainText(Path file) throws IOException {
        var decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
        char[] buffer = new char[8192];
        try (Reader reader = new java.io.InputStreamReader(Files.newInputStream(file), decoder)) {
            int read;
            while ((read = reader.read(buffer)) != -1) {
                for (int i = 0; i < read; i++) {
                    char c = buffer[i];
                    if ((c < 0x20 && c != '\t' && c != '\n' && c != '\f' && c != '\r') || c == 0x7F) {
                        return false;
                    }
                }
            }
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    private static boolean startsWith(byte[] h, int offset, int... signature) {
        if (h.length < offset + signature.length) {
            return false;
        }
        int[] actual = new int[signature.length];
        for (int i = 0; i < signature.length; i++) {
            actual[i] = h[offset + i] & 0xFF;
        }
        return Arrays.equals(actual, signature);
    }
}
