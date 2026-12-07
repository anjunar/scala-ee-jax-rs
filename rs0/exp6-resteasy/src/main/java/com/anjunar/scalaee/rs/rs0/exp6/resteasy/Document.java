package com.anjunar.scalaee.rs.rs0.exp6.resteasy;

import java.nio.charset.StandardCharsets;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The sample as Jackson writes it with the defaults RESTEasy's provider uses: what the bare servlet writes. */
public final class Document {
    private Document() {}

    public static final String TEXT;
    public static final byte[] BYTES;

    static {
        try {
            TEXT = new ObjectMapper().writeValueAsString(Post.SAMPLE);
        } catch (JsonProcessingException e) {
            throw new ExceptionInInitializerError(e);
        }
        BYTES = TEXT.getBytes(StandardCharsets.UTF_8);
    }
}
