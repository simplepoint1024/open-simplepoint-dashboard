package org.simplepoint.plugin.contacts.service;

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
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Encrypts and decrypts external enterprise directory connector secrets using versioned
 * AES-256-GCM ({@code v1:}) with SHA-256 key derivation.
 */
@Component
public class ContactsCredentialCipher {

  private static final Logger LOGGER = LoggerFactory.getLogger(ContactsCredentialCipher.class);

  private static final String PREFIX = "v1:";
  private static final int IV_LENGTH = 12;
  private static final int TAG_LENGTH_BITS = 128;
  private static final String PROP_KEY = "simplepoint.contacts.credential-encryption-key";
  private static final String FALLBACK_PROP_KEY = "simplepoint.security.secret-key";
  private static final String ENV_KEY_NAME = "SIMPLEPOINT_CONTACTS_CREDENTIAL_KEY";
  private static final String DEV_FALLBACK_KEY =
      "simplepoint-contacts-dev-fallback-key-configure-simplepoint-contacts-credential-key";

  private final String configuredKey;
  private final Function<String, String> envLookup;
  private final SecureRandom secureRandom = new SecureRandom();
  private final AtomicBoolean fallbackWarned = new AtomicBoolean(false);

  /** Creates the contacts credential cipher backed by Spring {@link Environment}. */
  @Autowired
  public ContactsCredentialCipher(final Environment environment) {
    this(
        environment == null
            ? null
            : environment.getProperty(PROP_KEY, environment.getProperty(FALLBACK_PROP_KEY)),
        System::getenv);
  }

  /** Creates the contacts credential cipher with an explicit secret key seed (for tests). */
  public ContactsCredentialCipher(final String configuredKey) {
    this(configuredKey, name -> null);
  }

  ContactsCredentialCipher(
      final String configuredKey, final Function<String, String> envLookup) {
    this.configuredKey = configuredKey;
    this.envLookup = envLookup == null ? name -> null : envLookup;
  }

  /** Encrypts a plaintext connector secret into a versioned {@code v1:} Base64 payload. */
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
      throw new ContactsException(
          500,
          "CONTACTS_CREDENTIAL_ENCRYPT_ERROR",
          "contacts.error.credentialEncryptFailed",
          "连接器凭据加密失败");
    }
  }

  /** Decrypts a versioned {@code v1:} connector secret ciphertext. */
  public String decrypt(final String ciphertext) {
    if (ciphertext == null || ciphertext.isBlank()) {
      return null;
    }
    if (!ciphertext.startsWith(PREFIX)) {
      throw new ContactsException(
          500,
          "CONTACTS_CREDENTIAL_DECRYPT_ERROR",
          "contacts.error.credentialDecryptFailed",
          "无法识别的连接器凭据密文版本");
    }
    try {
      byte[] payload = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
      if (payload.length <= IV_LENGTH) {
        throw new ContactsException(
            500,
            "CONTACTS_CREDENTIAL_DECRYPT_ERROR",
            "contacts.error.credentialDecryptFailed",
            "连接器凭据密文损坏或无效");
      }
      ByteBuffer buffer = ByteBuffer.wrap(payload);
      byte[] iv = new byte[IV_LENGTH];
      buffer.get(iv);
      byte[] encrypted = new byte[buffer.remaining()];
      buffer.get(encrypted);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, deriveKey(), new GCMParameterSpec(TAG_LENGTH_BITS, iv));
      return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    } catch (ContactsException ex) {
      throw ex;
    } catch (GeneralSecurityException | IllegalArgumentException ex) {
      throw new ContactsException(
          500,
          "CONTACTS_CREDENTIAL_DECRYPT_ERROR",
          "contacts.error.credentialDecryptFailed",
          "连接器凭据解密失败，请检查加密主密钥");
    }
  }

  /** Produces a safe masked preview of an encrypted secret for administrative API views. */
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
    } catch (ContactsException ex) {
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
