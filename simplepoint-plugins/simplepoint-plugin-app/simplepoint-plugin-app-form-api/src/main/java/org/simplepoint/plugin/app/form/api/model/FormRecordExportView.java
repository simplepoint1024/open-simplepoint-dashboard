package org.simplepoint.plugin.app.form.api.model;

/** Encoded spreadsheet export payload returned through the authenticated record transport. */
public record FormRecordExportView(
    String filename,
    String contentType,
    String contentBase64,
    long rowCount,
    boolean truncated) {}
