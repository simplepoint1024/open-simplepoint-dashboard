/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.security.token;

/**
 * Request-scoped ThreadLocal carrier propagating parsed HTTP device metadata and the validated
 * browser session ID from servlet security filters into domain/REST modules without coupling them
 * directly to Servlet APIs.
 */
public final class CurrentDeviceMetadataContext {

  private static final ThreadLocal<DeviceMetadataParser.ParsedDeviceMetadata> HOLDER =
      new ThreadLocal<>();
  private static final ThreadLocal<String> BROWSER_SESSION_ID = new ThreadLocal<>();

  private CurrentDeviceMetadataContext() {}

  /** Sets the current request's parsed device metadata. */
  public static void set(final DeviceMetadataParser.ParsedDeviceMetadata metadata) {
    if (metadata == null) {
      HOLDER.remove();
    } else {
      HOLDER.set(metadata);
    }
  }

  /** Returns the current request's parsed device metadata, or {@code null} when absent. */
  public static DeviceMetadataParser.ParsedDeviceMetadata get() {
    return HOLDER.get();
  }

  /** Sets the validated browser session ID for the current servlet request. */
  public static void setBrowserSessionId(final String sessionId) {
    if (sessionId == null || sessionId.isBlank()) {
      BROWSER_SESSION_ID.remove();
    } else {
      BROWSER_SESSION_ID.set(sessionId);
    }
  }

  /** Returns the validated browser session ID, or {@code null} for stateless Bearer requests. */
  public static String getBrowserSessionId() {
    return BROWSER_SESSION_ID.get();
  }

  /** Clears all ThreadLocal bindings at request completion. */
  public static void clear() {
    HOLDER.remove();
    BROWSER_SESSION_ID.remove();
  }
}
