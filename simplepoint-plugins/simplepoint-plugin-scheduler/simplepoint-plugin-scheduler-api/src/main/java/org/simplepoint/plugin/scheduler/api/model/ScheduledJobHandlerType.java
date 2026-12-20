package org.simplepoint.plugin.scheduler.api.model;

/** Allowlisted typed execution handlers supported by the unified scheduler center. */
public enum ScheduledJobHandlerType {
  /** Invokes a published APP form scheduled callback via trusted RPC. */
  APP_FORM_CALLBACK,
  /** Dispatches a tenant- or user-scoped in-app notification via NotificationDeliveryService. */
  NOTIFICATION_DISPATCH,
  /** Invokes an allowlisted platform maintenance task (PLATFORM scope only). */
  PLATFORM_BUILTIN,
  /** Invokes tenant-scoped invoice red-flush/void re-verification patrol via trusted RPC. */
  INVOICE_RED_FLUSH_PATROL,
  /** Invokes Enterprise Content Center publish, expiry, or unread reminder callbacks via trusted RPC. */
  CONTENT_LIFECYCLE
}
