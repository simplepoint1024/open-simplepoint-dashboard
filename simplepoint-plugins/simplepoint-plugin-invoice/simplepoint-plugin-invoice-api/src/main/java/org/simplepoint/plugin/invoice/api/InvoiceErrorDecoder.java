package org.simplepoint.plugin.invoice.api;

import org.simplepoint.remoting.RemoteErrorDecoder;

/**
 * Reconstructs typed {@link InvoiceException} business rejections across modular RPC boundaries
 * (both isolated local calls and remote HTTP calls) so callers preserve stable invoice error codes
 * and localized message keys instead of collapsing into generic 500 transport failures.
 */
public final class InvoiceErrorDecoder implements RemoteErrorDecoder {

  /** Wire prefix identifying invoice-domain remote business errors. */
  public static final String PREFIX = "INVOICE:";

  @Override
  public InvoiceException decode(final String code, final String message) {
    if (code == null || !code.startsWith(PREFIX)) {
      return null;
    }
    String enumName = code.substring(PREFIX.length());
    try {
      InvoiceErrorCode errorCode = InvoiceErrorCode.valueOf(enumName);
      return new InvoiceException(errorCode, message);
    } catch (IllegalArgumentException unknown) {
      return null;
    }
  }
}
