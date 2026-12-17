package org.simplepoint.plugin.ai.core.api.service;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationCommand;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.VisionModelSummary;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Transport-neutral remote contract exposing tenant-scoped vision/multimodal model discovery and
 * synchronous image-understanding generation for platform modules.
 */
@RemoteContract(name = "ai.vision", version = "1")
public interface AiVisionPort {

  /**
   * Lists enabled and available vision-capable models visible to the supplied tenant (tenant-owned
   * models plus shared system models; system-only when {@code tenantId} is null or blank).
   *
   * @param tenantId optional tenant id
   * @return deterministically ordered vision model summaries
   */
  @RemoteOperation(idempotent = true)
  List<VisionModelSummary> listVisionModels(@Nullable String tenantId);

  /**
   * Executes a single synchronous vision generation within the caller's tenant boundary.
   *
   * @param command vision generation parameters
   * @return normalized text output and token usage summary
   */
  @RemoteOperation(idempotent = false)
  VisionGenerationResult generateVision(VisionGenerationCommand command);
}
