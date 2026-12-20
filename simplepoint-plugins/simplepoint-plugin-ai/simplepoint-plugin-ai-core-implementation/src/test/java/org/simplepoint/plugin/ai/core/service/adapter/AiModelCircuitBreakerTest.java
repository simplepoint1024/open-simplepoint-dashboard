package org.simplepoint.plugin.ai.core.service.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.plugin.ai.core.api.entity.AiInvocationRecord;
import org.simplepoint.plugin.ai.core.api.entity.AiModelDefinition;
import org.simplepoint.plugin.ai.core.api.entity.AiProviderDefinition;
import org.simplepoint.plugin.ai.core.api.exception.AiProviderRequestException;
import org.simplepoint.plugin.ai.core.api.model.AiModelType;
import org.simplepoint.plugin.ai.core.api.model.AiProviderType;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.properties.AiProperties;
import org.simplepoint.plugin.ai.core.api.repository.AiInvocationRecordRepository;
import org.simplepoint.plugin.ai.core.api.repository.AiModelDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.repository.AiProviderDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.ModelCircuitState;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ContentBlock;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ContentType;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.EventType;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationEvent;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationRequest;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.Message;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.MessageRole;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.TokenUsage;
import org.simplepoint.plugin.ai.core.service.security.AiCredentialCipher;
import org.simplepoint.plugin.ai.core.service.support.AiModelBillingCalculator;
import org.simplepoint.plugin.ai.core.service.support.AiModelCircuitBreaker;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy;
import org.simplepoint.plugin.ai.core.service.support.AiScopeAccessPolicy.ScopeAssignment;

/** Tests for {@link AiModelCircuitBreaker} and multi-provider fallback routing. */
class AiModelCircuitBreakerTest {

  @Test
  void circuitTripsOpenAtThresholdThenTransitionsToHalfOpenAndRecovers() {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-20T00:00:00Z"));
    final AiModelCircuitBreaker breaker = new AiModelCircuitBreaker(clock);

    AiModelDefinition model = model("m-primary", "gpt-4o", "p-1", AiResourceScope.SYSTEM, null);
    model.setCircuitErrorThreshold(2);
    model.setCircuitOpenSeconds(30);
    model.setLatencyThresholdMs(500);

    assertTrue(breaker.isCallPermitted(model));
    assertEquals(ModelCircuitState.CLOSED, breaker.snapshot(model, "OpenAI").state());

    // Slow call recorded without tripping OPEN.
    breaker.recordSuccess(model, 800L);
    var slowSnap = breaker.snapshot(model, "OpenAI");
    assertEquals(1L, slowSnap.slowCallCount());
    assertEquals("DEGRADED", slowSnap.healthStatus());

    // First failure keeps CLOSED.
    breaker.recordFailure(model, new AiProviderRequestException(503, "upstream down"));
    assertTrue(breaker.isCallPermitted(model));
    assertEquals(1, breaker.snapshot(model, "OpenAI").consecutiveFailures());

    // Second failure trips OPEN for 30s.
    breaker.recordFailure(model, new AiProviderRequestException(429, "rate limited"));
    assertFalse(breaker.isCallPermitted(model));
    var openSnap = breaker.snapshot(model, "OpenAI");
    assertEquals(ModelCircuitState.OPEN, openSnap.state());
    assertEquals("OPEN", openSnap.healthStatus());
    assertEquals(Instant.parse("2026-12-20T00:00:30Z"), openSnap.openUntil());

    // Advance 31s -> transitions to HALF_OPEN and permits probe.
    clock.advanceSeconds(31);
    assertEquals(ModelCircuitState.HALF_OPEN, breaker.snapshot(model, "OpenAI").state());
    assertTrue(breaker.isCallPermitted(model));

    // Probe failure immediately re-opens circuit.
    breaker.recordFailure(model, new AiProviderRequestException(502, "still failing"));
    assertFalse(breaker.isCallPermitted(model));

    // Advance again and probe succeeds -> CLOSED and consecutive failures reset.
    clock.advanceSeconds(31);
    assertTrue(breaker.isCallPermitted(model));
    breaker.recordSuccess(model, 120L);
    var recovered = breaker.snapshot(model, "OpenAI");
    assertEquals(ModelCircuitState.CLOSED, recovered.state());
    assertEquals(0, recovered.consecutiveFailures());
    assertEquals(2L, recovered.totalSuccesses());

    // Eligibility matrix checks.
    assertTrue(breaker.isFallbackEligible(new AiProviderRequestException(500, "err")));
    assertTrue(breaker.isFallbackEligible(new AiProviderRequestException(429, "limit")));
    assertTrue(
        breaker.isFallbackEligible(
            new IllegalStateException("timed out", new HttpTimeoutException("t"))));
    assertFalse(breaker.isFallbackEligible(new AiProviderRequestException(400, "bad req")));
    assertFalse(breaker.isFallbackEligible(new IllegalArgumentException("bad")));
    assertFalse(breaker.isFallbackEligible(new CancellationException("cancelled")));
  }

  @Test
  void generationServiceFallsBackOnFailureAndBypassesOpenPrimaryAndRecoversHalfOpen() {
    MutableClock clock = new MutableClock(Instant.parse("2026-12-20T01:00:00Z"));
    final AiModelCircuitBreaker breaker = new AiModelCircuitBreaker(clock);

    AiModelDefinition primary =
        model("m-primary", "primary-gpt", "p-1", AiResourceScope.TENANT, "tenant-a");
    primary.setFallbackModelIdsJson("[\"m-foreign\",\"m-secondary\"]");
    primary.setCircuitErrorThreshold(2);
    primary.setCircuitOpenSeconds(30);

    AiModelDefinition foreignFallback =
        model("m-foreign", "foreign-model", "p-foreign", AiResourceScope.TENANT, "tenant-b");
    AiModelDefinition secondary =
        model("m-secondary", "backup-claude", "p-2", AiResourceScope.SYSTEM, null);

    AiProviderDefinition p1 =
        provider("p-1", AiProviderType.OPENAI, AiResourceScope.TENANT, "tenant-a");
    AiProviderDefinition foreignProvider =
        provider("p-foreign", AiProviderType.OPENAI, AiResourceScope.TENANT, "tenant-b");
    AiProviderDefinition p2 =
        provider("p-2", AiProviderType.ANTHROPIC, AiResourceScope.SYSTEM, null);

    AiModelDefinitionRepository modelRepo = mock(AiModelDefinitionRepository.class);
    when(modelRepo.findActiveById("m-primary")).thenReturn(Optional.of(primary));
    when(modelRepo.findActiveById("m-foreign")).thenReturn(Optional.of(foreignFallback));
    when(modelRepo.findActiveById("m-secondary")).thenReturn(Optional.of(secondary));

    AiProviderDefinitionRepository providerRepo = mock(AiProviderDefinitionRepository.class);
    when(providerRepo.findActiveById("p-1")).thenReturn(Optional.of(p1));
    when(providerRepo.findActiveById("p-foreign")).thenReturn(Optional.of(foreignProvider));
    when(providerRepo.findActiveById("p-2")).thenReturn(Optional.of(p2));

    AiCredentialCipher cipher = mock(AiCredentialCipher.class);
    when(cipher.decrypt(any())).thenReturn("test-api-key");

    AiScopeAccessPolicy policy = mock(AiScopeAccessPolicy.class);
    when(policy.currentManagementScope())
        .thenReturn(new ScopeAssignment(AiResourceScope.TENANT, "tenant-a"));
    when(policy.canUseResource(AiResourceScope.TENANT, "tenant-a")).thenReturn(true);
    when(policy.canUseResource(AiResourceScope.TENANT, "tenant-b")).thenReturn(false);
    when(policy.canUseResource(AiResourceScope.SYSTEM, null)).thenReturn(true);

    AtomicInteger primaryCalls = new AtomicInteger();
    AtomicReference<Boolean> primaryShouldFail = new AtomicReference<>(true);
    AiGenerationAdapter primaryAdapter =
        new StubAdapter(
            AiProviderType.OPENAI,
            inv -> {
              primaryCalls.incrementAndGet();
              if (Boolean.TRUE.equals(primaryShouldFail.get())) {
                throw new AiProviderRequestException(503, "primary overloaded");
              }
              return okResult(inv, "from-primary");
            },
            (inv, consumer) -> {
              primaryCalls.incrementAndGet();
              throw new AiProviderRequestException(503, "primary stream down");
            });

    AtomicInteger secondaryCalls = new AtomicInteger();
    AiGenerationAdapter secondaryAdapter =
        new StubAdapter(
            AiProviderType.ANTHROPIC,
            inv -> {
              secondaryCalls.incrementAndGet();
              return okResult(inv, "from-secondary");
            },
            (inv, consumer) -> {
              secondaryCalls.incrementAndGet();
              GenerationResult res = okResult(inv, "stream-from-secondary");
              consumer.accept(
                  new GenerationEvent(
                      inv.invocationId(),
                      1,
                      EventType.TEXT_DELTA,
                      "stream-from-secondary",
                      null,
                      null,
                      null,
                      null,
                      null,
                      null,
                      null));
              consumer.accept(
                  new GenerationEvent(
                      inv.invocationId(),
                      2,
                      EventType.COMPLETED,
                      null,
                      null,
                      null,
                      null,
                      res.usage(),
                      res,
                      null,
                      null));
            });

    AiInvocationRecordRepository invocationRepo = mock(AiInvocationRecordRepository.class);
    when(invocationRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
    AiInvocationLedger ledger =
        new AiInvocationLedger(invocationRepo, policy, new AiModelBillingCalculator());

    ProviderNeutralGenerationService service =
        new ProviderNeutralGenerationService(
            modelRepo,
            providerRepo,
            cipher,
            policy,
            new AiGenerationAdapterRegistry(List.of(primaryAdapter, secondaryAdapter)),
            new AiProperties(),
            ledger,
            breaker);

    GenerationRequest req =
        new GenerationRequest(
            "m-primary",
            "sys",
            List.of(
                new Message(
                    MessageRole.USER,
                    List.of(new ContentBlock(ContentType.TEXT, "hi", null, null, null, null, null)))),
            128,
            0.2,
            null,
            List.of(),
            null);

    // Call 1: primary fails (1/2) -> foreign skipped -> secondary succeeds with fallbackUsed=true!
    GenerationResult r1 = service.generate(req);
    assertEquals("m-secondary", r1.modelDefinitionId());
    assertEquals("from-secondary", r1.output().getFirst().text());
    assertEquals(1, primaryCalls.get());
    assertEquals(1, secondaryCalls.get());

    // Call 2: primary fails (2/2 -> OPEN) -> secondary succeeds!
    GenerationResult r2 = service.generate(req);
    assertEquals("m-secondary", r2.modelDefinitionId());
    assertEquals(2, primaryCalls.get());
    assertEquals(2, secondaryCalls.get());
    assertEquals(ModelCircuitState.OPEN, breaker.snapshot(primary, "P1").state());

    // Call 3: primary is OPEN -> bypassed immediately without touching primary adapter!
    GenerationResult r3 = service.generate(req);
    assertEquals("m-secondary", r3.modelDefinitionId());
    assertEquals(2, primaryCalls.get());
    assertEquals(3, secondaryCalls.get());

    // Stream call while primary is OPEN -> streams seamlessly from secondary!
    List<GenerationEvent> streamEvents = new ArrayList<>();
    service.prepareStream(req).consume(streamEvents::add);
    assertTrue(
        streamEvents.stream()
            .anyMatch(
                e ->
                    e.type() == EventType.TEXT_DELTA
                        && "stream-from-secondary".equals(e.textDelta())));
    assertEquals(2, primaryCalls.get());
    assertEquals(4, secondaryCalls.get());

    // Advance clock past open window & restore primary -> HALF_OPEN probe recovers to CLOSED!
    clock.advanceSeconds(31);
    primaryShouldFail.set(false);
    GenerationResult r4 = service.generate(req);
    assertEquals("m-primary", r4.modelDefinitionId());
    assertEquals("from-primary", r4.output().getFirst().text());
    assertEquals(3, primaryCalls.get());
    assertEquals(ModelCircuitState.CLOSED, breaker.snapshot(primary, "P1").state());

    // Verify invocation audit recorded fallbackUsed=true and requestedModelDefinitionId="m-primary".
    ArgumentCaptor<AiInvocationRecord> savedCaptor =
        ArgumentCaptor.forClass(AiInvocationRecord.class);
    verify(invocationRepo, times(14)).save(savedCaptor.capture());
    assertTrue(
        savedCaptor.getAllValues().stream()
            .anyMatch(
                rec ->
                    "m-secondary".equals(rec.getModelDefinitionId())
                        && Boolean.TRUE.equals(rec.getFallbackUsed())
                        && "m-primary".equals(rec.getRequestedModelDefinitionId())));
  }

  @Test
  void validationAndResetBehaveSafely() {
    final AiModelCircuitBreaker breaker = new AiModelCircuitBreaker();
    assertThrows(
        IllegalArgumentException.class,
        () -> AiModelCircuitBreaker.serializeFallbackModelIds(List.of("m-1"), "m-1"));
    assertThrows(
        IllegalArgumentException.class,
        () -> AiModelCircuitBreaker.validateThresholds(0, 30, 1000));
    assertThrows(
        IllegalArgumentException.class,
        () -> AiModelCircuitBreaker.validateThresholds(3, 1, 1000));
    assertThrows(
        IllegalArgumentException.class,
        () -> AiModelCircuitBreaker.validateThresholds(3, 30, 50));

    AiModelDefinition model = model("m-only", "only", "p-1", AiResourceScope.SYSTEM, null);
    model.setCircuitErrorThreshold(1);
    model.setCircuitOpenSeconds(60);
    breaker.recordFailure(model, new AiProviderRequestException(500, "boom"));
    assertFalse(breaker.isCallPermitted(model));
    breaker.reset("m-only");
    assertTrue(breaker.isCallPermitted(model));
    assertNotNull(breaker.snapshot(model, "P1"));
    verify(mock(AiModelDefinitionRepository.class), never()).save(any());
  }

  private static AiModelDefinition model(
      final String id,
      final String modelId,
      final String providerId,
      final AiResourceScope scope,
      final String tenantId) {
    AiModelDefinition m = new AiModelDefinition();
    m.setId(id);
    m.setModelId(modelId);
    m.setDisplayName(modelId);
    m.setProviderId(providerId);
    m.setModelType(AiModelType.LLM);
    m.setScopeType(scope);
    m.setTenantId(tenantId);
    m.setEnabled(true);
    m.setAvailable(true);
    return m;
  }

  private static AiProviderDefinition provider(
      final String id,
      final AiProviderType type,
      final AiResourceScope scope,
      final String tenantId) {
    AiProviderDefinition p = new AiProviderDefinition();
    p.setId(id);
    p.setName(id);
    p.setProviderType(type);
    p.setScopeType(scope);
    p.setTenantId(tenantId);
    p.setEnabled(true);
    p.setCredentialCiphertext("enc");
    return p;
  }

  private static GenerationResult okResult(final AiRuntimeInvocation inv, final String text) {
    return new GenerationResult(
        inv.invocationId(),
        inv.model().getId(),
        inv.model().getModelId(),
        "req-1",
        List.of(new ContentBlock(ContentType.TEXT, text, null, null, null, null, null)),
        "stop",
        new TokenUsage(10, 5, 15, 0),
        50L,
        Instant.now());
  }

  private static final class MutableClock extends Clock {
    private Instant current;

    private MutableClock(final Instant initial) {
      this.current = initial;
    }

    private void advanceSeconds(final long seconds) {
      this.current = this.current.plusSeconds(seconds);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(final ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current;
    }
  }

  private static final class StubAdapter implements AiGenerationAdapter {
    private final AiProviderType type;
    private final Function<AiRuntimeInvocation, GenerationResult> generator;
    private final BiConsumer<AiRuntimeInvocation, Consumer<GenerationEvent>> streamer;

    private StubAdapter(
        final AiProviderType type,
        final Function<AiRuntimeInvocation, GenerationResult> generator,
        final BiConsumer<AiRuntimeInvocation, Consumer<GenerationEvent>> streamer) {
      this.type = type;
      this.generator = generator;
      this.streamer = streamer;
    }

    @Override
    public boolean supports(final AiProviderType providerType) {
      return this.type == providerType;
    }

    @Override
    public GenerationResult generate(final AiRuntimeInvocation invocation) {
      return generator.apply(invocation);
    }

    @Override
    public void stream(
        final AiRuntimeInvocation invocation,
        final Consumer<GenerationEvent> consumer,
        final AiStreamCancellation cancellation) {
      streamer.accept(invocation, consumer);
    }
  }
}
