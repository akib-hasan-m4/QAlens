package com.qalens.ingest;

/** An import that cannot start or cannot finish: bad arguments, a missing file, unreadable data. */
public class IngestException extends RuntimeException {

    public IngestException(String message) {
        super(message);
    }

    public IngestException(String message, Throwable cause) {
        super(message, cause);
    }
}
