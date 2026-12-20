package org.simplepoint.plugin.ai.knowledge.service.impl;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.service.AiEmbeddingService;
import org.simplepoint.plugin.ai.core.api.vo.AiEmbeddingResult;
import org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeBase;
import org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeDocument;
import org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeDocumentSourceType;
import org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeDocumentStatus;
import org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeRetrievalMode;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeBaseRepository;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeChunkRepository;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeDocumentRepository;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeIndexJobRepository;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeChunkRecord;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSearchHit;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSearchSpec;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.RemoveDocumentCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchHit;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchResult;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.UpsertDocumentCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.UpsertDocumentResult;
import org.simplepoint.plugin.ai.knowledge.service.index.KnowledgeIndexCoordinator;
import org.simplepoint.plugin.ai.knowledge.service.support.KnowledgeTextChunker;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trusted cross-module synchronization and scoped retrieval adapter for {@code ai-knowledge}.
 */
@Service
@RemoteProvider
public class AiKnowledgeSyncPortImpl implements AiKnowledgeSyncPort {

  private static final int DEFAULT_CHUNK_SIZE = 1000;
  private static final int DEFAULT_CHUNK_OVERLAP = 150;
  private static final int DEFAULT_TOP_K = 6;

  private final AiKnowledgeBaseRepository knowledgeBaseRepository;
  private final AiKnowledgeDocumentRepository documentRepository;
  private final AiKnowledgeChunkRepository chunkRepository;
  private final AiKnowledgeIndexJobRepository indexJobRepository;
  private final KnowledgeIndexCoordinator indexCoordinator;
  private final KnowledgeTextChunker chunker;
  private final AiEmbeddingService embeddingService;

  /** Creates the cross-module knowledge synchronization port. */
  public AiKnowledgeSyncPortImpl(
      final AiKnowledgeBaseRepository knowledgeBaseRepository,
      final AiKnowledgeDocumentRepository documentRepository,
      final AiKnowledgeChunkRepository chunkRepository,
      final AiKnowledgeIndexJobRepository indexJobRepository,
      final KnowledgeIndexCoordinator indexCoordinator,
      final KnowledgeTextChunker chunker,
      final AiEmbeddingService embeddingService) {
    this.knowledgeBaseRepository = knowledgeBaseRepository;
    this.documentRepository = documentRepository;
    this.chunkRepository = chunkRepository;
    this.indexJobRepository = indexJobRepository;
    this.indexCoordinator = indexCoordinator;
    this.chunker = chunker;
    this.embeddingService = embeddingService;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public UpsertDocumentResult upsertExternalDocument(final UpsertDocumentCommand command) {
    if (command == null) {
      throw new IllegalArgumentException("知识库同步命令不能为空");
    }
    String normalizedTenantId = trimToNull(command.tenantId());
    AiResourceScope scopeType =
        normalizedTenantId == null ? AiResourceScope.SYSTEM : AiResourceScope.TENANT;
    String code = requireText(command.knowledgeBaseCode(), "知识库编码不能为空");
    final String docName = requireText(command.documentName(), "文档名称不能为空");
    final String content = requireText(command.content(), "文档内容不能为空");

    AiKnowledgeBase kb =
        knowledgeBaseRepository
            .findActiveByCodeAndScope(code, scopeType, normalizedTenantId)
            .orElseGet(() -> createManagedKnowledgeBase(scopeType, normalizedTenantId, command));

    String previousId = trimToNull(command.previousDocumentId());
    if (previousId != null) {
      documentRepository
          .findActiveById(previousId)
          .filter(doc -> kb.getId().equals(doc.getKnowledgeBaseId()))
          .ifPresent(this::deleteDocumentInternal);
    }

    AiKnowledgeDocument document = new AiKnowledgeDocument();
    document.setKnowledgeBaseId(kb.getId());
    document.setScopeType(scopeType);
    document.setTenantId(normalizedTenantId);
    document.setName(truncate(docName, 512));
    document.setMimeType("text/markdown; charset=UTF-8");
    document.setFileSize((long) content.getBytes(StandardCharsets.UTF_8).length);
    document.setContentHash(sha256(content));
    document.setSourceType(AiKnowledgeDocumentSourceType.TEXT);
    document.setMetadataJson(trimToNull(command.metadataJson()));
    document.setExtractedText(content);

    if (kb.getRetrievalMode() == AiKnowledgeRetrievalMode.KEYWORD
        || trimToNull(kb.getEmbeddingModelId()) == null) {
      document.setStatus(AiKnowledgeDocumentStatus.READY);
      document.setProcessedAt(Instant.now());
      document.setErrorMessage(null);
      int chunkSize = kb.getChunkSize() == null ? DEFAULT_CHUNK_SIZE : kb.getChunkSize();
      int overlap = kb.getChunkOverlap() == null ? DEFAULT_CHUNK_OVERLAP : kb.getChunkOverlap();
      List<String> slices = chunker.split(content, chunkSize, overlap);
      document.setChunkCount(slices.size());
      AiKnowledgeDocument saved = documentRepository.save(document);
      List<AiKnowledgeChunkRecord> records = new ArrayList<>(slices.size());
      for (int i = 0; i < slices.size(); i++) {
        String slice = slices.get(i);
        records.add(
            new AiKnowledgeChunkRecord(
                UUID.randomUUID().toString(),
                kb.getId(),
                saved.getId(),
                scopeType,
                normalizedTenantId,
                i,
                slice,
                saved.getMetadataJson(),
                slice.length(),
                null,
                null));
      }
      chunkRepository.replaceDocumentChunks(saved.getId(), records);
      return new UpsertDocumentResult(kb.getId(), saved.getId(), saved.getStatus().name());
    }

    AiKnowledgeDocument saved = indexCoordinator.saveAndEnqueue(document);
    return new UpsertDocumentResult(kb.getId(), saved.getId(), saved.getStatus().name());
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void removeExternalDocument(final RemoveDocumentCommand command) {
    if (command == null || trimToNull(command.documentId()) == null) {
      return;
    }
    String normalizedTenantId = trimToNull(command.tenantId());
    documentRepository
        .findActiveById(command.documentId().trim())
        .filter(
            doc ->
                Objects.equals(doc.getTenantId(), normalizedTenantId)
                    && (trimToNull(command.knowledgeBaseId()) == null
                        || command.knowledgeBaseId().trim().equals(doc.getKnowledgeBaseId())))
        .ifPresent(this::deleteDocumentInternal);
  }

  @Override
  public ScopedSearchResult searchScoped(final ScopedSearchCommand command) {
    if (command == null || trimToNull(command.query()) == null) {
      return new ScopedSearchResult("", List.of());
    }
    final String query = command.query().trim();
    String normalizedTenantId = trimToNull(command.tenantId());
    final int topK =
        command.topK() == null
            ? DEFAULT_TOP_K
            : Math.max(1, Math.min(20, command.topK()));

    Set<AiKnowledgeBase> targets = new LinkedHashSet<>();
    if (command.knowledgeBaseIds() != null && !command.knowledgeBaseIds().isEmpty()) {
      for (String kbId : command.knowledgeBaseIds()) {
        if (trimToNull(kbId) == null) {
          continue;
        }
        knowledgeBaseRepository
            .findActiveById(kbId.trim())
            .filter(kb -> Boolean.TRUE.equals(kb.getEnabled()) && isVisible(kb, normalizedTenantId))
            .ifPresent(targets::add);
      }
    }
    if (trimToNull(command.knowledgeBaseCode()) != null) {
      String code = command.knowledgeBaseCode().trim();
      if (normalizedTenantId != null) {
        knowledgeBaseRepository
            .findActiveByCodeAndScope(code, AiResourceScope.TENANT, normalizedTenantId)
            .filter(kb -> Boolean.TRUE.equals(kb.getEnabled()))
            .ifPresent(targets::add);
      }
      knowledgeBaseRepository
          .findActiveByCodeAndScope(code, AiResourceScope.SYSTEM, null)
          .filter(kb -> Boolean.TRUE.equals(kb.getEnabled()))
          .ifPresent(targets::add);
    }
    if ((command.knowledgeBaseIds() == null || command.knowledgeBaseIds().isEmpty())
        && trimToNull(command.knowledgeBaseCode()) == null) {
      List<AiKnowledgeBase> scoped =
          knowledgeBaseRepository.findActiveEnabledForScope(
              normalizedTenantId, PageRequest.of(0, 20));
      if (scoped != null) {
        targets.addAll(scoped);
      }
    }

    List<ScopedSearchHit> aggregated = new ArrayList<>();
    for (AiKnowledgeBase kb : targets) {
      AiKnowledgeRetrievalMode effectiveMode = kb.getRetrievalMode();
      List<Double> vector = null;
      if (effectiveMode != AiKnowledgeRetrievalMode.KEYWORD
          && trimToNull(kb.getEmbeddingModelId()) != null) {
        try {
          AiEmbeddingResult embedded =
              embeddingService.embed(
                  kb.getEmbeddingModelId(), List.of(query), kb.getEmbeddingDimensions());
          if (embedded != null && embedded.vectors() != null && !embedded.vectors().isEmpty()) {
            vector = embedded.vectors().getFirst();
          } else {
            effectiveMode = AiKnowledgeRetrievalMode.KEYWORD;
          }
        } catch (RuntimeException ignored) {
          // Gracefully fall back to PostgreSQL FTS+trigram keyword search if embedding fails.
          effectiveMode = AiKnowledgeRetrievalMode.KEYWORD;
        }
      } else {
        effectiveMode = AiKnowledgeRetrievalMode.KEYWORD;
      }
      AiKnowledgeSearchSpec spec =
          new AiKnowledgeSearchSpec(
              kb.getId(),
              query,
              effectiveMode,
              vector,
              null,
              topK,
              kb.getScoreThreshold() == null ? 0.0D : kb.getScoreThreshold(),
              kb.getVectorWeight() == null ? 0.7D : kb.getVectorWeight(),
              kb.getKeywordWeight() == null ? 0.3D : kb.getKeywordWeight());
      List<AiKnowledgeSearchHit> hits = chunkRepository.search(spec);
      for (AiKnowledgeSearchHit hit : hits) {
        aggregated.add(
            new ScopedSearchHit(
                kb.getId(),
                kb.getName(),
                hit.documentId(),
                hit.documentName(),
                hit.chunkIndex() == null ? 0 : hit.chunkIndex(),
                hit.content(),
                hit.score() == null ? 0.0D : hit.score(),
                hit.metadataJson()));
      }
    }

    List<ScopedSearchHit> ranked =
        aggregated.stream()
            .sorted(Comparator.comparingDouble(ScopedSearchHit::score).reversed())
            .limit(topK)
            .toList();
    return new ScopedSearchResult(query, ranked);
  }

  private AiKnowledgeBase createManagedKnowledgeBase(
      final AiResourceScope scopeType,
      final String tenantId,
      final UpsertDocumentCommand command) {
    AiKnowledgeBase kb = new AiKnowledgeBase();
    kb.setScopeType(scopeType);
    kb.setTenantId(tenantId);
    kb.setCode(truncate(command.knowledgeBaseCode().trim(), 128));
    kb.setName(
        truncate(
            trimToNull(command.knowledgeBaseName()) == null
                ? "企业规章制度库"
                : command.knowledgeBaseName().trim(),
            200));
    kb.setDescription(
        truncate(
            trimToNull(command.knowledgeBaseDescription()) == null
                ? "由规章制度中心自动同步维护的企业制度知识库"
                : command.knowledgeBaseDescription().trim(),
            500));
    kb.setChunkSize(DEFAULT_CHUNK_SIZE);
    kb.setChunkOverlap(DEFAULT_CHUNK_OVERLAP);
    kb.setRetrievalMode(AiKnowledgeRetrievalMode.KEYWORD);
    kb.setTopK(DEFAULT_TOP_K);
    kb.setScoreThreshold(0.0D);
    kb.setVectorWeight(0.0D);
    kb.setKeywordWeight(1.0D);
    kb.setEnabled(Boolean.TRUE);
    return knowledgeBaseRepository.save(kb);
  }

  private void deleteDocumentInternal(final AiKnowledgeDocument doc) {
    indexJobRepository.deleteByDocumentIds(List.of(doc.getId()));
    chunkRepository.deleteByDocumentId(doc.getId());
    documentRepository.deleteByIds(List.of(doc.getId()));
  }

  private static boolean isVisible(final AiKnowledgeBase kb, final String tenantId) {
    if (kb.getScopeType() == AiResourceScope.SYSTEM) {
      return true;
    }
    return tenantId != null && tenantId.equals(kb.getTenantId());
  }

  private static String requireText(final String value, final String message) {
    String trimmed = trimToNull(value);
    if (trimmed == null) {
      throw new IllegalArgumentException(message);
    }
    return trimmed;
  }

  private static String trimToNull(final String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static String truncate(final String value, final int maxLen) {
    return value == null || value.length() <= maxLen ? value : value.substring(0, maxLen);
  }

  private static String sha256(final String value) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("当前运行环境不支持 SHA-256", ex);
    }
  }
}
