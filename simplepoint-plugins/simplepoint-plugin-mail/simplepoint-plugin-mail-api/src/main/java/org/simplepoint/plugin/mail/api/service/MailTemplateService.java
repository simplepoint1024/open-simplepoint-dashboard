package org.simplepoint.plugin.mail.api.service;

import java.util.List;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewResponse;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplatePreviewRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateUpsertRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailTemplateView;

/** Scope-aware domain service for authoring, managing, and previewing reusable mail templates. */
public interface MailTemplateService {

  /** Lists templates visible in the active authorization scope with optional filters. */
  List<MailTemplateView> listTemplates(String category, String keyword);

  /** Lists enabled templates selectable in the active authorization scope. */
  List<MailTemplateView> listTemplateOptions();

  /** Retrieves one template visible to the active authorization scope. */
  MailTemplateView getTemplate(String id);

  /** Creates a template owned by the active authorization scope. */
  MailTemplateView createTemplate(MailTemplateUpsertRequest request);

  /** Updates a template owned by the active authorization scope. */
  MailTemplateView updateTemplate(String id, MailTemplateUpsertRequest request);

  /** Soft-deletes a non-built-in template owned by the active authorization scope. */
  void deleteTemplate(String id);

  /** Renders a live sanitized preview for an existing or unsaved template payload. */
  MailPreviewResponse previewTemplate(MailTemplatePreviewRequest request);
}
