package com.qalens.service.run;

/** One evidence file on a result. */
public record AttachmentView(Long id, String filename, String contentType, long sizeBytes) {

    public String size() {
        return Sizes.human(sizeBytes);
    }
}
