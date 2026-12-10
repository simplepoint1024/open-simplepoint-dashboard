package org.simplepoint.app.form.controller;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.model.FormExecutionRule;
import org.simplepoint.plugin.app.form.service.FormEventIntegrationService;
import org.simplepoint.plugin.app.form.service.FormExecutionRuleService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;

/** Verifies browser publication versus machine integration authority boundaries. */
class FormApprovalDeliverySecurityTest {
  @Configuration
  @EnableMethodSecurity
  static class SecurityConfiguration {}

  @Test
  void formPublicationAndExternalOperationsRequireDifferentAuthorities() {
    var integration = mock(FormEventIntegrationService.class);
    var execution = mock(FormExecutionRuleService.class);
    var binding = new FormExecutionRule.Binding(1, "definition", 1);
    var publish = new FormExecutionRule.Publish(binding, 1);
    try (var context = new AnnotationConfigApplicationContext()) {
      context.register(
          SecurityConfiguration.class,
          FormEventIntegrationController.class,
          FormExecutionRuleController.class);
      context.registerBean(FormEventIntegrationService.class, () -> integration);
      context.registerBean(
          org.simplepoint.plugin.app.form.service.FormExternalResultService.class,
          () -> mock(org.simplepoint.plugin.app.form.service.FormExternalResultService.class));
      context.registerBean(FormExecutionRuleService.class, () -> execution);
      context.refresh();
      var external = context.getBean(FormEventIntegrationController.class);
      final var rules = context.getBean(FormExecutionRuleController.class);
      authenticate("app.workbench.view", "app.workbench.forms.publish");
      assertThatThrownBy(() -> external.catalog(null, 50))
          .isInstanceOf(AccessDeniedException.class);
      assertThatThrownBy(() -> external.snapshot("id")).isInstanceOf(AccessDeniedException.class);
      assertThatThrownBy(() -> external.actionInput("id"))
          .isInstanceOf(AccessDeniedException.class);
      external.management("app", "page");
      rules.publish("app", "page", publish);
      verify(integration).management("app", "page");
      verify(execution).publish("app", "page", publish);

      authenticate("SCOPE_service-router.invoke");
      assertThatThrownBy(() -> external.management("app", "page"))
          .isInstanceOf(AccessDeniedException.class);
      assertThatThrownBy(() -> rules.publish("app", "page", publish))
          .isInstanceOf(AccessDeniedException.class);
      external.catalog(null, 50);
      verify(integration).catalog(null, 50);
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  private static void authenticate(String... authorities) {
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken("caller", null, authorities));
  }
}
