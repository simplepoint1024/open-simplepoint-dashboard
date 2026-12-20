package org.simplepoint.plugin.ai.knowledge.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.plugin.ai.core.api.entity.AiModelDefinition;
import org.simplepoint.plugin.ai.core.api.model.AiModelType;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.repository.AiModelDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.service.AiEmbeddingService;
import org.simplepoint.plugin.ai.core.api.vo.AiEmbeddingResult;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy;
import org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeBase;
import org.simplepoint.plugin.ai.knowledge.api.error.AiKnowledgeValidationException;
import org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeRetrievalMode;
import org.simplepoint.plugin.ai.knowledge.api.properties.AiKnowledgeProperties;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeBaseRepository;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeChunkRepository;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeDocumentRepository;
import org.simplepoint.plugin.ai.knowledge.api.repository.AiKnowledgeIndexJobRepository;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.EmbeddingProbeRequest;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalCase;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalRequest;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSearchHit;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSearchSpec;
import org.simplepoint.plugin.storage.client.service.ObjectStorageRemoteService;

/** Tests for RAG batch Recall@K / MRR evaluation and embedding model auto-probing. */
class AiKnowledgeEvaluationTest {

  private AiKnowledgeBaseRepository kbRepo;
  private AiKnowledgeChunkRepository chunkRepo;
  private AiModelDefinitionRepository modelRepo;
  private AiEmbeddingService embeddingService;
  private AiScopeAccessPolicy scopePolicy;
  private AiKnowledgeBaseServiceImpl service;
  private AiKnowledgeBase kb;

  @BeforeEach
  void setUp() {
    kbRepo = mock(AiKnowledgeBaseRepository.class);
    chunkRepo = mock(AiKnowledgeChunkRepository.class);
    modelRepo = mock(AiModelDefinitionRepository.class);
    embeddingService = mock(AiEmbeddingService.class);
    scopePolicy = mock(AiScopeAccessPolicy.class);

    kb = new AiKnowledgeBase();
    kb.setId("kb-1");
    kb.setName("企业制度库");
    kb.setCode("enterprise-policies");
    kb.setScopeType(AiResourceScope.TENANT);
    kb.setTenantId("tenant-a");
    kb.setEnabled(true);
    kb.setEmbeddingModelId("emb-1");
    kb.setEmbeddingDimensions(3);
    kb.setRetrievalMode(AiKnowledgeRetrievalMode.HYBRID);
    kb.setTopK(5);
    kb.setScoreThreshold(0.0D);
    kb.setVectorWeight(0.7D);
    kb.setKeywordWeight(0.3D);

    AiModelDefinition embModel = new AiModelDefinition();
    embModel.setId("emb-1");
    embModel.setModelId("text-embedding-3-small");
    embModel.setModelType(AiModelType.EMBEDDING);
    embModel.setScopeType(AiResourceScope.SYSTEM);
    embModel.setEnabled(true);
    embModel.setAvailable(true);

    when(kbRepo.findActiveById("kb-1")).thenReturn(Optional.of(kb));
    when(modelRepo.findActiveById("emb-1")).thenReturn(Optional.of(embModel));
    when(scopePolicy.canUseResource(AiResourceScope.SYSTEM, null)).thenReturn(true);

    AiKnowledgeProperties props = new AiKnowledgeProperties();
    service =
        new AiKnowledgeBaseServiceImpl(
            kbRepo,
            mock(DetailsProviderService.class),
            mock(AiKnowledgeDocumentRepository.class),
            chunkRepo,
            mock(AiKnowledgeIndexJobRepository.class),
            modelRepo,
            embeddingService,
            scopePolicy,
            props,
            mock(ObjectStorageRemoteService.class));
  }

  @Test
  void evaluatesBatchRecallAndMrrAcrossKeywordVectorAndHybridModes() {
    when(embeddingService.embed(eq("emb-1"), any(), eq(3)))
        .thenReturn(new AiEmbeddingResult("text-embedding-3-small", 3, List.of(List.of(0.1, 0.2, 0.3))));

    when(chunkRepo.search(any(AiKnowledgeSearchSpec.class)))
        .thenAnswer(
            inv -> {
              AiKnowledgeSearchSpec spec = inv.getArgument(0);
              if (spec.query().contains("差旅")) {
                // Rank 1 hit by document ID.
                return List.of(hit("doc-travel", "差旅制度", "一线城市住宿上限 600 元/晚"));
              }
              if (spec.query().contains("年假")) {
                // Rank 2 hit by keyword.
                return List.of(
                    hit("doc-other", "考勤说明", "每日 9:00 打卡"),
                    hit("doc-leave", "休假制度", "入职满一年享有 5 天带薪年假"));
              }
              // Miss!
              return List.of(hit("doc-irrelevant", "其他说明", "无关内容"));
            });

    RagEvalRequest request =
        new RagEvalRequest(
            List.of(
                new RagEvalCase("差旅住宿标准是多少？", List.of("doc-travel"), null, 3),
                new RagEvalCase("年假有几天？", null, List.of("带薪年假"), 3),
                new RagEvalCase("期权行权窗口期？", List.of("doc-equity"), List.of("行权"), 3)),
            List.of(
                AiKnowledgeRetrievalMode.KEYWORD,
                AiKnowledgeRetrievalMode.VECTOR,
                AiKnowledgeRetrievalMode.HYBRID),
            5,
            0.0D);

    var result = service.evaluate("kb-1", request);
    assertEquals("kb-1", result.knowledgeBaseId());
    assertEquals(3, result.totalCases());
    assertEquals(3, result.modes().size());

    for (var modeSummary : result.modes()) {
      assertEquals(3, modeSummary.totalCount());
      assertEquals(2, modeSummary.passedCount());
      // Recall@K = 2/3 = 0.6667
      assertEquals(0.6667D, modeSummary.recallAtK());
      // MRR = (1.0 + 0.5 + 0.0) / 3 = 0.5
      assertEquals(0.5D, modeSummary.mrr());

      assertTrue(modeSummary.cases().get(0).passed());
      assertEquals(1, modeSummary.cases().get(0).firstHitRank());
      assertEquals(List.of("doc-travel"), modeSummary.cases().get(0).matchedDocumentIds());

      assertTrue(modeSummary.cases().get(1).passed());
      assertEquals(2, modeSummary.cases().get(1).firstHitRank());
      assertEquals(0.5D, modeSummary.cases().get(1).reciprocalRank());
      assertEquals(List.of("带薪年假"), modeSummary.cases().get(1).matchedKeywords());

      assertFalse(modeSummary.cases().get(2).passed());
      assertEquals(0, modeSummary.cases().get(2).firstHitRank());
    }
  }

  @Test
  void evaluationEnforcesCaseBounds() {
    assertThrows(
        IllegalArgumentException.class,
        () -> service.evaluate("kb-1", new RagEvalRequest(List.of(), null, null, null)));
    List<RagEvalCase> tooMany =
        IntStream.range(0, 26)
            .mapToObj(i -> new RagEvalCase("q-" + i, List.of("d"), null, 3))
            .toList();
    assertThrows(
        IllegalArgumentException.class,
        () -> service.evaluate("kb-1", new RagEvalRequest(tooMany, null, null, null)));
  }

  @Test
  void probesEmbeddingDimensionsAndReportsFailuresCleanly() {
    when(embeddingService.embed(
            eq("emb-1"), eq(List.of("SimplePoint embedding dimension probe")), eq(null)))
        .thenReturn(new AiEmbeddingResult("text-embedding-3-small", 1536, List.of(List.of(0.1))));

    var ok = service.probeEmbedding(new EmbeddingProbeRequest("emb-1"));
    assertEquals("emb-1", ok.modelId());
    assertEquals(1536, ok.dimensions());
    assertEquals("OK", ok.status());
    assertNull(ok.errorMessage());

    when(embeddingService.embed(
            eq("emb-1"), eq(List.of("SimplePoint embedding dimension probe")), eq(null)))
        .thenThrow(new IllegalStateException("provider timeout"));
    var failed = service.probeEmbedding(new EmbeddingProbeRequest("emb-1"));
    assertEquals("FAILED", failed.status());
    assertNull(failed.dimensions());
    assertTrue(failed.errorMessage().contains("provider timeout"));

    // Non-embedding model is rejected.
    AiModelDefinition llm = new AiModelDefinition();
    llm.setId("llm-1");
    llm.setModelType(AiModelType.LLM);
    llm.setEnabled(true);
    llm.setAvailable(true);
    llm.setScopeType(AiResourceScope.SYSTEM);
    when(modelRepo.findActiveById("llm-1")).thenReturn(Optional.of(llm));
    assertThrows(
        AiKnowledgeValidationException.class,
        () -> service.probeEmbedding(new EmbeddingProbeRequest("llm-1")));
  }

  private static AiKnowledgeSearchHit hit(
      final String docId, final String docName, final String content) {
    return new AiKnowledgeSearchHit("chunk-" + docId, docId, docName, 0, content, 0.9, 0.9, 0.8, null);
  }
}
