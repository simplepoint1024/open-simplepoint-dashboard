package org.simplepoint.plugin.rbac.core.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.Serializable;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.cache.CacheService;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendResult;
import org.simplepoint.plugin.mail.api.model.MailModels.SystemMailDispatchRequest;
import org.simplepoint.plugin.mail.api.service.MailDispatchContract;
import org.simplepoint.plugin.rbac.authentication.mfa.TwoFactorSetupService;
import org.simplepoint.plugin.rbac.core.api.service.UserManagementService;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.service.SystemSettingContract;
import org.simplepoint.security.entity.User;
import org.simplepoint.security.token.VerificationCodeStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

class UsersControllerVerificationAndTwoFactorTest {

  private UserManagementService userService;
  private VerificationCodeStore codeStore;
  private MailDispatchContract mailContract;
  private SystemSettingContract settingContract;
  private TwoFactorSetupService twoFactorSetupService;
  private UsersController controller;
  private User currentUser;

  @BeforeEach
  void setUp() {
    userService = mock(UserManagementService.class);
    codeStore = new VerificationCodeStore(new InMemoryCacheService());
    mailContract = mock(MailDispatchContract.class);
    settingContract = mock(SystemSettingContract.class);
    twoFactorSetupService = mock(TwoFactorSetupService.class);

    controller =
        new UsersController(
            userService,
            providerOf(codeStore),
            providerOf(mailContract),
            providerOf(settingContract),
            providerOf(twoFactorSetupService));

    currentUser = new User();
    currentUser.setId("user-1");
    currentUser.setEmail("alice@example.com");
    currentUser.setEmailVerified(false);
    currentUser.setTwoFactorEnabled(false);

    when(userService.findByIdForAuthorization("user-1")).thenReturn(Optional.of(currentUser));
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(currentUser, null, List.of()));
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void emailVerificationFlowSendsCodeVerifiesAndMarksUserVerified() {
    when(mailContract.isMailConfigured()).thenReturn(true);
    when(mailContract.sendSystemMail(any()))
        .thenReturn(
            new MailSendResult(
                "msg-1", MailMessageStatus.SENT, "primary", "smtp-1", null, null, Instant.now()));
    User verifiedUser = new User();
    verifiedUser.setId("user-1");
    verifiedUser.setEmail("alice@example.com");
    verifiedUser.setEmailVerified(true);
    when(userService.markEmailVerified("user-1", "alice@example.com")).thenReturn(verifiedUser);

    var status = controller.emailVerificationStatus().getBody();
    assertThat(status).isNotNull();
    assertThat(status.email()).isEqualTo("alice@example.com");
    assertThat(status.emailVerified()).isFalse();
    assertThat(status.mailConfigured()).isTrue();

    var sent = controller.sendEmailVerificationCode().getBody();
    assertThat(sent).isNotNull();
    assertThat(sent.maskedEmail()).isEqualTo("al***@example.com");
    assertThat(sent.expiresInSeconds()).isPositive();

    ArgumentCaptor<SystemMailDispatchRequest> mailCaptor =
        ArgumentCaptor.forClass(SystemMailDispatchRequest.class);
    verify(mailContract).sendSystemMail(mailCaptor.capture());
    assertThat(mailCaptor.getValue().templateCode()).isEqualTo("user.email_verification_code");
    String code = String.valueOf(mailCaptor.getValue().templateVariables().get("code"));
    assertThat(code).matches("\\d{6}");

    // Immediate resend hits 429 cooldown
    assertThatThrownBy(() -> controller.sendEmailVerificationCode())
        .isInstanceOf(ResponseStatusException.class)
        .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
        .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

    // Wrong code rejected
    assertThatThrownBy(
            () ->
                controller.confirmEmailVerification(
                    new UsersController.VerificationCodeConfirmRequest("000000")))
        .isInstanceOf(ResponseStatusException.class)
        .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);

    // Correct code verifies email
    var updated =
        controller
            .confirmEmailVerification(new UsersController.VerificationCodeConfirmRequest(code))
            .getBody();
    assertThat(updated).isNotNull();
    assertThat(updated.getEmailVerified()).isTrue();
    verify(userService).markEmailVerified("user-1", "alice@example.com");
  }

  @Test
  void sendEmailVerificationCodeRejectsUnconfiguredMailOrMissingOrAlreadyVerifiedEmail() {
    when(mailContract.isMailConfigured()).thenReturn(false);
    assertThatThrownBy(() -> controller.sendEmailVerificationCode())
        .isInstanceOf(ResponseStatusException.class)
        .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);

    currentUser.setEmailVerified(true);
    assertThatThrownBy(() -> controller.sendEmailVerificationCode())
        .isInstanceOf(ResponseStatusException.class)
        .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);

    currentUser.setEmail(" ");
    currentUser.setEmailVerified(false);
    assertThatThrownBy(() -> controller.sendEmailVerificationCode())
        .isInstanceOf(ResponseStatusException.class)
        .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
  }

  @Test
  void twoFactorStatusSetupAndConfirmReflectEnforcementPolicyAndSvgQrCode() {
    when(settingContract.getAuthSecurityPolicy())
        .thenReturn(new AuthSecurityPolicyView(false, false, true));
    when(twoFactorSetupService.currentPending(currentUser)).thenReturn(null);
    when(twoFactorSetupService.enable(currentUser))
        .thenReturn(
            new TwoFactorSetupService.EnableResult(
                "JBSWY3DPEHPK3PXP",
                "otpauth://totp/SimplePoint:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=SimplePoint"));
    when(twoFactorSetupService.confirm(currentUser, "123456")).thenReturn(true);
    when(twoFactorSetupService.confirm(currentUser, "999999")).thenReturn(false);

    var status = controller.twoFactorStatus().getBody();
    assertThat(status).isNotNull();
    assertThat(status.twoFactorEnabled()).isFalse();
    assertThat(status.twoFactorEnforced()).isTrue();
    assertThat(status.twoFactorSetupRequired()).isTrue();
    assertThat(status.pending()).isFalse();

    var setup = controller.setupTwoFactor().getBody();
    assertThat(setup).isNotNull();
    assertThat(setup.secret()).isEqualTo("JBSWY3DPEHPK3PXP");
    assertThat(setup.qrCodeSvg()).startsWith("<svg").contains("</svg>");

    assertThatThrownBy(
            () ->
                controller.confirmTwoFactor(
                    new UsersController.VerificationCodeConfirmRequest("999999")))
        .isInstanceOf(ResponseStatusException.class)
        .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);

    var confirmed =
        controller
            .confirmTwoFactor(new UsersController.VerificationCodeConfirmRequest("123456"))
            .getBody();
    assertThat(confirmed).isNotNull();
    assertThat(confirmed.twoFactorEnabled()).isTrue();
  }

  @Test
  void disableTwoFactorRejectsWhenEnforcedOrInvalidAndSucceedsWithValidCredentials() {
    currentUser.setTwoFactorEnabled(true);
    when(settingContract.getAuthSecurityPolicy())
        .thenReturn(new AuthSecurityPolicyView(false, false, true));

    assertThatThrownBy(
            () ->
                controller.disableTwoFactor(
                    new UsersController.TwoFactorDisableRequest("secret-pass", "123456")))
        .isInstanceOf(ResponseStatusException.class)
        .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);

    when(settingContract.getAuthSecurityPolicy())
        .thenReturn(new AuthSecurityPolicyView(false, false, false));

    org.mockito.Mockito.doThrow(
            new org.springframework.security.authentication.BadCredentialsException("invalid"))
        .when(twoFactorSetupService)
        .disable(currentUser, "wrong-pass", "123456");

    assertThatThrownBy(
            () ->
                controller.disableTwoFactor(
                    new UsersController.TwoFactorDisableRequest("wrong-pass", "123456")))
        .isInstanceOf(ResponseStatusException.class)
        .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);

    var disabled =
        controller
            .disableTwoFactor(new UsersController.TwoFactorDisableRequest("correct-pass", "654321"))
            .getBody();
    assertThat(disabled).isNotNull();
    assertThat(disabled.twoFactorEnabled()).isFalse();
    verify(twoFactorSetupService).disable(currentUser, "correct-pass", "654321");

    org.mockito.Mockito.doThrow(
            new org.springframework.security.authentication.LockedException("rate limited"))
        .when(twoFactorSetupService)
        .disable(currentUser, "locked-pass", "123456");

    assertThatThrownBy(
            () ->
                controller.disableTwoFactor(
                    new UsersController.TwoFactorDisableRequest("locked-pass", "123456")))
        .isInstanceOf(ResponseStatusException.class)
        .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
        .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

    when(twoFactorSetupService.confirm(currentUser, "111222"))
        .thenThrow(
            new org.springframework.security.authentication.LockedException("rate limited"));

    assertThatThrownBy(
            () ->
                controller.confirmTwoFactor(
                    new UsersController.VerificationCodeConfirmRequest("111222")))
        .isInstanceOf(ResponseStatusException.class)
        .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
        .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
  }

  @SuppressWarnings("unchecked")
  private static <T> ObjectProvider<T> providerOf(final T instance) {
    ObjectProvider<T> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(instance);
    return provider;
  }

  private static final class InMemoryCacheService implements CacheService {
    private final Map<String, Object> store = new ConcurrentHashMap<>();

    @Override
    public <T extends Serializable> void put(final String key, final T value, final long ttlSeconds) {
      store.put(key, value);
    }

    @Override
    public <T extends Serializable> void put(final String key, final T value) {
      store.put(key, value);
    }

    @Override
    public <T extends Serializable> T get(final String key, final Class<T> type) {
      Object value = store.get(key);
      return type.isInstance(value) ? type.cast(value) : null;
    }

    @Override
    public <T extends Serializable> T get(
        final String key, final Class<T> type, final long ttlSeconds) {
      return get(key, type);
    }

    @Override
    public <T extends Serializable> Collection<T> multipleGet(
        final Collection<String> keys, final Class<T> type) {
      return List.of();
    }

    @Override
    public <T extends Serializable> Map<String, T> multipleGetAsMap(
        final Collection<String> keys, final Class<T> type) {
      return Map.of();
    }

    @Override
    public void delete(final String key) {
      store.remove(key);
    }

    @Override
    public <T extends Serializable> Collection<T> getAll(final String key, final Class<T> type) {
      return List.of();
    }
  }
}
