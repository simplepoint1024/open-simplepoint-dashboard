package org.simplepoint.plugin.app.form.service;

import static org.simplepoint.plugin.app.form.service.FormRecordProjection.filter;
import static org.simplepoint.plugin.app.form.service.FormRecordProjection.mapping;
import static org.simplepoint.plugin.app.form.service.FormRecordProjection.projection;
import static org.simplepoint.plugin.app.form.service.FormRecordProjection.schema;
import static org.simplepoint.plugin.app.form.service.FormRecordProjection.sorts;
import static org.simplepoint.plugin.app.form.service.FormRecordProjection.view;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.ResourceDataScope;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageQuery;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.service.FormRecordProjection.FieldMapping;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.record.RecordLookupQuery;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPageQuery;
import org.simplepoint.plugin.dna.runtime.api.record.RecordView;
import org.simplepoint.plugin.dna.runtime.api.service.DnaFormRuntimeService;
import org.springframework.stereotype.Service;

/** Executes published form reads and preserves the current policy of each relation entrance. */
@Service
class FormRecordQueries {
  private final PublishedApplicationFormResolver resolver;
  private final DnaFormRuntimeService dna;
  private final DnaInvocationContextFactory contexts;
  private final FormDetailRecordCoordinator details;
  private final FormRecordIdentityLabels identityLabels;
  private final FormRecordReadAuthority readAuthority;

  FormRecordQueries(
      PublishedApplicationFormResolver resolver,
      DnaFormRuntimeService dna,
      DnaInvocationContextFactory contexts,
      FormDetailRecordCoordinator details,
      FormRecordIdentityLabels identityLabels,
      FormRecordReadAuthority readAuthority) {
    this.resolver = resolver;
    this.dna = dna;
    this.contexts = contexts;
    this.details = details;
    this.identityLabels = identityLabels;
    this.readAuthority = readAuthority;
  }

  /** Internal view adapter retains the exact resolved form instead of resolving another version. */
  ApplicationFormRecordPageView page(
      final PublishedApplicationForm form, final ApplicationFormRecordPageQuery query) {
    return page(form, query, null, true);
  }

  /**
   * Executes a form record page query while strictly intersecting an optional additional row-level
   * {@link ResourceDataScope} (for example, an analytics dashboard's independent DataScope).
   */
  ApplicationFormRecordPageView page(
      final PublishedApplicationForm form,
      final ApplicationFormRecordPageQuery query,
      final @Nullable ResourceDataScope additionalDataScope) {
    return page(form, query, additionalDataScope, true);
  }

  /**
   * Executes a form record page query with optional identity-label decoration (analytics numeric
   * scans and summary aggregations can skip identity directory lookups when no identity fields are
   * projected).
   */
  ApplicationFormRecordPageView page(
      final PublishedApplicationForm form,
      final ApplicationFormRecordPageQuery query,
      final @Nullable ResourceDataScope additionalDataScope,
      final boolean includeIdentityLabels) {
    return pageRelated(form, query, null, null, null, additionalDataScope, includeIdentityLabels);
  }

  /** The installed relation predicate is applied in DNA, before count, ordering and pagination. */
  ApplicationFormRecordPageView pageRelated(
      final PublishedApplicationForm form,
      final ApplicationFormRecordPageQuery query,
      final String relationId,
      final String targetModelId,
      final String targetRecordId) {
    return pageRelated(form, query, relationId, targetModelId, targetRecordId, null, true);
  }

  private ApplicationFormRecordPageView pageRelated(
      final PublishedApplicationForm form,
      final ApplicationFormRecordPageQuery query,
      final String relationId,
      final String targetModelId,
      final String targetRecordId,
      final @Nullable ResourceDataScope additionalDataScope,
      final boolean includeIdentityLabels) {
    resolver.requireRead(form);
    if (query == null) {
      throw invalid("Record page query is required");
    }
    try {
      FieldMapping mapping = mapping(form);
      DnaInvocationContext baseContext =
          relationId == null ? contexts.forForm(form) : readAuthority.related(form, relationId);
      DnaInvocationContext context =
          additionalDataScope == null
              ? baseContext
              : contexts.intersectScope(baseContext, additionalDataScope);
      long deadline = FormRecordReadAuthority.deadline();
      List<String> fields = projection(query.fieldIds(), mapping, form, context);
      var where = filter(query.filter(), mapping);
      var order = sorts(query.sorts(), mapping);
      var page =
          FormRecordProjectionReads.page(
              fields,
              batch -> {
                var request =
                    new RecordPageQuery(
                        form.physicalModelId(),
                        schema(form),
                        query.page(),
                        query.size(),
                        batch,
                        where,
                        order);
                var related =
                    relationId == null
                        ? null
                        : new org.simplepoint.plugin.dna.runtime.api.record.RelatedRecordPageQuery(
                            request, relationId, targetModelId, targetRecordId);
                var resolvedAuthority =
                    readAuthority.current(
                        form,
                        context,
                        new org.simplepoint.plugin.dna.runtime.api.record.RecordCurrentTargetsQuery(
                            "1", null, related == null ? request : null, related, 30_000),
                        deadline);
                var authority =
                    additionalDataScope == null
                        ? resolvedAuthority
                        : contexts.intersectScope(resolvedAuthority, additionalDataScope);
                return related == null
                    ? dna.pageRecords(authority, request)
                    : details.pageRelated(authority, related);
              });
      List<ApplicationFormRecordView> views =
          page.records().stream().map(record -> view(record, mapping)).toList();
      return new ApplicationFormRecordPageView(
          page.page(),
          page.size(),
          page.total(),
          includeIdentityLabels
              ? identityLabels.decorate(form.tenantId(), form.document(), views)
              : views);
    } catch (DnaRuntimeException exception) {
      throw FormRecordFailures.fromDna(exception);
    } catch (IllegalArgumentException exception) {
      throw invalid("Record page query is invalid", exception);
    }
  }

  ApplicationFormRecordPageView pageCollection(
      PublishedApplicationForm form,
      ApplicationFormRecordPageQuery query,
      DnaInvocationContext context,
      org.simplepoint.plugin.dna.runtime.api.record.RecordValueCondition condition,
      java.util.function.Function<
              RecordPageQuery, org.simplepoint.plugin.dna.runtime.api.record.RecordPageView>
          select) {
    resolver.requireRead(form);
    try {
      var mapping = mapping(form);
      var fields = projection(query.fieldIds(), mapping, form, context);
      var where = filter(query.filter(), mapping);
      var order = sorts(query.sorts(), mapping);
      var page =
          FormRecordProjectionReads.page(
              fields,
              batch ->
                  select.apply(
                      new RecordPageQuery(
                          form.physicalModelId(),
                          schema(form),
                          query.page(),
                          query.size(),
                          batch,
                          where,
                          order,
                          condition)));
      return new ApplicationFormRecordPageView(
          page.page(),
          page.size(),
          page.total(),
          identityLabels.decorate(
              form.tenantId(),
              form.document(),
              page.records().stream().map(record -> view(record, mapping)).toList()));
    } catch (DnaRuntimeException failure) {
      throw FormRecordFailures.fromDna(failure);
    } catch (IllegalArgumentException failure) {
      throw invalid("Collection page query is invalid", failure);
    }
  }

  ApplicationFormRecordView get(final PublishedApplicationForm form, final String recordId) {
    resolver.requireRead(form);
    try {
      FieldMapping mapping = mapping(form);
      DnaInvocationContext context = contexts.forForm(form);
      return readCurrent(form, mapping, recordId, context);
    } catch (DnaRuntimeException exception) {
      throw FormRecordFailures.fromDna(exception);
    } catch (IllegalArgumentException exception) {
      throw invalid("Record identity is invalid", exception);
    }
  }

  /** Uses the exact entry already resolved by a relation, without a second page-binding lookup. */
  ApplicationFormRecordView getDecorated(
      final PublishedApplicationForm form, final String recordId) {
    return identityLabels.decorate(form.tenantId(), form.document(), get(form, recordId));
  }

  ApplicationFormRecordView readCurrent(
      PublishedApplicationForm form,
      FieldMapping mapping,
      String recordId,
      DnaInvocationContext context) {
    long deadline = FormRecordReadAuthority.deadline();
    var record =
        FormRecordProjectionReads.record(
            projection(List.of(), mapping, form, context),
            batch -> {
              var query =
                  new RecordLookupQuery(form.physicalModelId(), schema(form), recordId, batch);
              var authority =
                  readAuthority.current(
                      form,
                      context,
                      new org.simplepoint.plugin.dna.runtime.api.record.RecordCurrentTargetsQuery(
                          "1",
                          new org.simplepoint.plugin.dna.runtime.api.record.OwnedRecordQuery(
                              query, List.of()),
                          null,
                          null,
                          30_000),
                      deadline);
              return dna.getRecord(authority, query);
            });
    return details.enrichAuthorized(
        form,
        view(record, mapping),
        query ->
            readAuthority.current(
                form,
                context,
                new org.simplepoint.plugin.dna.runtime.api.record.RecordCurrentTargetsQuery(
                    "1", query, null, null, 30_000),
                deadline));
  }

  RecordView loadRecord(
      final PublishedApplicationForm form,
      final FieldMapping mapping,
      final String recordId,
      final DnaInvocationContext context) {
    return FormRecordProjectionReads.record(
        projection(List.of(), mapping, form, context),
        batch ->
            dna.getRecord(
                context,
                new RecordLookupQuery(form.physicalModelId(), schema(form), recordId, batch)));
  }

  ApplicationFormRecordView validationView(
      PublishedApplicationForm form, String recordId, DnaInvocationContext context) {
    var mapping = mapping(form);
    return view(loadRecord(form, mapping, recordId, context), mapping);
  }

  private static ApplicationFormException invalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, message);
  }

  private static ApplicationFormException invalid(
      final String message, final RuntimeException cause) {
    return new ApplicationFormException(ApplicationFormErrorCode.RECORD_INVALID, message, cause);
  }
}
