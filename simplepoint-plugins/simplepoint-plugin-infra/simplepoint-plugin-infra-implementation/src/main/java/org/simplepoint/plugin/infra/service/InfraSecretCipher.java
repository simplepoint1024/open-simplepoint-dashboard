package org.simplepoint.plugin.infra.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Encrypts middleware provider secrets at rest and masks sensitive keys in configuration center
 * payloads prior to returning content to viewers.
 */
@Component
class InfraSecretCipher {

  private static final String PREFIX = "sp-infra-v1:";
  private static final int GCM_IV_BYTES = 12;
  private static final int GCM_TAG_BITS = 128;
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String MASK = "******";

  private static final List<String> SENSITIVE_KEY_TOKENS =
      List.of(
          "password",
          "passwd",
          "secret",
          "token",
          "private-key",
          "private_key",
          "privatekey",
          "access-key",
          "access_key",
          "accesskey",
          "api-key",
          "api_key",
          "apikey",
          "credential",
          "authorization",
          "keystore",
          "truststore");

  private static final Pattern PROP_OR_YAML_LINE =
      Pattern.compile("^(\\s*[A-Za-z0-9_.-]+\\s*[:=]\\s*)(.*)$");
  private static final Pattern JSON_PAIR =
      Pattern.compile("(\"[^\"]+\"\\s*:\\s*\")([^\"]*)(\")");

  private final SecretKeySpec secretKey;

  @Autowired
  InfraSecretCipher(final @Nullable Environment environment) {
    String seed =
        environment == null
            ? "simplepoint-infra-default-key"
            : environment.getProperty(
                "simplepoint.infra.secret-key",
                environment.getProperty(
                    "simplepoint.security.secret-key", "simplepoint-infra-default-key"));
    this.secretKey = new SecretKeySpec(sha256Bytes(seed), "AES");
  }

  InfraSecretCipher(final @Nullable String testSecretSeed) {
    this.secretKey =
        new SecretKeySpec(
            sha256Bytes(testSecretSeed == null ? "test-infra-seed" : testSecretSeed), "AES");
  }

  @Nullable String encrypt(final @Nullable String plaintext) {
    if (plaintext == null || plaintext.isEmpty()) {
      return null;
    }
    try {
      byte[] iv = new byte[GCM_IV_BYTES];
      RANDOM.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
      byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
      byte[] combined = new byte[iv.length + encrypted.length];
      System.arraycopy(iv, 0, combined, 0, iv.length);
      System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
      return PREFIX + Base64.getEncoder().encodeToString(combined);
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to encrypt provider secret", ex);
    }
  }

  @Nullable String decrypt(final @Nullable String ciphertext) {
    if (ciphertext == null || ciphertext.isBlank()) {
      return null;
    }
    if (!ciphertext.startsWith(PREFIX)) {
      return ciphertext;
    }
    try {
      byte[] combined = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
      if (combined.length <= GCM_IV_BYTES) {
        return null;
      }
      byte[] iv = new byte[GCM_IV_BYTES];
      byte[] encrypted = new byte[combined.length - GCM_IV_BYTES];
      System.arraycopy(combined, 0, iv, 0, GCM_IV_BYTES);
      System.arraycopy(combined, GCM_IV_BYTES, encrypted, 0, encrypted.length);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
      return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    } catch (Exception ex) {
      return null;
    }
  }

  boolean containsSensitiveKeys(final @Nullable String content) {
    if (content == null || content.isBlank()) {
      return false;
    }
    String[] lines = content.split("\\R");
    for (String line : lines) {
      String trimmed = line.trim();
      if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("//")) {
        continue;
      }
      Matcher m = PROP_OR_YAML_LINE.matcher(line);
      if (m.matches() && isSensitiveKey(m.group(1))) {
        return true;
      }
      Matcher jm = JSON_PAIR.matcher(line);
      while (jm.find()) {
        if (isSensitiveKey(jm.group(1))) {
          return true;
        }
      }
    }
    return false;
  }

  String maskSensitiveContent(final @Nullable String content) {
    if (content == null || content.isEmpty()) {
      return "";
    }
    String[] lines = content.split("\\R", -1);
    StringBuilder out = new StringBuilder(content.length());
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i];
      String trimmed = line.trim();
      if (!trimmed.isEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith("//")) {
        Matcher m = PROP_OR_YAML_LINE.matcher(line);
        if (m.matches() && isSensitiveKey(m.group(1)) && !m.group(2).isBlank()) {
          line = m.group(1) + MASK;
        } else {
          Matcher jm = JSON_PAIR.matcher(line);
          StringBuffer sb = new StringBuffer();
          boolean changed = false;
          while (jm.find()) {
            if (isSensitiveKey(jm.group(1)) && !jm.group(2).isEmpty()) {
              jm.appendReplacement(sb, Matcher.quoteReplacement(jm.group(1) + MASK + jm.group(3)));
              changed = true;
            }
          }
          if (changed) {
            jm.appendTail(sb);
            line = sb.toString();
          }
        }
      }
      if (i > 0) {
        out.append('\n');
      }
      out.append(line);
    }
    return out.toString();
  }

  static String sha256Hex(final @Nullable String content) {
    return HexFormat.of().formatHex(sha256Bytes(content == null ? "" : content));
  }

  private static boolean isSensitiveKey(final String keyFragment) {
    String lower = keyFragment.toLowerCase(Locale.ROOT);
    for (String token : SENSITIVE_KEY_TOKENS) {
      if (lower.contains(token)) {
        return true;
      }
    }
    return false;
  }

  private static byte[] sha256Bytes(final String text) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
