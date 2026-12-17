package org.simplepoint.plugin.invoice.service;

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
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Encrypts and decrypts OCR and verification channel secrets using versioned AES-256-GCM with
 * SHA-256 key derivation, matching the platform {@code v1:} credential envelope format.
 */
@Component
public class InvoiceCredentialCipher {

  private static final Logger LOGGER = LoggerFactory.getLogger(InvoiceCredentialCipher.class);

  private static final String PREFIX = "v1:";
  private static final int IV_LENGTH = 12;
  private static final int TAG_LENGTH_BITS = 128;
  private static final String ENV_KEY_NAME = "SIMPLEPOINT_INVOICE_CREDENTIAL_KEY";
  private static final String DEV_FALLBACK_KEY =
      "simplepoint-invoice-dev-fallback-key-configure-simplepoint-invoice-credential-key";

  private final InvoiceProperties properties;
  private final Function<String, String> envLookup;
  private final SecureRandom secureRandom = new SecureRandom();
  private final AtomicBoolean fallbackWarned = new AtomicBoolean(false);

  /**
   * Creates the invoice credential cipher backed by application properties and environment.
   *
   * @param properties invoice configuration properties
   */
  @Autowired
  public InvoiceCredentialCipher(final InvoiceProperties properties) {
    this(properties, System::getenv);
  }

  InvoiceCredentialCipher(
      final InvoiceProperties properties, final Function<String, String> envLookup) {
    this.properties = properties;
    this.envLookup = envLookup == null ? name -> null : envLookup;
  }

  /**
   * Encrypts a plaintext channel secret into a versioned {@code v1:} Base64 payload.
   *
   * @param plaintext plaintext secret
   * @return versioned ciphertext, or {@code null} when blank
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
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_CREDENTIAL_ERROR, "发票通道凭据加密失败", ex);
    }
  }

  /**
   * Decrypts a versioned {@code v1:} secret ciphertext.
   *
   * @param ciphertext stored {@code v1:} ciphertext
   * @return plaintext secret, or {@code null} when blank
   */
  public String decrypt(final String ciphertext) {
    if (ciphertext == null || ciphertext.isBlank()) {
      return null;
    }
    if (!ciphertext.startsWith(PREFIX)) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_CREDENTIAL_ERROR, "无法识别的发票通道凭据密文版本");
    }
    try {
      byte[] payload = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
      if (payload.length <= IV_LENGTH) {
        throw new InvoiceException(
            InvoiceErrorCode.INVOICE_CREDENTIAL_ERROR, "发票通道凭据密文损坏或无效");
      }
      ByteBuffer buffer = ByteBuffer.wrap(payload);
      byte[] iv = new byte[IV_LENGTH];
      buffer.get(iv);
      byte[] encrypted = new byte[buffer.remaining()];
      buffer.get(encrypted);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, deriveKey(), new GCMParameterSpec(TAG_LENGTH_BITS, iv));
      return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    } catch (InvoiceException ex) {
      throw ex;
    } catch (GeneralSecurityException | IllegalArgumentException ex) {
      throw new InvoiceException(
          InvoiceErrorCode.INVOICE_CREDENTIAL_ERROR, "发票通道凭据解密失败，请检查加密主密钥", ex);
    }
  }

  /**
   * Produces a safe masked preview of an encrypted secret for administrative API views.
   *
   * @param encryptedSecret stored ciphertext
   * @return masked secret preview such as {@code sk_****9f2a}, or {@code null} if absent
   */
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
    } catch (InvoiceException ex) {
      return "****";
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
            "simplepoint.invoice.credential-encryption-key and {} are not configured; "
                + "using development fallback key. Configure a strong secret key in production.",
            ENV_KEY_NAME);
      }
      return DEV_FALLBACK_KEY;
    }
    throw new InvoiceException(
        InvoiceErrorCode.INVOICE_CREDENTIAL_ERROR,
        "未配置 simplepoint.invoice.credential-encryption-key 发票通道凭据加密主密钥");
  }
}
