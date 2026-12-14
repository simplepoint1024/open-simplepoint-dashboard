package org.simplepoint.plugin.notification.rest.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.notification.api.model.MobilePlatform;
import org.simplepoint.plugin.notification.api.model.MobilePushChannel;
import org.simplepoint.plugin.notification.api.service.MobilePushDeviceService;
import org.simplepoint.plugin.notification.api.vo.MobilePushModels.MobileDeviceView;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Tests mobile push device HTTP endpoints under {@code /notifications/devices}. */
class NotificationMobileDeviceControllerTest {

  @Test
  void registerListAndUnregisterDevicesWorkOverHttp() throws Exception {
    MobilePushDeviceService service = mock(MobilePushDeviceService.class);
    MobileDeviceView view = new MobileDeviceView(
        "row-1",
        "iphone-01",
        MobilePlatform.IOS,
        MobilePushChannel.APNS,
        "apns...9999",
        "1.0.0",
        "iOS 18",
        "zh-CN",
        true,
        Instant.parse("2026-12-14T02:00:00Z"));
    when(service.registerCurrentUserDevice(any())).thenReturn(view);
    when(service.listCurrentUserDevices()).thenReturn(List.of(view));

    MockMvc mvc =
        MockMvcBuilders.standaloneSetup(new NotificationMobileDeviceController(service)).build();

    mvc.perform(put("/notifications/devices")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {
                  "deviceId": "iphone-01",
                  "platform": "IOS",
                  "pushChannel": "APNS",
                  "pushToken": "apns-secret-token-9999",
                  "appVersion": "1.0.0",
                  "osVersion": "iOS 18",
                  "locale": "zh-CN"
                }
                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.deviceId").value("iphone-01"))
        .andExpect(jsonPath("$.tokenPreview").value("apns...9999"));

    mvc.perform(get("/notifications/devices"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].deviceId").value("iphone-01"));

    mvc.perform(delete("/notifications/devices/iphone-01"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));
    verify(service).unregisterCurrentUserDevice("iphone-01");
  }
}
