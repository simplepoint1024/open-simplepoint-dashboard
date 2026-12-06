package org.simplepoint.plugin.app.form.api.model;

/** Minimal immutable identity returned when recovering a committed draft freeze. */
public record FrozenFormRevision(String formId, int version, String checksum) {}
