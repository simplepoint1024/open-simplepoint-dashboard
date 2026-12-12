package org.simplepoint.plugin.rbac.tenant.rest.controller;

import java.util.Map;
import org.simplepoint.plugin.rbac.tenant.api.error.WorkCalendarException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps work-calendar domain errors to structured HTTP envelopes with stable translation keys. */
@RestControllerAdvice(
    assignableTypes = {WorkCalendarController.class, WorkCalendarDayController.class})
public class WorkCalendarExceptionHandler {

  /** Returns stable diagnostic codes and translation keys without exposing submitted values. */
  @ExceptionHandler(WorkCalendarException.class)
  public ResponseEntity<Map<String, String>> workCalendarError(WorkCalendarException error) {
    return ResponseEntity.status(error.code().httpStatus())
        .body(
            Map.of(
                "code",
                "WORK_CALENDAR:" + error.code().name(),
                "messageKey",
                error.messageKey()));
  }
}
