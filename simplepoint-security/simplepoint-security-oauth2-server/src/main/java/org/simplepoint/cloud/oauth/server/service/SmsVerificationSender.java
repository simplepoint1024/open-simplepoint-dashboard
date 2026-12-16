/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.service;

/**
 * Optional SPI for sending SMS verification codes during registration when phone verification is
 * enabled via system settings. Deployments without an SMS adapter fail closed when phone
 * verification is enforced.
 */
public interface SmsVerificationSender {

  /** Returns whether an outbound SMS provider is currently configured and ready. */
  boolean isConfigured();

  /**
   * Sends a 6-digit registration verification code to the target phone number.
   *
   * @param phoneNumber normalized destination phone number
   * @param code 6-digit verification code
   * @param expiresInSeconds code validity window in seconds
   */
  void sendVerificationCode(String phoneNumber, String code, long expiresInSeconds);
}
