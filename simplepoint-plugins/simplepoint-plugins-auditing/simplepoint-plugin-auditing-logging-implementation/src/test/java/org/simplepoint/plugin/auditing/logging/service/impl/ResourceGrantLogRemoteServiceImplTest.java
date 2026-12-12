package org.simplepoint.plugin.auditing.logging.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.plugin.auditing.logging.api.entity.ResourceGrantLog;
import org.simplepoint.plugin.auditing.logging.api.pojo.command.ResourceGrantLogRecordCommand;
import org.simplepoint.plugin.auditing.logging.api.service.ResourceGrantLogService;

class ResourceGrantLogRemoteServiceImplTest {

  @Test
  void truncatesOversizedSummaryAndDescriptionToColumnBounds() {
    ResourceGrantLogRecordCommand command = new ResourceGrantLogRecordCommand();
    command.setChangeType("ROLE_RESOURCE");
    command.setAction("AUTHORIZE");
    command.setSubjectType("ROLE");
    command.setSubjectId("role-1");
    command.setSubjectLabel("R".repeat(400));
    command.setTargetType("RESOURCE");
    command.setTargetSummary("res.".repeat(800));
    command.setTargetCount(80);
    command.setDescription("desc-".repeat(400));

    ResourceGrantLogService service = mock(ResourceGrantLogService.class);
    new ResourceGrantLogRemoteServiceImpl(service).record(command);

    ArgumentCaptor<ResourceGrantLog> captor = ArgumentCaptor.forClass(ResourceGrantLog.class);
    verify(service).create(captor.capture());
    ResourceGrantLog saved = captor.getValue();
    assertEquals(256, saved.getSubjectLabel().length());
    assertTrue(saved.getSubjectLabel().endsWith("..."));
    assertEquals(2048, saved.getTargetSummary().length());
    assertTrue(saved.getTargetSummary().endsWith("..."));
    assertEquals(1024, saved.getDescription().length());
    assertTrue(saved.getDescription().endsWith("..."));
  }
}
