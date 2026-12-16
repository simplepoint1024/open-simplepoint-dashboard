package org.simplepoint.plugin.settings.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.settings.api.constants.SystemSettingKeys;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingValueView;
import org.simplepoint.plugin.settings.api.service.SystemSettingService;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.stereotype.Service;

class SystemSettingContractImplTest {

  @Test
  void delegatesAllReadOperationsToDomainServiceAndDeclaresRemoteProvider() {
    assertNotNull(SystemSettingContractImpl.class.getAnnotation(Service.class));
    assertNotNull(SystemSettingContractImpl.class.getAnnotation(RemoteProvider.class));

    SystemSettingService service = mock(SystemSettingService.class);
    SystemSettingContractImpl contract = new SystemSettingContractImpl(service);

    AuthSecurityPolicyView expectedPolicy = new AuthSecurityPolicyView(true, false, true);
    when(service.getAuthSecurityPolicy()).thenReturn(expectedPolicy);
    assertEquals(expectedPolicy, contract.getAuthSecurityPolicy());
    verify(service).getAuthSecurityPolicy();

    SystemSettingValueView expectedValue =
        new SystemSettingValueView(
            SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, "BOOLEAN", "true", "false", true);
    when(service.getSettingValue(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA))
        .thenReturn(expectedValue);
    assertEquals(expectedValue, contract.getSetting(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA));
    verify(service).getSettingValue(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA);

    Map<String, String> expectedPublic =
        Map.of(SystemSettingKeys.AUTH_SECURITY_ENFORCE_2FA, "true");
    when(service.getPublicSettings()).thenReturn(expectedPublic);
    assertEquals(expectedPublic, contract.getPublicSettings());
    verify(service).getPublicSettings();
  }
}
