package com.sobolarent.files.application;

/** Bytes ready to send, with how to send them. */
public record FileContent(byte[] bytes, String contentType, String fileName, boolean publicFile) {}
