package org.simplepoint.plugin.app.form.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageQuery;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.relation.FormCollectionOperation;
import org.simplepoint.plugin.app.form.api.model.relation.FormCollectionView;

/** Service for inspecting, paging, observing, and mutating form collection relations. */
public interface ApplicationFormCollectionService {
  /** Lists authorized collection views available for the specified record. */
  List<FormCollectionView> views(
      String applicationId, String pageId, ApplicationFormRuntimeIdentity runtime, String recordId);

  /** Builds the table schema for linked members or candidate records in a collection view. */
  Map<String, Object> schema(String applicationId, String pageId, Scope scope, boolean candidates);

  /** Queries a page of linked members or candidate records in a collection view. */
  ApplicationFormRecordPageView page(
      String applicationId,
      String pageId,
      Scope scope,
      boolean candidates,
      ApplicationFormRecordPageQuery query);

  /** Observes current anchor and edge versions for a proposed link or unlink selection. */
  FormCollectionOperation.Observation observe(
      String applicationId,
      String pageId,
      Scope scope,
      FormCollectionOperation.Selection selection);

  /** Executes an idempotent link or unlink command against observed collection versions. */
  void execute(
      String applicationId, String pageId, Scope scope, FormCollectionOperation.Command command);

  /** Scope identifying the anchor record, collection view, and relation direction. */
  record Scope(
      ApplicationFormRuntimeIdentity runtime, String recordId, String viewId, boolean inverse) {}
}
