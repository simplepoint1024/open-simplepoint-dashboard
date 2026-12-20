package org.simplepoint.plugin.notification.api.constants;

/** Dictionary codes used by the system notification domain. */
public final class NotificationDictionaryCodes {

  /** Notification content categories. */
  public static final String CATEGORY = "notification.category";

  /** Notification delivery priorities. */
  public static final String PRIORITY = "notification.priority";

  /** Notification audience selector types. */
  public static final String AUDIENCE_TYPE = "notification.audience-type";

  /** Notification lifecycle statuses. */
  public static final String STATUS = "notification.status";

  /** Mobile push device operating system platforms. */
  public static final String MOBILE_PLATFORM = "notification.mobile.platform";

  /** Mobile push delivery channels. */
  public static final String MOBILE_CHANNEL = "notification.mobile.channel";

  /** Mobile push outbox delivery statuses. */
  public static final String MOBILE_OUTBOX_STATUS = "notification.mobile.outbox.status";

  /** Mobile push outbox source domains. */
  public static final String MOBILE_OUTBOX_SOURCE = "notification.mobile.outbox.source";

  private NotificationDictionaryCodes() {
  }
}
