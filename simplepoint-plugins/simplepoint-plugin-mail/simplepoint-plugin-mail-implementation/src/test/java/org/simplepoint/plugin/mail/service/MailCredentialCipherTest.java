package org.simplepoint.plugin.mail.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.mail.api.MailException;

class MailCredentialCipherTest {

  @Test
  void encryptAndDecryptRoundTripWithConfiguredKeyAndRandomIv() {
    MailProperties props = new MailProperties();
    props.setCredentialEncryptionKey("prod-secret-master-key-2026");
    MailCredentialCipher cipher = new MailCredentialCipher(props, name -> null);

    String encrypted1 = cipher.encrypt("SmtpPass!123");
    String encrypted2 = cipher.encrypt("SmtpPass!123");

    assertTrue(encrypted1.startsWith("v1:"));
    assertTrue(encrypted2.startsWith("v1:"));
    assertNotEquals(encrypted1, encrypted2);
    assertEquals("SmtpPass!123", cipher.decrypt(encrypted1));
    assertEquals("SmtpPass!123", cipher.decrypt(encrypted2));
  }

  @Test
  void usesEnvironmentKeyAndDevFallbackWhenConfiguredKeyBlank() {
    MailProperties props = new MailProperties();
    props.setCredentialEncryptionKey("   ");
    props.setAllowDevFallbackKey(false);
    MailCredentialCipher envCipher =
        new MailCredentialCipher(
            props, name -> "SIMPLEPOINT_MAIL_CREDENTIAL_KEY".equals(name) ? "env-key-99" : null);

    String token = envCipher.encrypt("env-secret");
    assertEquals("env-secret", envCipher.decrypt(token));

    MailProperties devProps = new MailProperties();
    devProps.setCredentialEncryptionKey("");
    devProps.setAllowDevFallbackKey(true);
    MailCredentialCipher devCipher = new MailCredentialCipher(devProps, name -> null);
    String devToken = devCipher.encrypt("dev-secret");
    assertEquals("dev-secret", devCipher.decrypt(devToken));
  }

  @Test
  void throwsWhenNoKeyAndDevFallbackDisabled() {
    MailProperties props = new MailProperties();
    props.setCredentialEncryptionKey("");
    props.setAllowDevFallbackKey(false);
    MailCredentialCipher cipher = new MailCredentialCipher(props, name -> null);

    MailException ex = assertThrows(MailException.class, () -> cipher.encrypt("secret"));
    assertEquals("MAIL_ENCRYPTION_KEY_MISSING", ex.code());
    assertEquals("mail.error.encryptionKeyMissing", ex.messageKey());
  }

  @Test
  void handlesNullBlankAndInvalidCiphertexts() {
    MailProperties props = new MailProperties();
    props.setCredentialEncryptionKey("master-key-A");
    MailCredentialCipher cipherA = new MailCredentialCipher(props, name -> null);

    assertNull(cipherA.encrypt(null));
    assertNull(cipherA.encrypt("   "));
    assertNull(cipherA.decrypt(null));
    assertNull(cipherA.decrypt("  "));

    MailException badVer =
        assertThrows(MailException.class, () -> cipherA.decrypt("v2:abc"));
    assertEquals("MAIL_CREDENTIAL_VERSION_UNSUPPORTED", badVer.code());

    String tooShort = "v1:" + Base64.getEncoder().encodeToString(new byte[8]);
    MailException corrupted =
        assertThrows(MailException.class, () -> cipherA.decrypt(tooShort));
    assertEquals("MAIL_CREDENTIAL_CORRUPTED", corrupted.code());

    MailException badBase64 =
        assertThrows(MailException.class, () -> cipherA.decrypt("v1:not-valid-base64!!!"));
    assertEquals("MAIL_CREDENTIAL_DECRYPT_FAILED", badBase64.code());

    String encrypted = cipherA.encrypt("top-secret");
    MailProperties otherProps = new MailProperties();
    otherProps.setCredentialEncryptionKey("master-key-B");
    MailCredentialCipher cipherB = new MailCredentialCipher(otherProps, name -> null);
    MailException wrongKey =
        assertThrows(MailException.class, () -> cipherB.decrypt(encrypted));
    assertEquals("MAIL_CREDENTIAL_DECRYPT_FAILED", wrongKey.code());
  }

  @Test
  void mailPropertiesHandlesDefaultsAndBounds() {
    MailProperties props = new MailProperties();
    props.setCredentialEncryptionKey(null);
    assertEquals("", props.getCredentialEncryptionKey());

    props.setDefaultAppName("  ");
    assertEquals("SimplePoint", props.getDefaultAppName());
    props.setDefaultAppName("  MyApp  ");
    assertEquals("MyApp", props.getDefaultAppName());

    props.setMaxTotalAttachmentBytes(-10L);
    assertEquals(
        MailProperties.DEFAULT_MAX_TOTAL_ATTACHMENT_BYTES, props.getMaxTotalAttachmentBytes());
    props.setMaxTotalAttachmentBytes(1024L);
    assertEquals(1024L, props.getMaxTotalAttachmentBytes());

    props.setAttachmentSourceServiceName("");
    assertEquals("simplepoint-mail", props.getAttachmentSourceServiceName());
    props.setAttachmentSourceServiceName("custom-mail");
    assertEquals("custom-mail", props.getAttachmentSourceServiceName());
  }
}
