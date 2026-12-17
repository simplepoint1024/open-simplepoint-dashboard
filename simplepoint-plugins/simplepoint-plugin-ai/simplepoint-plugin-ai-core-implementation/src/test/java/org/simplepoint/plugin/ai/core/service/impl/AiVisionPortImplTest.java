package org.simplepoint.plugin.ai.core.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.plugin.ai.core.api.entity.AiModelDefinition;
import org.simplepoint.plugin.ai.core.api.entity.AiProviderDefinition;
import org.simplepoint.plugin.ai.core.api.model.AiModelType;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.properties.AiProperties;
import org.simplepoint.plugin.ai.core.api.repository.AiModelDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.repository.AiProviderDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.service.AiGenerationService;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ContentBlock;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ContentType;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationRequest;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.TokenUsage;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationCommand;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.VisionModelSummary;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy;

class AiVisionPortImplTest {

  private AiModelDefinitionRepository modelRepository;

  private AiProviderDefinitionRepository providerRepository;

  private AiGenerationService generationService;

  private AiVisionPortImpl visionPort;

  @BeforeEach
  void setUp() {
    modelRepository = mock(AiModelDefinitionRepository.class);
    providerRepository = mock(AiProviderDefinitionRepository.class);
    generationService = mock(AiGenerationService.class);
    AiScopeAccessPolicy scopeAccessPolicy = new AiScopeAccessPolicy(new AiProperties());
    visionPort =
        new AiVisionPortImpl(
            modelRepository, providerRepository, scopeAccessPolicy, generationService);
  }

  @Test
  void listsAndPrioritizesMultimodalTenantThenSystemThenLlmAndFiltersForeignOrDisabledModels() {
    AiProviderDefinition sysProvider = provider("p-sys", "Platform AI", AiResourceScope.SYSTEM, null, true);
    AiProviderDefinition tenantProvider = provider("p-ta", "Tenant A AI", AiResourceScope.TENANT, "tenant-a", true);
    AiProviderDefinition foreignProvider = provider("p-tb", "Tenant B AI", AiResourceScope.TENANT, "tenant-b", true);
    AiProviderDefinition disabledProvider = provider("p-off", "Disabled", AiResourceScope.SYSTEM, null, false);

    when(providerRepository.findActiveById("p-sys")).thenReturn(Optional.of(sysProvider));
    when(providerRepository.findActiveById("p-ta")).thenReturn(Optional.of(tenantProvider));
    when(providerRepository.findActiveById("p-tb")).thenReturn(Optional.of(foreignProvider));
    when(providerRepository.findActiveById("p-off")).thenReturn(Optional.of(disabledProvider));

    AiModelDefinition sysLlm = model("m-sys-llm", "p-sys", "gpt-4o-mini", AiModelType.LLM, AiResourceScope.SYSTEM, null, true, true);
    AiModelDefinition sysMm = model("m-sys-mm", "p-sys", "gpt-4o", AiModelType.MULTIMODAL, AiResourceScope.SYSTEM, null, true, true);
    AiModelDefinition taMm = model("m-ta-mm", "p-ta", "qwen-vl-max", AiModelType.MULTIMODAL, AiResourceScope.TENANT, "tenant-a", true, true);
    AiModelDefinition tbMm = model("m-tb-mm", "p-tb", "foreign-vl", AiModelType.MULTIMODAL, AiResourceScope.TENANT, "tenant-b", true, true);
    AiModelDefinition embed = model("m-embed", "p-sys", "text-embedding-3", AiModelType.EMBEDDING, AiResourceScope.SYSTEM, null, true, true);
    AiModelDefinition disabledProvModel = model("m-off", "p-off", "offline-vl", AiModelType.MULTIMODAL, AiResourceScope.SYSTEM, null, true, true);

    when(modelRepository.findAllAvailableForTenant("tenant-a"))
        .thenReturn(List.of(sysLlm, sysMm, taMm, tbMm, embed, disabledProvModel));

    List<VisionModelSummary> models = visionPort.listVisionModels("tenant-a");

    assertEquals(3, models.size());
    assertEquals("m-ta-mm", models.get(0).modelDefinitionId());
    assertTrue(models.get(0).multimodal());
    assertEquals("TENANT", models.get(0).scopeType());
    assertEquals("m-sys-mm", models.get(1).modelDefinitionId());
    assertTrue(models.get(1).multimodal());
    assertEquals("SYSTEM", models.get(1).scopeType());
    assertEquals("m-sys-llm", models.get(2).modelDefinitionId());
    assertFalse(models.get(2).multimodal());
  }

  @Test
  void rejectsCrossTenantExplicitModelAccess() {
    AiModelDefinition foreignModel =
        model("m-tb", "p-tb", "secret-vl", AiModelType.MULTIMODAL, AiResourceScope.TENANT, "tenant-b", true, true);
    when(modelRepository.findActiveById("m-tb")).thenReturn(Optional.of(foreignModel));

    VisionGenerationCommand command =
        new VisionGenerationCommand(
            "tenant-a",
            "m-tb",
            "Extract invoice",
            "Parse fields",
            "data:image/png;base64,iVBORw0KGgo=",
            "image/png",
            1024,
            0.0);

    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> visionPort.generateVision(command));
    assertTrue(ex.getMessage().contains("无权访问"));
    verifyNoInteractions(generationService);
  }

  @Test
  void autoPicksTenantMultimodalModelAndDelegatesToScopedGeneration() {
    AiProviderDefinition tenantProvider = provider("p-ta", "Tenant A AI", AiResourceScope.TENANT, "tenant-a", true);
    AiModelDefinition taMm =
        model("m-ta-mm", "p-ta", "qwen-vl-max", AiModelType.MULTIMODAL, AiResourceScope.TENANT, "tenant-a", true, true);
    when(modelRepository.findAllAvailableForTenant("tenant-a")).thenReturn(List.of(taMm));
    when(providerRepository.findActiveById("p-ta")).thenReturn(Optional.of(tenantProvider));

    Instant doneAt = Instant.parse("2026-12-17T08:30:00Z");
    when(generationService.generateForScope(eq(AiResourceScope.TENANT), eq("tenant-a"), any()))
        .thenReturn(
            new GenerationResult(
                "inv-1",
                "m-ta-mm",
                "qwen-vl-max",
                "req-1",
                List.of(new ContentBlock(ContentType.TEXT, "{\"invoiceNumber\":\"12345678\"}", null, null, null, null, null)),
                "stop",
                new TokenUsage(100, 40, 140, null),
                320L,
                doneAt));

    VisionGenerationResult result =
        visionPort.generateVision(
            new VisionGenerationCommand(
                "tenant-a",
                null,
                "You are an OCR assistant",
                "Extract VAT invoice JSON",
                "data:image/png;base64,iVBORw0KGgo=",
                "image/png",
                1500,
                0.0));

    assertEquals("inv-1", result.invocationId());
    assertEquals("m-ta-mm", result.modelDefinitionId());
    assertEquals("qwen-vl-max", result.modelId());
    assertEquals("{\"invoiceNumber\":\"12345678\"}", result.content());
    assertEquals(140, result.totalTokens());
    assertEquals(320L, result.durationMillis());

    ArgumentCaptor<GenerationRequest> captor = ArgumentCaptor.forClass(GenerationRequest.class);
    verify(generationService)
        .generateForScope(eq(AiResourceScope.TENANT), eq("tenant-a"), captor.capture());
    GenerationRequest sent = captor.getValue();
    assertEquals("m-ta-mm", sent.modelDefinitionId());
    assertEquals(1500, sent.maxOutputTokens());
    assertEquals(2, sent.messages().getFirst().content().size());
    assertEquals(ContentType.IMAGE_URL, sent.messages().getFirst().content().get(1).type());
  }

  @Test
  void throwsIllegalStateWhenNoVisionModelAvailable() {
    when(modelRepository.findAllAvailableForTenant("tenant-empty")).thenReturn(List.of());

    VisionGenerationCommand command =
        new VisionGenerationCommand(
            "tenant-empty",
            null,
            null,
            "Extract invoice",
            "data:image/png;base64,iVBORw0KGgo=",
            "image/png",
            null,
            null);

    assertThrows(IllegalStateException.class, () -> visionPort.generateVision(command));
    verifyNoInteractions(generationService);
  }

  @Test
  void resolvesExplicitModelIdFallbackWithinAuthorizedTenantAndRejectsForeignModelId() {
    AiProviderDefinition tenantProvider =
        provider("p-ta", "Tenant A AI", AiResourceScope.TENANT, "tenant-a", true);
    AiProviderDefinition foreignProvider =
        provider("p-tb", "Tenant B AI", AiResourceScope.TENANT, "tenant-b", true);
    AiModelDefinition taMm =
        model(
            "m-ta-mm",
            "p-ta",
            "qwen-vl-max",
            AiModelType.MULTIMODAL,
            AiResourceScope.TENANT,
            "tenant-a",
            true,
            true);
    AiModelDefinition tbMm =
        model(
            "m-tb-mm",
            "p-tb",
            "foreign-vl-secret",
            AiModelType.MULTIMODAL,
            AiResourceScope.TENANT,
            "tenant-b",
            true,
            true);

    when(modelRepository.findActiveById("qwen-vl-max")).thenReturn(Optional.empty());
    when(modelRepository.findActiveById("foreign-vl-secret")).thenReturn(Optional.empty());
    when(modelRepository.findAllAvailableForTenant("tenant-a")).thenReturn(List.of(taMm, tbMm));
    when(providerRepository.findActiveById("p-ta")).thenReturn(Optional.of(tenantProvider));
    when(providerRepository.findActiveById("p-tb")).thenReturn(Optional.of(foreignProvider));

    Instant doneAt = Instant.parse("2026-12-17T08:30:00Z");
    when(generationService.generateForScope(eq(AiResourceScope.TENANT), eq("tenant-a"), any()))
        .thenReturn(
            new GenerationResult(
                "inv-2",
                "m-ta-mm",
                "qwen-vl-max",
                "req-2",
                List.of(new ContentBlock(ContentType.TEXT, "{}", null, null, null, null, null)),
                "stop",
                new TokenUsage(10, 5, 15, null),
                120L,
                doneAt));

    VisionGenerationResult resolved =
        visionPort.generateVision(
            new VisionGenerationCommand(
                "tenant-a",
                "qwen-vl-max",
                "sys",
                "user",
                "data:image/png;base64,iVBORw0KGgo=",
                "image/png",
                512,
                0.0));
    assertEquals("m-ta-mm", resolved.modelDefinitionId());
    ArgumentCaptor<GenerationRequest> captor = ArgumentCaptor.forClass(GenerationRequest.class);
    verify(generationService)
        .generateForScope(eq(AiResourceScope.TENANT), eq("tenant-a"), captor.capture());
    assertEquals("m-ta-mm", captor.getValue().modelDefinitionId());

    // Foreign tenant's modelId is filtered out by listVisionModels and rejected!
    assertThrows(
        IllegalArgumentException.class,
        () ->
            visionPort.generateVision(
                new VisionGenerationCommand(
                    "tenant-a",
                    "foreign-vl-secret",
                    "sys",
                    "user",
                    "data:image/png;base64,iVBORw0KGgo=",
                    "image/png",
                    512,
                    0.0)));
  }

  private static AiProviderDefinition provider(
      final String id,
      final String name,
      final AiResourceScope scope,
      final String tenantId,
      final boolean enabled
  ) {
    AiProviderDefinition provider = new AiProviderDefinition();
    provider.setId(id);
    provider.setName(name);
    provider.setScopeType(scope);
    provider.setTenantId(tenantId);
    provider.setEnabled(enabled);
    return provider;
  }

  private static AiModelDefinition model(
      final String id,
      final String providerId,
      final String modelId,
      final AiModelType type,
      final AiResourceScope scope,
      final String tenantId,
      final boolean enabled,
      final boolean available
  ) {
    AiModelDefinition model = new AiModelDefinition();
    model.setId(id);
    model.setProviderId(providerId);
    model.setModelId(modelId);
    model.setDisplayName(modelId);
    model.setModelType(type);
    model.setScopeType(scope);
    model.setTenantId(tenantId);
    model.setEnabled(enabled);
    model.setAvailable(available);
    return model;
  }
}
