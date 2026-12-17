package org.simplepoint.plugin.invoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.invoice.api.InvoiceErrorCode;
import org.simplepoint.plugin.invoice.api.InvoiceException;
import org.simplepoint.plugin.invoice.service.provider.WebhookEndpointValidator;

class InvoiceCredentialCipherTest {

  @Test
  void encryptDecryptRoundTripUsesRandomIvAndMasksSecret() {
    InvoiceProperties props = new InvoiceProperties();
    props.setCredentialEncryptionKey("super-strong-invoice-master-key-2026");
    InvoiceCredentialCipher cipher = new InvoiceCredentialCipher(props, name -> null);

    String c1 = cipher.encrypt("sk_live_9876543210abcd");
    String c2 = cipher.encrypt("sk_live_9876543210abcd");
    assertTrue(c1.startsWith("v1:"));
    assertNotEquals(c1, c2);
    assertEquals("sk_live_9876543210abcd", cipher.decrypt(c1));
    assertEquals("sk_****abcd", cipher.maskEncryptedSecret(c1));
    assertNull(cipher.encrypt("   "));
    assertNull(cipher.decrypt(null));

    // Tampered ciphertext and unsupported version are rejected.
    assertThrows(InvoiceException.class, () -> cipher.decrypt("v2:invalid"));
    assertThrows(InvoiceException.class, () -> cipher.decrypt(c1.substring(0, c1.length() - 2) + "AA"));
  }

  @Test
  void missingKeyWithoutDevFallbackThrowsCredentialError() {
    InvoiceProperties props = new InvoiceProperties();
    props.setAllowDevFallbackKey(false);
    InvoiceCredentialCipher cipher = new InvoiceCredentialCipher(props, name -> null);
    InvoiceException ex = assertThrows(InvoiceException.class, () -> cipher.encrypt("secret"));
    assertEquals(InvoiceErrorCode.INVOICE_CREDENTIAL_ERROR.code(), ex.code());

    InvoiceCredentialCipher envCipher =
        new InvoiceCredentialCipher(
            props,
            name -> "SIMPLEPOINT_INVOICE_CREDENTIAL_KEY".equals(name) ? "env-secret-key" : null);
    String enc = envCipher.encrypt("secret-from-env");
    assertEquals("secret-from-env", envCipher.decrypt(enc));
  }

  @Test
  void webhookEndpointValidatorBlocksInternalAndMetadataHostsUnlessAllowlisted() {
    InvoiceProperties props = new InvoiceProperties();
    WebhookEndpointValidator validator = new WebhookEndpointValidator(props);

    assertThrows(InvoiceException.class, () -> validator.validate("http://127.0.0.1:8080/hook"));
    assertThrows(InvoiceException.class, () -> validator.validate("http://localhost:9000/ocr"));
    assertThrows(InvoiceException.class, () -> validator.validate("https://localhost./ocr"));
    assertThrows(InvoiceException.class, () -> validator.validate("http://169.254.169.254/latest"));
    assertThrows(InvoiceException.class, () -> validator.validate("file:///etc/passwd"));
    // H5: non-allowlisted plain HTTP, userinfo smuggling, and reserved/CGNAT/ULA/NAT64 ranges.
    assertThrows(
        InvoiceException.class, () -> validator.validate("http://tax-gateway.example.com/verify"));
    assertThrows(
        InvoiceException.class,
        () -> validator.validate("https://user:pass@tax-gateway.example.com/verify"));
    assertThrows(InvoiceException.class, () -> validator.validate("https://0.0.0.1/hook"));
    assertThrows(InvoiceException.class, () -> validator.validate("https://100.64.0.1/hook"));
    assertThrows(InvoiceException.class, () -> validator.validate("https://192.0.0.1/hook"));
    assertThrows(InvoiceException.class, () -> validator.validate("https://198.18.0.1/hook"));
    assertThrows(InvoiceException.class, () -> validator.validate("https://240.0.0.1/hook"));
    assertThrows(InvoiceException.class, () -> validator.validate("https://[fc00::1]/hook"));
    assertThrows(InvoiceException.class, () -> validator.validate("https://[64:ff9b::1]/hook"));
    assertEquals(
        "https://tax-gateway.example.com/verify",
        validator.validate("https://tax-gateway.example.com/verify").toString());

    props.setAllowedWebhookHosts(List.of("localhost"));
    assertEquals(
        "http://localhost:9000/ocr", validator.validate("http://localhost:9000/ocr").toString());
    assertEquals(
        "http://localhost.:9000/ocr", validator.validate("http://localhost.:9000/ocr").toString());
  }
}
