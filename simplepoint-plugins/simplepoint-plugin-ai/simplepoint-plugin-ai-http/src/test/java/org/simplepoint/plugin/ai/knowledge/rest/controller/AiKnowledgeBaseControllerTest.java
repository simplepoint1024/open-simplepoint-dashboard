package org.simplepoint.plugin.ai.knowledge.rest.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.plugin.ai.core.api.model.AiEmbeddingModelOption;
import org.simplepoint.plugin.ai.core.api.service.AiModelDefinitionService;
import org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeBase;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeBaseService;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeDocumentService;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AiKnowledgeBaseControllerTest {

  @Test
  void documentSchemaAndPagingTransportUseTheSameOwnedKnowledgeBase() throws Exception {
    var documents = mock(AiKnowledgeDocumentService.class);
    when(documents.querySchema("base-1"))
        .thenReturn(Map.of("schema", Map.of("type", "object"), "buttons", List.of()));
    when(documents.limit(org.mockito.ArgumentMatchers.eq("base-1"), any(), any()))
        .thenReturn(new PageImpl<>(List.of(), PageRequest.of(1, 5), 0));
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new AiKnowledgeBaseController(
                    mock(AiKnowledgeBaseService.class),
                    documents,
                    mock(AiModelDefinitionService.class)))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .build();
    mvc.perform(get("/workbench/knowledge-bases/base-1/documents/schema"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.schema.type").value("object"));
    mvc.perform(
            get("/workbench/knowledge-bases/base-1/documents")
                .param("status", "equals:READY")
                .param("page", "1")
                .param("size", "5")
                .param("sort", "chunkCount,desc"))
        .andExpect(status().isOk());
    var pageable = ArgumentCaptor.forClass(Pageable.class);
    verify(documents)
        .limit(
            org.mockito.ArgumentMatchers.eq("base-1"),
            org.mockito.ArgumentMatchers.argThat(
                filters -> "equals:READY".equals(filters.get("status"))),
            pageable.capture());
    org.assertj.core.api.Assertions.assertThat(pageable.getValue())
        .isEqualTo(PageRequest.of(1, 5, Sort.by(Sort.Direction.DESC, "chunkCount")));
    org.assertj.core.api.Assertions.assertThat(
            AiKnowledgeBaseController.class
                .getMethod("documentSchema", String.class)
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class)
                .value())
        .isEqualTo(
            "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')");
  }

  @Test
  void documentLimitsRouteReturnsConfiguredLimitAndRequiresDocumentAuthority() throws Exception {
    var documents = mock(AiKnowledgeDocumentService.class);
    when(documents.ingestionLimits()).thenReturn(Map.of("maxUploadBytes", 65536L));
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new AiKnowledgeBaseController(
                    mock(AiKnowledgeBaseService.class),
                    documents,
                    mock(AiModelDefinitionService.class)))
            .build();
    mvc.perform(get("/workbench/knowledge-bases/document-limits"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.maxUploadBytes").value(65536));
    org.assertj.core.api.Assertions.assertThat(
            AiKnowledgeBaseController.class
                .getMethod("documentLimits")
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class)
                .value())
        .isEqualTo(
            "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')");
  }

  @Test
  void embeddingSelectorUsesPagedProjectionContractRatherThanLegacyFullCatalog() throws Exception {
    var models = mock(AiModelDefinitionService.class);
    when(models.embeddingModelOptions(any(), any()))
        .thenReturn(
            new PageImpl<>(
                List.of(new AiEmbeddingModelOption("actual-selected", "Actual Embedding")),
                PageRequest.of(26, 20, Sort.by("name")),
                521));
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new AiKnowledgeBaseController(
                    mock(AiKnowledgeBaseService.class),
                    mock(AiKnowledgeDocumentService.class),
                    models))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .build();
    mvc.perform(
            get("/workbench/knowledge-bases/embedding-model-options")
                .param("page", "26")
                .param("size", "20")
                .param("sort", "name,asc")
                .param("name", "like:Actual"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value("actual-selected"))
        .andExpect(jsonPath("$.content[0].name").value("Actual Embedding"))
        .andExpect(jsonPath("$.totalElements").value(521));
    var pageable = ArgumentCaptor.forClass(Pageable.class);
    verify(models)
        .embeddingModelOptions(
            org.mockito.ArgumentMatchers.<Map<String, String>>any(), pageable.capture());
    org.assertj.core.api.Assertions.assertThat(pageable.getValue().getPageNumber()).isEqualTo(26);
    org.assertj.core.api.Assertions.assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
    verify(models, never()).listAvailableModels();
  }

  @Test
  void invalidRequestDoesNotExposeServiceExceptionMessage() throws Exception {
    AiKnowledgeBaseService service = mock(AiKnowledgeBaseService.class);
    doThrow(new IllegalArgumentException("private-vector-store-detail"))
        .when(service)
        .create(any(AiKnowledgeBase.class));
    MockMvc mockMvc =
        MockMvcBuilders.standaloneSetup(
                new AiKnowledgeBaseController(
                    service,
                    mock(AiKnowledgeDocumentService.class),
                    mock(AiModelDefinitionService.class)))
            .build();

    mockMvc
        .perform(
            post("/workbench/knowledge-bases")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("AI_KNOWLEDGE_REQUEST_INVALID"))
        .andExpect(jsonPath("$.errorCode").value("AI_KNOWLEDGE_REQUEST_INVALID"))
        .andExpect(jsonPath("$.messageKey").value("ai.knowledge.error.requestInvalid"))
        .andExpect(content().string(not(containsString("private-vector-store-detail"))));
  }

  @Test
  void typedValidationFailureEmitsStableLocalizedMessageKeyWithoutRawDetails() throws Exception {
    AiKnowledgeBaseService service = mock(AiKnowledgeBaseService.class);
    doThrow(
            org.simplepoint.plugin.ai.knowledge.api.error.AiKnowledgeValidationException
                .embeddingModelRequired())
        .when(service)
        .create(any(AiKnowledgeBase.class));
    MockMvc mockMvc =
        MockMvcBuilders.standaloneSetup(
                new AiKnowledgeBaseController(
                    service,
                    mock(AiKnowledgeDocumentService.class),
                    mock(AiModelDefinitionService.class)))
            .build();

    mockMvc
        .perform(
            post("/workbench/knowledge-bases")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("AI_KNOWLEDGE_EMBEDDING_MODEL_REQUIRED"))
        .andExpect(jsonPath("$.errorCode").value("AI_KNOWLEDGE_EMBEDDING_MODEL_REQUIRED"))
        .andExpect(jsonPath("$.messageKey").value("ai.knowledge.error.embeddingModelRequired"));
  }

  @Test
  void documentDetailChunksUpdateTextAndReindexFailedRoutesWork() throws Exception {
    var documents = mock(AiKnowledgeDocumentService.class);
    var detail =
        new org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeDocumentDetail(
            "doc-1",
            "kb-1",
            "员工手册",
            null,
            "text/plain",
            128L,
            org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeDocumentSourceType.TEXT,
            org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeDocumentStatus.READY,
            2,
            null,
            null,
            null,
            "# 员工手册\n\n内容正文",
            null,
            null);
    when(documents.detail("kb-1", "doc-1")).thenReturn(detail);
    when(documents.listChunks(org.mockito.ArgumentMatchers.eq("kb-1"), org.mockito.ArgumentMatchers.eq("doc-1"), any()))
        .thenReturn(
            new PageImpl<>(
                List.of(
                    new org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeChunkView(
                        "chunk-1", "doc-1", 0, "分块内容", 4, null, null)),
                PageRequest.of(0, 20),
                1));
    var updated = new org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeDocument();
    updated.setId("doc-1");
    updated.setName("员工手册 v2");
    when(documents.updateText(org.mockito.ArgumentMatchers.eq("kb-1"), org.mockito.ArgumentMatchers.eq("doc-1"), any()))
        .thenReturn(updated);
    when(documents.reindexFailed("kb-1")).thenReturn(Map.of("reindexedCount", 2));

    var mvc =
        MockMvcBuilders.standaloneSetup(
                new AiKnowledgeBaseController(
                    mock(AiKnowledgeBaseService.class),
                    documents,
                    mock(AiModelDefinitionService.class)))
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .build();

    mvc.perform(get("/workbench/knowledge-bases/kb-1/documents/doc-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("员工手册"))
        .andExpect(jsonPath("$.extractedText").value("# 员工手册\n\n内容正文"));

    mvc.perform(get("/workbench/knowledge-bases/kb-1/documents/doc-1/chunks").param("page", "0").param("size", "20"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].chunkIndex").value(0))
        .andExpect(jsonPath("$.content[0].content").value("分块内容"));

    mvc.perform(
            put("/workbench/knowledge-bases/kb-1/documents/doc-1/text")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"员工手册 v2\",\"content\":\"新正文\"}"))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.name").value("员工手册 v2"));

    mvc.perform(post("/workbench/knowledge-bases/kb-1/documents/reindex-failed"))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.reindexedCount").value(2));
  }

  @Test
  void evaluateAndProbeEmbeddingEndpointsDelegateToKnowledgeBaseService() throws Exception {
    AiKnowledgeBaseService kbService = mock(AiKnowledgeBaseService.class);
    var evalResult =
        new org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalResult(
            "kb-1",
            "企业制度库",
            1,
            List.of(
                new org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalModeSummary(
                    org.simplepoint.plugin.ai.knowledge.api.model.AiKnowledgeRetrievalMode.HYBRID,
                    1.0,
                    1.0,
                    12.5,
                    1,
                    1,
                    List.of())));
    var probeResult =
        new org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.EmbeddingProbeResult(
            "emb-1", 1536, 42L, "OK", null);
    when(kbService.evaluate(org.mockito.ArgumentMatchers.eq("kb-1"), any())).thenReturn(evalResult);
    when(kbService.probeEmbedding(any())).thenReturn(probeResult);

    MockMvc mockMvc =
        MockMvcBuilders.standaloneSetup(
                new AiKnowledgeBaseController(
                    kbService,
                    mock(AiKnowledgeDocumentService.class),
                    mock(AiModelDefinitionService.class)))
            .build();

    mockMvc
        .perform(
            post("/workbench/knowledge-bases/kb-1/evaluate")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"cases\":[{\"query\":\"差旅标准\",\"expectedKeywords\":[\"600\"]}],"
                        + "\"modes\":[\"HYBRID\"]}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalCases").value(1))
        .andExpect(jsonPath("$.modes[0].recallAtK").value(1.0));

    mockMvc
        .perform(
            post("/workbench/knowledge-bases/probe-embedding")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"embeddingModelId\":\"emb-1\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.dimensions").value(1536))
        .andExpect(jsonPath("$.status").value("OK"));
  }
}
