package org.simplepoint.plugin.settings.api.constants;

/** Well-known built-in system setting keys shared across modules and remote contracts. */
public final class SystemSettingKeys {

  /** Requires email verification code completion during self-service user registration. */
  public static final String AUTH_REGISTRATION_REQUIRE_EMAIL_VERIFICATION =
      "auth.registration.require_email_verification";

  /** Requires phone SMS verification code completion during self-service user registration. */
  public static final String AUTH_REGISTRATION_REQUIRE_PHONE_VERIFICATION =
      "auth.registration.require_phone_verification";

  /** Forces existing users without 2FA to complete two-factor setup upon login. */
  public static final String AUTH_SECURITY_ENFORCE_2FA = "auth.security.enforce_2fa";

  private SystemSettingKeys() {}
}
