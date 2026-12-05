package com.qalens.service.run;

import org.springframework.core.io.InputStreamSource;

/** One uploaded evidence file as the web layer hands it over: the client's name and a way to read the bytes. */
public record UploadedFile(String filename, InputStreamSource content) {
}
