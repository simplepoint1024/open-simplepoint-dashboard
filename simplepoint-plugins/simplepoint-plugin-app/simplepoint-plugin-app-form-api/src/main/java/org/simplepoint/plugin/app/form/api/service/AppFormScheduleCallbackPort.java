package org.simplepoint.plugin.app.form.api.service;

import org.simplepoint.plugin.app.form.api.model.FormScheduleCallbackCommand;
import org.simplepoint.plugin.app.form.api.model.FormScheduleCallbackResult;
import org.simplepoint.remoting.RemoteContract;

/** Trusted callback contract invoked by the unified scheduler when a form job fires. */
@RemoteContract(name = "app.form-schedule-callback", version = "1")
public interface AppFormScheduleCallbackPort {

  /** Executes a scheduled record-level or periodic form rule callback idempotently. */
  FormScheduleCallbackResult onScheduleTriggered(FormScheduleCallbackCommand command);
}
