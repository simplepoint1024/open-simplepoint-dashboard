package org.simplepoint.plugin.ai.knowledge.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import java.util.Set;
import org.simplepoint.core.base.controller.BaseController;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.utils.StringUtil;
import org.simplepoint.plugin.ai.core.api.model.AiEmbeddingModelOption;
import org.simplepoint.plugin.ai.core.api.model.AiModelType;
import org.simplepoint.plugin.ai.core.api.service.AiModelDefinitionService;
import org.simplepoint.plugin.ai.knowledge.api.constants.AiKnowledgePaths;
import org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeBase;
import org.simplepoint.plugin.ai.knowledge.api.entity.AiKnowledgeDocument;
import org.simplepoint.plugin.ai.knowledge.api.error.AiKnowledgeValidationException;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeBaseService;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeDocumentService;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeChunkView;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.EmbeddingProbeRequest;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeEvalModels.RagEvalRequest;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeRetrievalRequest;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeTextDocumentRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Knowledge base configuration, ingestion and retrieval endpoints. */
@RestController
@RequestMapping(AiKnowledgePaths.KNOWLEDGE_BASES)
@Tag(name = "AI知识库", description = "管理知识库、文档索引和混合检索")
public class AiKnowledgeBaseController
    extends BaseController<AiKnowledgeBaseService, AiKnowledgeBase, String> {

  private static final Logger LOG = LoggerFactory.getLogger(AiKnowledgeBaseController.class);

  private static final String REQUEST_INVALID = "AI_KNOWLEDGE_REQUEST_INVALID";

  private static final String REQUEST_INVALID_MESSAGE_KEY = "ai.knowledge.error.requestInvalid";

  private static final String OPERATION_CONFLICT = "AI_KNOWLEDGE_OPERATION_CONFLICT";

  private static final String OPERATION_CONFLICT_MESSAGE_KEY =
      "ai.knowledge.error.operationConflict";

  private final AiKnowledgeDocumentService documentService;

  private final AiModelDefinitionService modelService;

  /** Creates the controller. */
  public AiKnowledgeBaseController(
      final AiKnowledgeBaseService service,
      final AiKnowledgeDocumentService documentService,
      final AiModelDefinitionService modelService) {
    super(service);
    this.documentService = documentService;
    this.modelService = modelService;
  }

  /** Lists embedding models visible to the current knowledge-base scope. */
  @GetMapping("/embedding-models")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.view')")
  @Operation(summary = "查询知识库可用的 Embedding 模型")
  public Response<?> embeddingModels() {
    return ok(
        modelService.listAvailableModels().stream()
            .filter(model -> model.getModelType() == AiModelType.EMBEDDING)
            .toList());
  }

  /** Selector pages and selected-ID hydration share the same server-owned scope. */
  @GetMapping("/embedding-model-options")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.view')")
  @Operation(summary = "分页查询知识库可用的 Embedding 模型选项")
  public Response<Page<AiEmbeddingModelOption>> embeddingModelOptions(
      @RequestParam final Map<String, String> attributes, final Pageable pageable) {
    return Response.limit(
        modelService.embeddingModelOptions(attributes, pageable), AiEmbeddingModelOption.class);
  }

  /** Advertises the configured upload bound, not a second hard-coded UI limit. */
  @GetMapping("/document-limits")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')")
  @Operation(summary = "查询知识库文档上传限制")
  public Response<?> documentLimits() {
    return ok(documentService.ingestionLimits());
  }

  /** Pages knowledge bases in the current ownership scope. */
  @GetMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.view')")
  @Operation(summary = "分页查询知识库")
  public Response<Page<AiKnowledgeBase>> limit(
      @RequestParam final Map<String, String> attributes, final Pageable pageable) {
    return limit(service.limit(attributes, pageable), AiKnowledgeBase.class);
  }

  /** Creates a knowledge base. */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.create')")
  @Operation(summary = "新增知识库")
  public Response<?> add(@RequestBody final AiKnowledgeBase data) {
    return invoke(() -> service.create(data));
  }

  /** Updates a knowledge base. */
  @PutMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.edit')")
  @Operation(summary = "修改知识库")
  public Response<?> modify(@RequestBody final AiKnowledgeBase data) {
    return invoke(() -> service.modifyById(data));
  }

  /** Deletes knowledge bases and their document chunks. */
  @DeleteMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.delete')")
  @Operation(summary = "删除知识库")
  public Response<?> remove(@RequestParam("ids") final String ids) {
    return invoke(
        () -> {
          Set<String> idSet = StringUtil.stringToSet(ids);
          service.removeByIds(idSet);
          return idSet;
        });
  }

  /** Pages source documents. */
  @GetMapping("/{knowledgeBaseId}/documents/schema")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')")
  public Response<Map<String, Object>> documentSchema(
      @PathVariable("knowledgeBaseId") String knowledgeBaseId) {
    return Response.okay(documentService.querySchema(knowledgeBaseId));
  }

  /** Queries documents inside the authorized knowledge base and scope. */
  @GetMapping("/{knowledgeBaseId}/documents")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')")
  @Operation(summary = "分页查询知识库文档")
  public Response<Page<AiKnowledgeDocument>> documents(
      @PathVariable("knowledgeBaseId") final String knowledgeBaseId,
      @RequestParam final Map<String, String> attributes,
      final Pageable pageable) {
    return Response.limit(
        documentService.limit(knowledgeBaseId, attributes, pageable), AiKnowledgeDocument.class);
  }

  /** Uploads a common document format and enqueues indexing. */
  @PostMapping(
      value = "/{knowledgeBaseId}/documents/upload",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')")
  @Operation(summary = "上传知识库文档并提交索引任务")
  public Response<?> upload(
      @PathVariable("knowledgeBaseId") final String knowledgeBaseId,
      @RequestParam("file") final MultipartFile file,
      @RequestParam(value = "metadataJson", required = false) final String metadataJson) {
    return accepted(() -> documentService.upload(knowledgeBaseId, file, metadataJson));
  }

  /** Adds plain text and enqueues indexing. */
  @PostMapping("/{knowledgeBaseId}/documents/text")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')")
  @Operation(summary = "新增文本文档并提交索引任务")
  public Response<?> addText(
      @PathVariable("knowledgeBaseId") final String knowledgeBaseId,
      @RequestBody final AiKnowledgeTextDocumentRequest request) {
    return accepted(() -> documentService.addText(knowledgeBaseId, request));
  }

  /** Reads full document detail including extracted text. */
  @GetMapping("/{knowledgeBaseId}/documents/{documentId}")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')")
  @Operation(summary = "查看知识库文档详情与提取文本")
  public Response<?> documentDetail(
      @PathVariable("knowledgeBaseId") final String knowledgeBaseId,
      @PathVariable("documentId") final String documentId) {
    return invoke(() -> documentService.detail(knowledgeBaseId, documentId));
  }

  /** Pages indexed chunks belonging to a document. */
  @GetMapping("/{knowledgeBaseId}/documents/{documentId}/chunks")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')")
  @Operation(summary = "分页查看知识库文档分块")
  public Response<Page<AiKnowledgeChunkView>> documentChunks(
      @PathVariable("knowledgeBaseId") final String knowledgeBaseId,
      @PathVariable("documentId") final String documentId,
      final Pageable pageable) {
    return Response.limit(
        documentService.listChunks(knowledgeBaseId, documentId, pageable),
        AiKnowledgeChunkView.class);
  }

  /** Updates a text/markdown document and enqueues reindexing. */
  @PutMapping("/{knowledgeBaseId}/documents/{documentId}/text")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')")
  @Operation(summary = "编辑文本文档并提交重建索引任务")
  public Response<?> updateText(
      @PathVariable("knowledgeBaseId") final String knowledgeBaseId,
      @PathVariable("documentId") final String documentId,
      @RequestBody final AiKnowledgeTextDocumentRequest request) {
    return accepted(() -> documentService.updateText(knowledgeBaseId, documentId, request));
  }

  /** Enqueues a new index generation for one document. */
  @PostMapping("/{knowledgeBaseId}/documents/{documentId}/reindex")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')")
  @Operation(summary = "提交知识库文档重新索引任务")
  public Response<?> reindex(
      @PathVariable("knowledgeBaseId") final String knowledgeBaseId,
      @PathVariable("documentId") final String documentId) {
    return accepted(() -> documentService.reindex(knowledgeBaseId, documentId));
  }

  /** Enqueues reindexing for all failed documents in the knowledge base. */
  @PostMapping("/{knowledgeBaseId}/documents/reindex-failed")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')")
  @Operation(summary = "批量重试知识库中失败文档的索引任务")
  public Response<?> reindexFailed(
      @PathVariable("knowledgeBaseId") final String knowledgeBaseId) {
    return accepted(() -> documentService.reindexFailed(knowledgeBaseId));
  }

  /** Deletes source documents and their chunks. */
  @DeleteMapping("/{knowledgeBaseId}/documents")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.documents')")
  @Operation(summary = "删除知识库文档")
  public Response<?> removeDocuments(
      @PathVariable("knowledgeBaseId") final String knowledgeBaseId,
      @RequestParam("ids") final String ids) {
    return invoke(
        () -> {
          Set<String> idSet = StringUtil.stringToSet(ids);
          documentService.remove(knowledgeBaseId, idSet);
          return idSet;
        });
  }

  /** Retrieves ranked chunks with vector, keyword or hybrid search. */
  @PostMapping("/{knowledgeBaseId}/retrieve")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.retrieve')")
  @Operation(summary = "检索知识库")
  public Response<?> retrieve(
      @PathVariable("knowledgeBaseId") final String knowledgeBaseId,
      @RequestBody final AiKnowledgeRetrievalRequest request) {
    return invoke(() -> service.retrieve(knowledgeBaseId, request));
  }

  /** Runs a bounded batch Recall@K and MRR evaluation across retrieval modes. */
  @PostMapping("/{knowledgeBaseId}/evaluate")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.retrieve')")
  @Operation(summary = "批量评测知识库 RAG 召回率 (Recall@K / MRR)")
  public Response<?> evaluate(
      @PathVariable("knowledgeBaseId") final String knowledgeBaseId,
      @RequestBody final RagEvalRequest request) {
    return invoke(() -> service.evaluate(knowledgeBaseId, request));
  }

  /** Probes an accessible embedding model to auto-detect its live vector dimensions and latency. */
  @PostMapping("/probe-embedding")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.knowledge-bases.view')"
          + " or hasAuthority('ai.workbench.knowledge-bases.create')"
          + " or hasAuthority('ai.workbench.knowledge-bases.edit')")
  @Operation(summary = "自动探测 Embedding 模型输出维度与耗时")
  public Response<?> probeEmbedding(@RequestBody final EmbeddingProbeRequest request) {
    return invoke(() -> service.probeEmbedding(request));
  }

  private Response<?> invoke(final java.util.function.Supplier<?> operation) {
    try {
      return ok(operation.get());
    } catch (AiKnowledgeValidationException ex) {
      return rejected(ex, ex.getErrorCode(), ex.getMessageKey(), ex.isConflict());
    } catch (IllegalArgumentException ex) {
      return rejected(ex, REQUEST_INVALID, REQUEST_INVALID_MESSAGE_KEY, false);
    } catch (IllegalStateException ex) {
      return rejected(ex, OPERATION_CONFLICT, OPERATION_CONFLICT_MESSAGE_KEY, true);
    }
  }

  private Response<?> accepted(final java.util.function.Supplier<?> operation) {
    try {
      return Response.of(ResponseEntity.accepted().body(operation.get()));
    } catch (AiKnowledgeValidationException ex) {
      return rejected(ex, ex.getErrorCode(), ex.getMessageKey(), ex.isConflict());
    } catch (IllegalArgumentException ex) {
      return rejected(ex, REQUEST_INVALID, REQUEST_INVALID_MESSAGE_KEY, false);
    } catch (IllegalStateException ex) {
      return rejected(ex, OPERATION_CONFLICT, OPERATION_CONFLICT_MESSAGE_KEY, true);
    }
  }

  private Response<?> rejected(
      final RuntimeException exception,
      final String errorCode,
      final String messageKey,
      final boolean conflict) {
    LOG.warn("Knowledge API request rejected with {}", errorCode, exception);
    ResponseEntity.BodyBuilder response =
        conflict ? ResponseEntity.status(409) : ResponseEntity.badRequest();
    return Response.of(
        response
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                Map.of(
                    "code",
                    errorCode,
                    "errorCode",
                    errorCode,
                    "messageKey",
                    messageKey)));
  }
}
