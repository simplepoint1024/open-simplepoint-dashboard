package org.simplepoint.plugin.app.form.api.model;

/** Result returned by APP form domain after executing a scheduled callback. */
public record FormScheduleCallbackResult(
    boolean succeeded, String summary, String resultRecordId) {}
