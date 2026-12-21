package com.qalens.ingest.source;

import com.qalens.ingest.Dataset;
import com.qalens.ingest.ReadOptions;
import java.nio.file.Path;

/** Turns one external format into records; writes nothing. One implementation per format. */
public interface DatasetReader {

    /** The name used on the command line, e.g. {@code gitbugs}. */
    String source();

    Dataset read(Path location, ReadOptions options);
}
