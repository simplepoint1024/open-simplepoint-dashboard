package org.simplepoint.plugin.notification.api.model;

/** Supported mobile push delivery channels, including Apple, FCM, Chinese OEM vendors, and SSE. */
public enum MobilePushChannel {
  APNS,
  FCM,
  HMS,
  XIAOMI,
  OPPO,
  VIVO,
  HONOR,
  SSE
}
