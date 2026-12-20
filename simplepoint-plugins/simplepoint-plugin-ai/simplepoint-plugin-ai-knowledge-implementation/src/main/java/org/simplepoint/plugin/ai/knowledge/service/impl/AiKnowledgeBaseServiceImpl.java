package org.simplepoint.plugin.ai.knowledge.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.base.service.impl.BaseServiceImpl;
import org.simplepoint.plugin.ai.core.api.entity.AiModelDefinition;
import org.simplepoint.plugin.ai.core.api.model.AiModelType;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.repository.AiModelDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.service.AiEmbeddingService;
import org.simplepoint.plugin.ai.core.api.vo.AiEmbeddingResult;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy.ScopeAssignment;
import org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeBase;
import org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeDocument;
import org.simplepoint.plugin.ai.knowledge.api.error.AiKnowledgeValidationException;
import org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeRetrievalMode;
import org.simplepoint.plugin.ai.knowledge.api.properties.AiKnowledgeProperties;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeBaseRepository;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeChunkRepository;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeDocumentRepository;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeIndexJobRepository;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeBaseService;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.EmbeddingProbeRequest;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.EmbeddingProbeResult;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalCase;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalCaseResult;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalModeSummary;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalRequest;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalResult;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeRetrievalRequest;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeRetrievalResult;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSearchHit;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSearchSpec;
import org.simplepoint.plugin.storage.client.service.ObjectStorageRemoteService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Knowledge base management and retrieval implementation.
 */
@Service
public class AiKnowledgeBaseServiceImpl
    extends BaseServiceImpl<AiKnowledgeBaseRepository, AiKnowledgeBase, String>
    implements AiKnowledgeBaseService {

  private final AiKnowledgeBaseRepository repository;

  private final AiKnowledgeDocumentRepository documentRepository;

  private final AiKnowledgeChunkRepository chunkRepository;

  private final AiKnowledgeIndexJobRepository indexJobRepository;

  private final AiModelDefinitionRepository modelRepository;

  private final AiEmbeddingService embeddingService;

  private final AiScopeAccessPolicy scopeAccessPolicy;

  private final AiKnowledgeProperties properties;

  private final ObjectStorageRemoteService objectStorageRemoteService;

  /**
   * Creates the knowledge base service.
   */
  public AiKnowledgeBaseServiceImpl(
      final AiKnowledgeBaseRepository repository,
      final DetailsProviderService detailsProviderService,
      final AiKnowledgeDocumentRepository documentRepository,
      final AiKnowledgeChunkRepository chunkRepository,
      final AiKnowledgeIndexJobRepository indexJobRepository,
      final AiModelDefinitionRepository modelRepository,
      final AiEmbeddingService embeddingService,
      final AiScopeAccessPolicy scopeAccessPolicy,
      final AiKnowledgeProperties properties,
      final ObjectStorageRemoteService objectStorageRemoteService
  ) {
    super(repository, detailsProviderService);
    this.repository = repository;
    this.documentRepository = documentRepository;
    this.chunkRepository = chunkRepository;
    this.indexJobRepository = indexJobRepository;
    this.modelRepository = modelRepository;
    this.embeddingService = embeddingService;
    this.scopeAccessPolicy = scopeAccessPolicy;
    this.properties = properties;
    this.objectStorageRemoteService = objectStorageRemoteService;
  }

  @Override
  protected boolean isDataScopeApplicable() {
    return false;
  }

  /** {@inheritDoc} */
  @Override
  public <S extends AiKnowledgeBase> Page<S> limit(
      final Map<String, String> attributes,
      final Pageable pageable
  ) {
    Map<String, String> normalized = new LinkedHashMap<>();
    if (attributes != null) {
      normalized.putAll(attributes);
    }
    ScopeAssignment scope = scopeAccessPolicy.currentManagementScope();
    Map<String, String> required = Map.of(
        "tenantId", scope.tenantId() == null ? "is:null" : "equals:" + scope.tenantId());
    normalizeLikeQuery(normalized, "name");
    normalizeLikeQuery(normalized, "code");
    Page<S> page = super.limitScoped(normalized, required, pageable);
    page.getContent().forEach(this::decorate);
    return page;
  }

  /** {@inheritDoc} */
  @Override
  @Transactional(rollbackFor = Exception.class)
  public <S extends AiKnowledgeBase> S create(final S entity) {
    ScopeAssignment scope = scopeAccessPolicy.currentManagementScope();
    entity.setScopeType(scope.scopeType());
    entity.setTenantId(scope.tenantId());
    normalizeAndValidate(entity, null);
    S saved = super.create(entity);
    if (saved.getScopeType() == null) {
      saved.setScopeType(scope.scopeType());
      saved.setTenantId(scope.tenantId());
      repository.save(saved);
    }
    decorate(saved);
    return saved;
  }

  /** {@inheritDoc} */
  @Override
  @Transactional(rollbackFor = Exception.class)
  public <S extends AiKnowledgeBase> AiKnowledgeBase modifyById(final S entity) {
    AiKnowledgeBase current = findOwned(requireEntityId(entity));
    entity.setScopeType(current.getScopeType());
    entity.setTenantId(current.getTenantId());
    normalizeAndValidate(entity, current.getId());
    assertEmbeddingConfigurationCanChange(current, entity);
    AiKnowledgeBase updated = (AiKnowledgeBase) super.modifyById(entity);
    decorate(updated);
    return updated;
  }

  /** {@inheritDoc} */
  @Override
  public Optional<AiKnowledgeBase> findById(final String id) {
    Optional<AiKnowledgeBase> result = repository.findActiveById(requireValue(id, "知识库 ID 不能为空"));
    result.ifPresent(item -> scopeAccessPolicy.assertCanReadManagedResource(
        item.getScopeType(), item.getTenantId()
    ));
    result.ifPresent(this::assertAccessible);
    result.ifPresent(this::decorate);
    return result;
  }

  /** {@inheritDoc} */
  @Override
  @Transactional(rollbackFor = Exception.class)
  public void removeByIds(final Collection<String> ids) {
    if (ids == null || ids.isEmpty()) {
      return;
    }
    List<AiKnowledgeBase> knowledgeBases = ids.stream().map(this::findOwned).toList();
    for (AiKnowledgeBase knowledgeBase : knowledgeBases) {
      indexJobRepository.deleteByKnowledgeBaseId(knowledgeBase.getId());
      chunkRepository.deleteByKnowledgeBaseId(knowledgeBase.getId());
      List<AiKnowledgeDocument> documents = documentRepository
          .findAllActiveByKnowledgeBaseId(knowledgeBase.getId());
      List<String> documentIds = documents.stream()
          .map(AiKnowledgeDocument::getId)
          .toList();
      if (!documentIds.isEmpty()) {
        documentRepository.deleteByIds(documentIds);
      }
      documents.stream()
          .map(AiKnowledgeDocument::getStorageObjectId)
          .map(AiKnowledgeBaseServiceImpl::trimToNull)
          .filter(java.util.Objects::nonNull)
          .forEach(objectStorageRemoteService::delete);
    }
    super.removeByIds(ids);
  }

  /** {@inheritDoc} */
  @Override
  public AiKnowledgeRetrievalResult retrieve(
      final String knowledgeBaseId,
      final AiKnowledgeRetrievalRequest request
  ) {
    AiKnowledgeBase knowledgeBase = findOwned(knowledgeBaseId);
    if (!Boolean.TRUE.equals(knowledgeBase.getEnabled())) {
      throw AiKnowledgeValidationException.disabled();
    }
    if (request == null) {
      throw new IllegalArgumentException("检索请求不能为空");
    }
    String query = requireValue(request.getQuery(), "检索问题不能为空");
    AiKnowledgeRetrievalMode mode = request.getMode() == null
        ? knowledgeBase.getRetrievalMode() : request.getMode();
    int topK = request.getTopK() == null ? knowledgeBase.getTopK() : request.getTopK();
    double threshold = request.getScoreThreshold() == null
        ? knowledgeBase.getScoreThreshold() : request.getScoreThreshold();
    validateRange(topK, 1, 100, "Top K");
    validateUnitInterval(threshold, "最低相关度");
    List<Double> queryEmbedding = null;
    if (mode != AiKnowledgeRetrievalMode.KEYWORD) {
      validateEmbeddingModel(knowledgeBase);
      AiEmbeddingResult embedding = embeddingService.embed(
          knowledgeBase.getEmbeddingModelId(),
          List.of(query),
          knowledgeBase.getEmbeddingDimensions()
      );
      validateEmbeddingDimensions(knowledgeBase, embedding.dimensions());
      queryEmbedding = embedding.vectors().getFirst();
    }
    AiKnowledgeSearchSpec spec = new AiKnowledgeSearchSpec(
        knowledgeBase.getId(),
        query,
        mode,
        queryEmbedding,
        request.getDocumentIds(),
        topK,
        threshold,
        knowledgeBase.getVectorWeight(),
        knowledgeBase.getKeywordWeight()
    );
    return new AiKnowledgeRetrievalResult(query, mode, chunkRepository.search(spec));
  }

  /** {@inheritDoc} */
  @Override
  public RagEvalResult evaluate(
      final String knowledgeBaseId,
      final RagEvalRequest request
  ) {
    AiKnowledgeBase knowledgeBase = findOwned(knowledgeBaseId);
    if (!Boolean.TRUE.equals(knowledgeBase.getEnabled())) {
      throw AiKnowledgeValidationException.disabled();
    }
    if (request == null || request.cases() == null || request.cases().isEmpty()) {
      throw new IllegalArgumentException("评测用例列表不能为空");
    }
    if (request.cases().size() > 25) {
      throw new IllegalArgumentException("单次批量评测最多支持 25 条用例");
    }
    List<AiKnowledgeRetrievalMode> modes = resolveEvaluationModes(knowledgeBase, request.modes());
    Integer defaultTopK = request.defaultTopK();
    if (defaultTopK != null) {
      validateRange(defaultTopK, 1, 50, "默认 Top K");
    }
    if (request.scoreThreshold() != null) {
      validateUnitInterval(request.scoreThreshold(), "最低相关度");
    }

    List<RagEvalModeSummary> modeSummaries = new ArrayList<>(modes.size());
    for (AiKnowledgeRetrievalMode mode : modes) {
      modeSummaries.add(
          evaluateSingleMode(knowledgeBase, mode, request.cases(), defaultTopK, request.scoreThreshold()));
    }
    return new RagEvalResult(
        knowledgeBase.getId(),
        knowledgeBase.getName(),
        request.cases().size(),
        List.copyOf(modeSummaries));
  }

  /** {@inheritDoc} */
  @Override
  public EmbeddingProbeResult probeEmbedding(final EmbeddingProbeRequest request) {
    if (request == null) {
      throw new IllegalArgumentException("Embedding 探测请求不能为空");
    }
    String modelId = requireValue(request.embeddingModelId(), "Embedding 模型 ID 不能为空");
    AiModelDefinition model = modelRepository.findActiveById(modelId)
        .orElseThrow(AiKnowledgeValidationException::embeddingModelUnavailable);
    if (model.getModelType() != AiModelType.EMBEDDING
        || !Boolean.TRUE.equals(model.getEnabled())
        || !Boolean.TRUE.equals(model.getAvailable())
        || !scopeAccessPolicy.canUseResource(model.getScopeType(), model.getTenantId())) {
      throw AiKnowledgeValidationException.embeddingModelUnavailable();
    }
    long started = System.nanoTime();
    try {
      AiEmbeddingResult result = embeddingService.embed(
          modelId,
          List.of("SimplePoint embedding dimension probe"),
          null);
      long latencyMs = Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
      return new EmbeddingProbeResult(modelId, result.dimensions(), latencyMs, "OK", null);
    } catch (RuntimeException ex) {
      long latencyMs = Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
      String msg = ex.getMessage() == null || ex.getMessage().isBlank()
          ? ex.getClass().getSimpleName()
          : ex.getMessage().trim();
      if (msg.length() > 300) {
        msg = msg.substring(0, 300);
      }
      return new EmbeddingProbeResult(modelId, null, latencyMs, "FAILED", msg);
    }
  }

  private RagEvalModeSummary evaluateSingleMode(
      final AiKnowledgeBase knowledgeBase,
      final AiKnowledgeRetrievalMode mode,
      final List<RagEvalCase> cases,
      final Integer defaultTopK,
      final Double scoreThreshold
  ) {
    List<RagEvalCaseResult> caseResults = new ArrayList<>(cases.size());
    int passedCount = 0;
    double reciprocalRankSum = 0.0D;
    long totalLatencyMs = 0L;

    for (int index = 0; index < cases.size(); index++) {
      RagEvalCase evalCase = cases.get(index);
      String query = evalCase == null ? null : trimToNull(evalCase.query());
      int topK = evalCase != null && evalCase.topK() != null
          ? evalCase.topK()
          : (defaultTopK != null ? defaultTopK : knowledgeBase.getTopK());
      topK = Math.max(1, Math.min(50, topK));
      if (query == null) {
        caseResults.add(new RagEvalCaseResult(
            index, "", topK, false, 0, 0.0D, 0L, 0, List.of(), List.of(), "评测问题不能为空"));
        continue;
      }
      Set<String> expectedDocs = normalizeStringSet(evalCase.expectedDocumentIds());
      List<String> expectedKeywords = normalizeKeywordList(evalCase.expectedKeywords());

      AiKnowledgeRetrievalRequest retrievalReq = new AiKnowledgeRetrievalRequest();
      retrievalReq.setQuery(query);
      retrievalReq.setMode(mode);
      retrievalReq.setTopK(topK);
      if (scoreThreshold != null) {
        retrievalReq.setScoreThreshold(scoreThreshold);
      }

      long started = System.nanoTime();
      try {
        AiKnowledgeRetrievalResult retrieval = retrieve(knowledgeBase.getId(), retrievalReq);
        long latencyMs = Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
        totalLatencyMs += latencyMs;
        List<AiKnowledgeSearchHit> hits =
            retrieval.hits() == null ? List.of() : retrieval.hits();
        CaseMatchOutcome outcome = evaluateCaseHits(hits, expectedDocs, expectedKeywords);
        if (outcome.passed()) {
          passedCount++;
          reciprocalRankSum += outcome.reciprocalRank();
        }
        caseResults.add(new RagEvalCaseResult(
            index,
            query,
            topK,
            outcome.passed(),
            outcome.firstHitRank(),
            round(outcome.reciprocalRank(), 4),
            latencyMs,
            hits.size(),
            outcome.matchedDocumentIds(),
            outcome.matchedKeywords(),
            null));
      } catch (RuntimeException ex) {
        long latencyMs = Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
        totalLatencyMs += latencyMs;
        String err = ex.getMessage() == null || ex.getMessage().isBlank()
            ? ex.getClass().getSimpleName()
            : ex.getMessage().trim();
        caseResults.add(new RagEvalCaseResult(
            index, query, topK, false, 0, 0.0D, latencyMs, 0, List.of(), List.of(), err));
      }
    }

    int total = cases.size();
    double recallAtK = total == 0 ? 0.0D : round((double) passedCount / total, 4);
    double mrr = total == 0 ? 0.0D : round(reciprocalRankSum / total, 4);
    double avgLatencyMs = total == 0 ? 0.0D : round((double) totalLatencyMs / total, 2);
    return new RagEvalModeSummary(
        mode, recallAtK, mrr, avgLatencyMs, passedCount, total, List.copyOf(caseResults));
  }

  private static CaseMatchOutcome evaluateCaseHits(
      final List<AiKnowledgeSearchHit> hits,
      final Set<String> expectedDocs,
      final List<String> expectedKeywords
  ) {
    boolean hasCriteria = !expectedDocs.isEmpty() || !expectedKeywords.isEmpty();
    int firstHitRank = 0;
    Set<String> matchedDocs = new LinkedHashSet<>();
    Set<String> matchedKeywords = new LinkedHashSet<>();
    for (int i = 0; i < hits.size(); i++) {
      AiKnowledgeSearchHit hit = hits.get(i);
      boolean hitMatched = false;
      if (!expectedDocs.isEmpty() && hit.documentId() != null
          && expectedDocs.contains(hit.documentId())) {
        matchedDocs.add(hit.documentId());
        hitMatched = true;
      }
      if (!expectedKeywords.isEmpty()) {
        String text = ((hit.content() == null ? "" : hit.content())
            + " "
            + (hit.documentName() == null ? "" : hit.documentName())).toLowerCase(Locale.ROOT);
        for (String kw : expectedKeywords) {
          if (text.contains(kw.toLowerCase(Locale.ROOT))) {
            matchedKeywords.add(kw);
            hitMatched = true;
          }
        }
      }
      if (!hasCriteria) {
        hitMatched = true;
      }
      if (hitMatched && firstHitRank == 0) {
        firstHitRank = i + 1;
      }
    }
    boolean passed = firstHitRank > 0;
    double rr = passed ? 1.0D / firstHitRank : 0.0D;
    return new CaseMatchOutcome(
        passed, firstHitRank, rr, List.copyOf(matchedDocs), List.copyOf(matchedKeywords));
  }

  private static List<AiKnowledgeRetrievalMode> resolveEvaluationModes(
      final AiKnowledgeBase knowledgeBase,
      final List<AiKnowledgeRetrievalMode> requested
  ) {
    if (requested == null || requested.isEmpty()) {
      return List.of(
          knowledgeBase.getRetrievalMode() == null
              ? AiKnowledgeRetrievalMode.HYBRID
              : knowledgeBase.getRetrievalMode());
    }
    Set<AiKnowledgeRetrievalMode> deduped = new LinkedHashSet<>();
    for (AiKnowledgeRetrievalMode mode : requested) {
      if (mode != null) {
        deduped.add(mode);
      }
    }
    if (deduped.isEmpty()) {
      return List.of(AiKnowledgeRetrievalMode.HYBRID);
    }
    return List.copyOf(deduped);
  }

  private static Set<String> normalizeStringSet(final List<String> items) {
    if (items == null || items.isEmpty()) {
      return Set.of();
    }
    Set<String> out = new LinkedHashSet<>();
    for (String item : items) {
      String trimmed = trimToNull(item);
      if (trimmed != null) {
        out.add(trimmed);
      }
    }
    return Set.copyOf(out);
  }

  private static List<String> normalizeKeywordList(final List<String> items) {
    if (items == null || items.isEmpty()) {
      return List.of();
    }
    List<String> out = new ArrayList<>();
    for (String item : items) {
      String trimmed = trimToNull(item);
      if (trimmed != null) {
        out.add(trimmed);
      }
    }
    return List.copyOf(out);
  }

  private static double round(final double value, final int scale) {
    if (!Double.isFinite(value)) {
      return 0.0D;
    }
    return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).doubleValue();
  }

  private record CaseMatchOutcome(
      boolean passed,
      int firstHitRank,
      double reciprocalRank,
      List<String> matchedDocumentIds,
      List<String> matchedKeywords
  ) {}

  private void normalizeAndValidate(final AiKnowledgeBase entity, final String currentId) {
    if (entity == null) {
      throw new IllegalArgumentException("知识库配置不能为空");
    }
    entity.setName(requireValue(entity.getName(), "知识库名称不能为空"));
    entity.setCode(requireValue(entity.getCode(), "知识库编码不能为空"));
    entity.setDescription(trimToNull(entity.getDescription()));
    entity.setEmbeddingModelId(trimToNull(entity.getEmbeddingModelId()));
    entity.setChunkSize(entity.getChunkSize() == null ? 1000 : entity.getChunkSize());
    entity.setChunkOverlap(entity.getChunkOverlap() == null ? 150 : entity.getChunkOverlap());
    entity.setRetrievalMode(entity.getRetrievalMode() == null
        ? AiKnowledgeRetrievalMode.HYBRID : entity.getRetrievalMode());
    entity.setTopK(entity.getTopK() == null ? 10 : entity.getTopK());
    entity.setScoreThreshold(entity.getScoreThreshold() == null
        ? 0.0D : entity.getScoreThreshold());
    entity.setVectorWeight(entity.getVectorWeight() == null ? 0.7D : entity.getVectorWeight());
    entity.setKeywordWeight(entity.getKeywordWeight() == null ? 0.3D : entity.getKeywordWeight());
    entity.setEnabled(entity.getEnabled() == null ? Boolean.TRUE : entity.getEnabled());
    validateRange(entity.getChunkSize(), 100, 8000, "分块大小");
    validateRange(entity.getChunkOverlap(), 0, 2000, "分块重叠");
    if (entity.getChunkOverlap() >= entity.getChunkSize()) {
      throw AiKnowledgeValidationException.chunkOverlapInvalid();
    }
    validateRange(entity.getTopK(), 1, 100, "Top K");
    validateUnitInterval(entity.getScoreThreshold(), "最低相关度");
    validateUnitInterval(entity.getVectorWeight(), "向量权重");
    validateUnitInterval(entity.getKeywordWeight(), "关键词权重");
    double totalWeight = entity.getVectorWeight() + entity.getKeywordWeight();
    if (totalWeight <= 0.0D) {
      throw AiKnowledgeValidationException.weightsInvalid();
    }
    entity.setVectorWeight(entity.getVectorWeight() / totalWeight);
    entity.setKeywordWeight(entity.getKeywordWeight() / totalWeight);
    if (entity.getEmbeddingDimensions() != null) {
      validateRange(
          entity.getEmbeddingDimensions(),
          1,
          properties.getStoredVectorDimensions(),
          "Embedding 维度"
      );
    }
    if (entity.getRetrievalMode() != AiKnowledgeRetrievalMode.KEYWORD) {
      validateEmbeddingModel(entity);
    }
    repository.findActiveByCodeAndScope(
        entity.getCode(), entity.getScopeType(), entity.getTenantId()
    ).filter(existing -> currentId == null || !existing.getId().equals(currentId))
        .ifPresent(existing -> {
          throw AiKnowledgeValidationException.duplicateCode();
        });
  }

  private void validateEmbeddingModel(final AiKnowledgeBase knowledgeBase) {
    String modelId = trimToNull(knowledgeBase.getEmbeddingModelId());
    if (modelId == null) {
      throw AiKnowledgeValidationException.embeddingModelRequired();
    }
    AiModelDefinition model = modelRepository.findActiveById(modelId)
        .orElseThrow(AiKnowledgeValidationException::embeddingModelUnavailable);
    if (model.getModelType() != AiModelType.EMBEDDING
        || !Boolean.TRUE.equals(model.getEnabled())
        || !Boolean.TRUE.equals(model.getAvailable())
        || !scopeAccessPolicy.canUseResource(model.getScopeType(), model.getTenantId())) {
      throw AiKnowledgeValidationException.embeddingModelUnavailable();
    }
  }

  private void validateEmbeddingDimensions(
      final AiKnowledgeBase knowledgeBase,
      final int actualDimensions
  ) {
    if (actualDimensions > properties.getStoredVectorDimensions()) {
      throw AiKnowledgeValidationException.embeddingDimensionsExceeded();
    }
    if (knowledgeBase.getEmbeddingDimensions() != null
        && knowledgeBase.getEmbeddingDimensions() != actualDimensions) {
      throw AiKnowledgeValidationException.embeddingDimensionsMismatch();
    }
  }

  private void assertEmbeddingConfigurationCanChange(
      final AiKnowledgeBase current,
      final AiKnowledgeBase requested
  ) {
    long chunks = chunkRepository.countByKnowledgeBaseId(current.getId());
    if (chunks == 0) {
      return;
    }
    if (!java.util.Objects.equals(current.getEmbeddingModelId(), requested.getEmbeddingModelId())
        || !java.util.Objects.equals(
            current.getEmbeddingDimensions(), requested.getEmbeddingDimensions())) {
      throw AiKnowledgeValidationException.embeddingChangeBlocked();
    }
  }

  private AiKnowledgeBase findOwned(final String id) {
    AiKnowledgeBase knowledgeBase = repository.findActiveById(requireValue(id, "知识库 ID 不能为空"))
        .orElseThrow(AiKnowledgeValidationException::notFound);
    scopeAccessPolicy.assertCanManageOwnedResource(
        knowledgeBase.getScopeType(), knowledgeBase.getTenantId()
    );
    assertAccessible(knowledgeBase);
    return knowledgeBase;
  }

  private void decorate(final AiKnowledgeBase knowledgeBase) {
    knowledgeBase.setScopeType(AiScopeAccessPolicy.effectiveScope(knowledgeBase.getScopeType()));
    knowledgeBase.setDocumentCount(
        documentRepository.countActiveByKnowledgeBaseId(knowledgeBase.getId())
    );
    knowledgeBase.setChunkCount(chunkRepository.countByKnowledgeBaseId(knowledgeBase.getId()));
  }

  private static void validateRange(
      final int value,
      final int minimum,
      final int maximum,
      final String field
  ) {
    if (value < minimum || value > maximum) {
      throw new IllegalArgumentException(
          field + "必须在 " + minimum + " 到 " + maximum + " 之间"
      );
    }
  }

  private static void validateUnitInterval(final double value, final String field) {
    if (Double.isNaN(value) || value < 0.0D || value > 1.0D) {
      throw new IllegalArgumentException(field + "必须在 0 到 1 之间");
    }
  }

  private static String requireEntityId(final AiKnowledgeBase entity) {
    if (entity == null) {
      throw new IllegalArgumentException("知识库配置不能为空");
    }
    return requireValue(entity.getId(), "知识库 ID 不能为空");
  }

  private static String requireValue(final String value, final String message) {
    String normalized = trimToNull(value);
    if (normalized == null) {
      throw new IllegalArgumentException(message);
    }
    return normalized;
  }

  private static String trimToNull(final String value) {
    if (value == null) {
      return null;
    }
    String normalized = value.trim();
    return normalized.isEmpty() ? null : normalized;
  }

  private static void normalizeLikeQuery(
      final Map<String, String> attributes,
      final String field
  ) {
    String value = attributes.get(field);
    if (value != null && !value.isBlank() && !value.contains(":")) {
      attributes.put(field, "like:" + value.trim());
    }
  }
}
