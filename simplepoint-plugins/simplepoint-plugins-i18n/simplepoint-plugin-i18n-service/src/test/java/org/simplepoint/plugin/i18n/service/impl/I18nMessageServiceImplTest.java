package org.simplepoint.plugin.i18n.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.entity.Message;
import org.simplepoint.plugin.i18n.api.repository.I18nMessageRepository;

class I18nMessageServiceImplTest {

  @Test
  void collapsesIdenticalKeysFromMultipleNamespaces() {
    assertEquals(Map.of("ai.common.enabled", "Enabled"),
        I18nMessageServiceImpl.mergeMapping(List.of(
        message("ai.common.enabled", "Enabled"),
        message("ai.common.enabled", "Enabled")
    )));
  }

  @Test
  void rejectsConflictingValuesForTheSameKey() {
    IllegalStateException exception = assertThrows(IllegalStateException.class,
        () -> I18nMessageServiceImpl.mergeMapping(List.of(
        message("ai.common.disabled", "Disabled"),
        message("ai.common.disabled", "Not enabled")
    )));
    assertTrue(exception.getMessage().contains("ai.common.disabled"));
  }

  @Test
  void createDefaultsNullGlobalFlagToFalse() {
    I18nMessageRepository repository = mock(I18nMessageRepository.class);
    DetailsProviderService details = mock(DetailsProviderService.class);
    when(repository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
    I18nMessageServiceImpl service = new I18nMessageServiceImpl(repository, details);

    Message entity = message("e2e.sample", "Sample");
    entity.setNamespace("e2e");
    entity.setLocale("zh-CN");
    entity.setGlobal(null);

    Message saved = service.create(entity);
    assertFalse(saved.getGlobal());
  }

  private static Message message(final String code, final String value) {
    Message message = new Message();
    message.setCode(code);
    message.setMessage(value);
    return message;
  }
}
