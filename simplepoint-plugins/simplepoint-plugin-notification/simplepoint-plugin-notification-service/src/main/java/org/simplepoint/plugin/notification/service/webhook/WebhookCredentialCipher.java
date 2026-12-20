package org.simplepoint.plugin.notification.service.webhook;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.simplepoint.plugin.notification.api.WebhookException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Encrypts and decrypts webhook HMAC signing secrets at rest using versioned AES-256-GCM
 * ({@code v1:}) with SHA-256 key derivation.
 */
@Component
public class WebhookCredentialCipher {

  private static final Logger LOGGER = LoggerFactory.getLogger(WebhookCredentialCipher.class);

  private static final String PREFIX = "v1:";
  private static final int IV_LENGTH = 12;
  private static final int TAG_LENGTH_BITS = 128;
  private static final String PROP_KEY = "simplepoint.notification.webhook.credential-encryption-key";
  private static final String FALLBACK_PROP_KEY = "simplepoint.security.secret-key";
  private static final String ENV_KEY_NAME = "SIMPLEPOINT_NOTIFICATION_WEBHOOK_KEY";
  private static final String DEV_FALLBACK_KEY =
      "simplepoint-webhook-dev-fallback-key-configure-simplepoint-notification-webhook-key";

  private final String configuredKey;
  private final Function<String, String> envLookup;
  private final SecureRandom secureRandom = new SecureRandom();
  private final AtomicBoolean fallbackWarned = new AtomicBoolean(false);

  /** Creates the cipher backed by Spring {@link Environment}. */
  @Autowired
  public WebhookCredentialCipher(final Environment environment) {
    this(
        environment == null
            ? null
            : environment.getProperty(PROP_KEY, environment.getProperty(FALLBACK_PROP_KEY)),
        System::getenv);
  }

  /** Creates the cipher with an explicit encryption key seed (for tests). */
  public WebhookCredentialCipher(final String configuredKey) {
    this(configuredKey, name -> null);
  }

  WebhookCredentialCipher(
      final String configuredKey, final Function<String, String> envLookup) {
    this.configuredKey = configuredKey;
    this.envLookup = envLookup == null ? name -> null : envLookup;
  }

  /** Encrypts a plaintext signing secret into a versioned {@code v1:} Base64 payload. */
  public String encrypt(final String plaintext) {
    if (plaintext == null || plaintext.isBlank()) {
      return null;
    }
    try {
      byte[] iv = new byte[IV_LENGTH];
      secureRandom.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, deriveKey(), new GCMParameterSpec(TAG_LENGTH_BITS, iv));
      byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
      ByteBuffer payload = ByteBuffer.allocate(iv.length + encrypted.length);
      payload.put(iv).put(encrypted);
      return PREFIX + Base64.getEncoder().encodeToString(payload.array());
    } catch (GeneralSecurityException ex) {
      throw new WebhookException(
          500,
          "WEBHOOK_SECRET_ENCRYPT_ERROR",
          "notifications.webhooks.error.secretEncryptFailed",
          "Webhook 签名密钥加密失败");
    }
  }

  /** Decrypts a versioned {@code v1:} signing secret ciphertext. */
  public String decrypt(final String ciphertext) {
    if (ciphertext == null || ciphertext.isBlank()) {
      return null;
    }
    if (!ciphertext.startsWith(PREFIX)) {
      throw new WebhookException(
          500,
          "WEBHOOK_SECRET_DECRYPT_ERROR",
          "notifications.webhooks.error.secretDecryptFailed",
          "无法识别的 Webhook 签名密钥密文版本");
    }
    try {
      byte[] payload = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
      if (payload.length <= IV_LENGTH) {
        throw new WebhookException(
            500,
            "WEBHOOK_SECRET_DECRYPT_ERROR",
            "notifications.webhooks.error.secretDecryptFailed",
            "Webhook 签名密钥密文损坏或无效");
      }
      ByteBuffer buffer = ByteBuffer.wrap(payload);
      byte[] iv = new byte[IV_LENGTH];
      buffer.get(iv);
      byte[] encrypted = new byte[buffer.remaining()];
      buffer.get(encrypted);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, deriveKey(), new GCMParameterSpec(TAG_LENGTH_BITS, iv));
      return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    } catch (WebhookException ex) {
      throw ex;
    } catch (GeneralSecurityException | IllegalArgumentException ex) {
      throw new WebhookException(
          500,
          "WEBHOOK_SECRET_DECRYPT_ERROR",
          "notifications.webhooks.error.secretDecryptFailed",
          "Webhook 签名密钥解密失败");
    }
  }

  /** Produces a masked preview such as {@code whs****9a2f} without revealing the raw secret. */
  public String maskEncryptedSecret(final String encryptedSecret) {
    if (encryptedSecret == null || encryptedSecret.isBlank()) {
      return null;
    }
    try {
      String plain = decrypt(encryptedSecret);
      if (plain == null || plain.isBlank()) {
        return null;
      }
      int len = plain.length();
      if (len <= 6) {
        return "****";
      }
      return plain.substring(0, 3) + "****" + plain.substring(len - 4);
    } catch (WebhookException ex) {
      return "****";
    }
  }

  private SecretKeySpec deriveKey() throws GeneralSecurityException {
    byte[] digest =
        MessageDigest.getInstance("SHA-256")
            .digest(resolveKeyMaterial().getBytes(StandardCharsets.UTF_8));
    return new SecretKeySpec(digest, "AES");
  }

  private String resolveKeyMaterial() {
    if (configuredKey != null && !configuredKey.isBlank()) {
      return configuredKey.trim();
    }
    String fromEnv = envLookup.apply(ENV_KEY_NAME);
    if (fromEnv != null && !fromEnv.isBlank()) {
      return fromEnv.trim();
    }
    if (fallbackWarned.compareAndSet(false, true)) {
      LOGGER.warn(
          "{} and {} are not configured; using development fallback key. "
              + "Configure a strong secret key in production.",
          PROP_KEY,
          ENV_KEY_NAME);
    }
    return DEV_FALLBACK_KEY;
  }
}
