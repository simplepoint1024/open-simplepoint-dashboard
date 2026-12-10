package org.simplepoint.app.catalog.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Application;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Bundle;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.ExportSource;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Form;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Navigation;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.Page;
import org.simplepoint.plugin.app.form.api.model.ApplicationBundle.RebindItem;
import org.springframework.stereotype.Component;

/** Deterministic canonical codec and SHA-256 integrity verifier for application bundles. */
@Component
public class ApplicationBundleCodec {

  private final ObjectMapper mapper;

  /** Creates an isolated canonical JSON mapper without mutating the shared platform mapper. */
  public ApplicationBundleCodec(final ObjectMapper mapper) {
    this.mapper =
        mapper
            .copy()
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS);
  }

  /** Computes the canonical SHA-256 digest of a bundle payload and enforces its size budget. */
  public String computeChecksum(final Bundle bundle) {
    if (bundle == null) {
      throw invalid("Application bundle is required");
    }
    try {
      CanonicalPayload payload =
          new CanonicalPayload(
              bundle.formatVersion(),
              bundle.source(),
              bundle.application(),
              bundle.pages(),
              bundle.navigation(),
              bundle.forms(),
              bundle.rebindItems());
      byte[] canonical = mapper.writeValueAsBytes(payload);
      if (canonical.length > ApplicationBundle.MAX_BUNDLE_BYTES) {
        throw invalid("Application bundle exceeds the 16 MiB size budget");
      }
      return sha256(canonical);
    } catch (JsonProcessingException | IllegalArgumentException failure) {
      throw invalid("Application bundle cannot be serialized");
    }
  }

  /** Verifies that the bundle carries a valid SHA-256 checksum matching its canonical payload. */
  public boolean verifyChecksum(final Bundle bundle) {
    if (bundle == null || bundle.checksum() == null || !bundle.checksum().matches("[0-9a-f]{64}")) {
      return false;
    }
    return MessageDigest.isEqual(
        bundle.checksum().getBytes(StandardCharsets.US_ASCII),
        computeChecksum(bundle).getBytes(StandardCharsets.US_ASCII));
  }

  /** Decodes a JSON object into the requested type using the isolated canonical mapper. */
  public <T> T decode(final String json, final Class<T> type) {
    try {
      return mapper.readValue(json, type);
    } catch (JsonProcessingException failure) {
      throw invalid("Bundle JSON payload is malformed");
    }
  }

  private static String sha256(final byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException failure) {
      throw new IllegalStateException("SHA-256 digest algorithm is unavailable", failure);
    }
  }

  private static ApplicationFormException invalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.BUNDLE_INVALID, message);
  }

  private record CanonicalPayload(
      String formatVersion,
      ExportSource source,
      Application application,
      List<Page> pages,
      Navigation navigation,
      List<Form> forms,
      List<RebindItem> rebindItems) {}
}
