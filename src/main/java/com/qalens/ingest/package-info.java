/**
 * Dataset import (M10). Readers in {@code source} turn one external format into {@link com.qalens.ingest.Dataset}
 * records; {@link com.qalens.ingest.ImportWriter} is the only code that writes them, so every source gets the same
 * idempotency and history rules. Started from the command line ({@code ingest} profile), never over HTTP.
 */
package com.qalens.ingest;
