package org.simplepoint.plugin.mail.service;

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
import org.simplepoint.plugin.mail.api.MailException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Encrypts and decrypts SMTP account passwords using versioned AES-256-GCM with SHA-256 key
 * derivation, matching the platform {@code v1:} credential format.
 */
@Component
public class MailCredentialCipher {

  private static final Logger LOGGER = LoggerFactory.getLogger(MailCredentialCipher.class);

  private static final String PREFIX = "v1:";

  private static final int IV_LENGTH = 12;

  private static final int TAG_LENGTH_BITS = 128;

  private static final String ENV_KEY_NAME = "SIMPLEPOINT_MAIL_CREDENTIAL_KEY";

  private static final String DEV_FALLBACK_KEY =
      "simplepoint-mail-dev-fallback-key-configure-simplepoint-mail-credential-encryption-key";

  private final MailProperties properties;

  private final Function<String, String> envLookup;

  private final SecureRandom secureRandom = new SecureRandom();

  private final AtomicBoolean fallbackWarned = new AtomicBoolean(false);

  /**
   * Creates the SMTP credential cipher backed by application properties and process environment.
   *
   * @param properties mail configuration properties
   */
  @Autowired
  public MailCredentialCipher(final MailProperties properties) {
    this(properties, System::getenv);
  }

  MailCredentialCipher(
      final MailProperties properties, final Function<String, String> envLookup) {
    this.properties = properties;
    this.envLookup = envLookup == null ? name -> null : envLookup;
  }

  /**
   * Encrypts a plaintext SMTP password into a versioned {@code v1:} Base64 payload.
   *
   * @param plaintext plaintext SMTP password
   * @return versioned ciphertext, or {@code null} when plaintext is null or blank
   */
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
      throw new MailException(
          500,
          "MAIL_CREDENTIAL_ENCRYPT_FAILED",
          "mail.error.credentialEncryptFailed",
          "发信账号凭证加密失败",
          ex);
    }
  }

  /**
   * Decrypts a stored versioned SMTP password ciphertext.
   *
   * @param ciphertext stored {@code v1:} ciphertext
   * @return plaintext SMTP password, or {@code null} when ciphertext is null or blank
   */
  public String decrypt(final String ciphertext) {
    if (ciphertext == null || ciphertext.isBlank()) {
      return null;
    }
    if (!ciphertext.startsWith(PREFIX)) {
      throw new MailException(
          500,
          "MAIL_CREDENTIAL_VERSION_UNSUPPORTED",
          "mail.error.credentialVersionUnsupported",
          "无法识别的发信账号凭证密文版本");
    }
    try {
      byte[] payload = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
      if (payload.length <= IV_LENGTH) {
        throw new MailException(
            500,
            "MAIL_CREDENTIAL_CORRUPTED",
            "mail.error.credentialCorrupted",
            "发信账号凭证密文损坏或无效");
      }
      ByteBuffer buffer = ByteBuffer.wrap(payload);
      byte[] iv = new byte[IV_LENGTH];
      buffer.get(iv);
      byte[] encrypted = new byte[buffer.remaining()];
      buffer.get(encrypted);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, deriveKey(), new GCMParameterSpec(TAG_LENGTH_BITS, iv));
      return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    } catch (MailException ex) {
      throw ex;
    } catch (GeneralSecurityException | IllegalArgumentException ex) {
      throw new MailException(
          500,
          "MAIL_CREDENTIAL_DECRYPT_FAILED",
          "mail.error.credentialDecryptFailed",
          "发信账号凭证解密失败，请检查邮件凭证加密主密钥",
          ex);
    }
  }

  private SecretKeySpec deriveKey() throws GeneralSecurityException {
    String rawKey = resolveKeyMaterial();
    byte[] digest =
        MessageDigest.getInstance("SHA-256").digest(rawKey.getBytes(StandardCharsets.UTF_8));
    return new SecretKeySpec(digest, "AES");
  }

  private String resolveKeyMaterial() {
    String configured = properties == null ? null : properties.getCredentialEncryptionKey();
    if (configured != null && !configured.isBlank()) {
      return configured.trim();
    }
    String fromEnv = envLookup.apply(ENV_KEY_NAME);
    if (fromEnv != null && !fromEnv.isBlank()) {
      return fromEnv.trim();
    }
    if (properties != null && properties.isAllowDevFallbackKey()) {
      if (fallbackWarned.compareAndSet(false, true)) {
        LOGGER.warn(
            "simplepoint.mail.credential-encryption-key and {} are not configured; "
                + "using development fallback key. Configure a strong secret key in production.",
            ENV_KEY_NAME);
      }
      return DEV_FALLBACK_KEY;
    }
    throw new MailException(
        500,
        "MAIL_ENCRYPTION_KEY_MISSING",
        "mail.error.encryptionKeyMissing",
        "未配置 simplepoint.mail.credential-encryption-key 邮件凭证加密主密钥");
  }
}
